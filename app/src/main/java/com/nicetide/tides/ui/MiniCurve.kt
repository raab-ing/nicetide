package com.nicetide.tides.ui

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.HarmonicFit
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.LocalTidePalette
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Miniature tide curve for a fixed time window — used on the Today hero and
 * inside each Tables day card. Renders the cosine-interpolated curve, a
 * vertical gradient fill, white extremum dots with "time / height" labels,
 * and a coral now-dot when [nowMillis] falls inside the window.
 *
 * When [interactive], pressing/dragging anywhere on the curve scrubs a
 * readout: a coral cursor line, a dot on the curve at the finger's time,
 * and a "time · height" pill that follows the finger.
 */
@Composable
fun MiniCurve(
    data: TideData,
    fromMillis: Long,
    toMillis: Long,
    offset: ZoneId,
    units: String,
    timeFormat: String,
    modifier: Modifier = Modifier,
    height: Dp? = 90.dp,
    nowMillis: Long? = null,
    interactive: Boolean = false,
    /** "list" gesture mode (Tables day cards): a horizontal lead scrubs
     *  directly — there's no pager to defer to — and a tap plants a
     *  persistent crosshair at the finger's time (snapping to an extremum
     *  within ~30dp, same as the Charts tab). Requires [interactive]. */
    tapCrosshair: Boolean = false,
    /** 6-hourly tick labels along the bottom edge so the day reads as a
     *  timeline even when extrema labels are sparse. */
    timeAxis: Boolean = false,
    /** Living-water entry: the waterline rises from the baseline, then a slow
     *  light shimmer sweeps the fill. One signature surface only — the Today
     *  hero — day cards keep the static curve. */
    animateEntry: Boolean = false,
    /** Animated buoy & crab — enabled on the Today hero only so compact
     *  Tables cards never have creatures colliding with their time axis. */
    showCreatures: Boolean = false,
    /** Personalization: fill intensity 0.3..1.5 (1 = designed look). */
    fillScale: Float = 1f,
    /** "full" = time+height · "compact" = height only · "hidden" = dots only. */
    labelDensity: String = "full",
    /** Extremum dots+labels; false draws a pure curve. */
    showMarkers: Boolean = true,
    /** Coral now-indicator; false hides dot + ping. */
    showNow: Boolean = true,
    /** Feathered night bands behind the water (Today hero). */
    showNight: Boolean = false,
    /** Pager-shared y-range (Today hero): when set, every page draws the
     *  curve on the same ruler so the water level lines up across the
     *  day boundary during a swipe. Standalone uses (Tables day cards)
     *  leave it null and keep their per-window zoom. */
    rangeOverride: Pair<Double, Double>? = null,
    /** Space at the canvas bottom owned by an overlay (Today's glance row
     *  floats on the water): the curve keeps its geometry above it while
     *  the fill, night bands and shimmer run through it to the canvas
     *  bottom — the sea reaches the window's edge, not the label band. */
    bottomReserve: Dp = 0.dp,
    /** Rect at the canvas's top-right owned by an overlay (Today's
     *  night-band toggle): extrema labels that would rise into it clamp
     *  their center left of its edge instead of drawing underneath. */
    topEndReserve: DpSize = DpSize.Zero,
    /** Fired once the pointer commits to a scrub or a pin — Today uses it
     *  to retire its first-run hint only after the gesture is proven. */
    onInteract: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePalette.current
    // designed default: ink curve over an accent wash; overrides replace either
    val curve = (palette.curve ?: cs.onSurface).copy(alpha = 0.92f)
    val fillColor = palette.fill ?: cs.primary
    // custom marker colors replace the default white dots
    val markerHigh = palette.markerHigh ?: Color.White
    val markerLow = palette.markerLow ?: Color.White
    val textArgb = cs.onSurface.copy(alpha = 0.92f).toArgb()
    val faintArgb = cs.onSurface.copy(alpha = 0.75f).toArgb()
    val nowArgb = TideTokens.NOW
    // living-ocean palette — same creatures/colors as TideChart so the
    // Today hero and Charts tab read as one instrument
    val buoyHull = Color(TideTokens.NOW)
    val buoyFloat = Color(TideTokens.MOON)
    val crabColor = Color(0xE6C96B4A)
    val wakeColor = if (cs.background.luminance() < 0.5f)
        Color.White else cs.onSurface
    val starColor = if (cs.background.luminance() < 0.5f)
        Color(0xFFCBDCF5) else Color(0xFF54677F)
    val density = LocalDensity.current
    val events = data.allEvents
    val extrema = remember(events, fromMillis, toMillis) {
        events.filter { it.epochMillis in fromMillis..toMillis } }
    val nightSpans = remember(data.days, fromMillis, toMillis, offset,
        showNight) {
        if (showNight) TideMath.nightIntervals(
            data.days, fromMillis, toMillis, offset)
        else emptyList()
    }

    // draw-loop reuse: Tables scrolls these canvases at 60fps — the paints,
    // formatters, paths and sampler are rebuilt state, not per-frame allocs
    val tp = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" } }
    val hp = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; isFakeBoldText = true
            fontFeatureSettings = "tnum" } }
    val axisPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" } }
    // scrub pill + pinned-extremum card share one paint — allocating it in
    // the draw block meant a fresh Paint every frame during a scrub drag
    val pillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            isFakeBoldText = true; fontFeatureSettings = "tnum" } }
    val eventFmt = remember(timeFormat) {
        DateTimeFormatter.ofPattern(
            if (timeFormat == "24") "HH:mm" else "h:mma", Locale.US) }
    val axisFmt = remember(timeFormat) {
        DateTimeFormatter.ofPattern(
            if (timeFormat == "24") "H" else "ha", Locale.US) }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    // sparse-source guidance: a harmonic fit of this station's own extrema
    // reshapes suspicious >9h gaps into the mixed-tide shoulder the
    // provider skipped — gated inside the sampler by the fit's own RMSE
    val shapeModel = remember(events) { HarmonicFit.fit(events) }
    val sampler = remember(events, shapeModel) { TideMath.sampler(events, shapeModel) }
    // sea state at "now" — swell height paces the buoy's bob and rock
    val seaState = remember(data.weather, nowMillis) {
        nowMillis?.let { n -> data.weather.firstOrNull {
            n >= it.startMillis &&
                n < it.startMillis + it.durationSeconds * 1000 } }
    }

    // finger position as a 0..1 fraction of the curve — null when untouched
    var scrub by remember { mutableStateOf<Float?>(null) }
    // the committed crosshair (tapCrosshair mode) — survives finger-up so
    // "what's the height here" stays answered until the next tap
    var crosshair by remember { mutableStateOf<Float?>(null) }
    // a tap near an extremum dot pins its detail label open until the next
    // tap — distinct from scrub, which only lives while the finger is down
    var pinned by remember { mutableStateOf<TideEvent?>(null) }
    val haptics = LocalHapticFeedback.current
    val pillPop by androidx.compose.animation.core.animateFloatAsState(
        if (scrub != null) 1f else 0f,
        motionSpec(spring(dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh)),
        label = "scrubPill")

    // waterline rise — 0→1 plays once; motion-gated so reduced/off lands
    // directly on the final frame
    val ambient = motionEnabled()
    val rise = remember { Animatable(if (animateEntry && ambient) 0f else 1f) }
    LaunchedEffect(animateEntry, ambient) {
        if (rise.value < 1f) rise.animateTo(
            1f, tween(TideMotion.REVEAL, easing = TideMotion.EaseOut))
    }
    // ambient shimmer + now-dot ping share one 8s/2.4s phase — frozen when
    // the app isn't visible or the user picked subtle/off motion
    val ambientLive = ambientLoopsEnabled() && appForegrounded()
    val shimmerPhase by rememberInfiniteTransition(label = "water").run {
        if (ambientLive && animateEntry) animateFloat(0f, 1f,
            infiniteRepeatable(tween(8000), RepeatMode.Restart), label = "s")
        else remember { mutableStateOf(0f) }
    }
    val pingPhase by rememberInfiniteTransition(label = "ping").run {
        if (ambientLive && animateEntry) animateFloat(0f, 1f,
            infiniteRepeatable(tween(2400), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(0f) }
    }
    // shared clocks for the living-ocean layers — same contract as
    // TideChart: -1 = ambient motion off → creatures skip drawing
    val sceneT by rememberInfiniteTransition(label = "oceanScene").run {
        if (ambientLive && animateEntry) animateFloat(0f, 1f,
            infiniteRepeatable(tween(9000), RepeatMode.Restart), label = "t")
        else remember { mutableStateOf(-1f) }
    }
    val crabT by rememberInfiniteTransition(label = "crabPatrol").run {
        if (ambientLive && animateEntry) animateFloat(0f, 1f,
            infiniteRepeatable(tween(30000), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(-1f) }
    }
    val touchMod = if (interactive) Modifier.pointerInput(
        fromMillis, toMillis, tapCrosshair) {
        awaitEachGesture {
            // Direction-aware claiming: the gesture is watched un-consumed
            // until it commits. On the Today pager a horizontal lead belongs
            // to the page swipe — the curve only claims a touch that holds
            // ~350ms or leads vertical. In a scrolling list (Tables) the
            // roles flip: a vertical lead belongs to the column, horizontal
            // is the curve's.
            val down = awaitFirstDown(requireUnconsumed = false)
            val slop = viewConfiguration.touchSlop
            var scrubbing = false; var tap = false
            var lastBucket = -1
            val settled = withTimeoutOrNull(350L) {
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.pressed }
                        ?: run { tap = true; return@withTimeoutOrNull }
                    val dx = kotlin.math.abs(p.position.x - down.position.x)
                    val dy = kotlin.math.abs(p.position.y - down.position.y)
                    if (tapCrosshair) {
                        if (dy > slop && dy > dx)
                            return@withTimeoutOrNull          // → list scroll
                        if (dx > slop) {
                            scrubbing = true; return@withTimeoutOrNull }
                    } else {
                        if (dx > slop && dx >= dy)
                            return@withTimeoutOrNull          // → pager
                        if (dy > slop) {
                            scrubbing = true; return@withTimeoutOrNull }
                    }
                }
            }
            if (settled == null && !tap) scrubbing = true   // held still → scrub
            var moved = false
            if (scrubbing) {
                onInteract?.invoke()
                scrub = (down.position.x / size.width).coerceIn(0f, 1f)
                while (true) {
                    val ev = awaitPointerEvent()
                    val p = ev.changes.firstOrNull { it.pressed } ?: break
                    p.consume()    // ours now — the page never drags while scrubbing
                    if (kotlin.math.abs(p.position.x - down.position.x) > slop)
                        moved = true
                    scrub = (p.position.x / size.width).coerceIn(0f, 1f)
                    // ruler detents — a soft tick each time the scrub
                    // crosses an extremum's x, like a measuring tool
                    val bucket = extrema.count {
                        ((it.epochMillis - fromMillis).toFloat() /
                            (toMillis - fromMillis)) * size.width <
                            p.position.x }
                    if (bucket != lastBucket) {
                        lastBucket = bucket
                        haptics.performHapticFeedback(
                            HapticFeedbackType.TextHandleMove)
                    }
                    if (ev.changes.none { it.pressed }) break
                }
                // the crosshair lands where the finger lifted
                if (tapCrosshair) crosshair = scrub
            }
            scrub = null
            // a stationary touch is a tap: pin the nearest extremum if the
            // finger landed close to its dot, else clear any pinned label.
            // In crosshair mode the tap plants the cursor instead — snapped
            // to the extremum when close, the raw finger time otherwise.
            if (tap && !moved) {
                val extX = { t: Long ->
                    ((t - fromMillis).toFloat() / (toMillis - fromMillis)) * size.width
                }
                val hit = extrema
                    .filter { kotlin.math.abs(extX(it.epochMillis) - down.position.x) < 30.dp.toPx() }
                    .minByOrNull { kotlin.math.abs(extX(it.epochMillis) - down.position.x) }
                if (tapCrosshair) {
                    crosshair = (hit?.let {
                        (it.epochMillis - fromMillis).toFloat() /
                            (toMillis - fromMillis)
                    } ?: (down.position.x / size.width)).coerceIn(0f, 1f)
                } else {
                    pinned = hit
                }
                if (hit != null) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onInteract?.invoke()
                }
            }
        }
    } else Modifier

    // screen readers hear the same thing the curve shows — the window's
    // extrema as a spoken list, computed from the same event data
    val curveDesc = remember(extrema, units, timeFormat, offset) {
        extrema.take(6).joinToString(", ") { e ->
            (if (e.type == TideType.HIGH) "High " else "Low ") +
                Format.heightWithUnit(e.heightMeters, units) + " at " +
                Format.time(e.epochMillis, offset, timeFormat)
        }.let { if (it.isEmpty()) "Tide curve" else "Tide curve: $it" }
    }

    Canvas((if (height != null) modifier.fillMaxWidth().height(height)
        else modifier.fillMaxSize()).then(touchMod)
        .semantics { contentDescription = curveDesc }) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // extremum labels — baselines come from real font metrics so the two
        // stacked lines can never overlap, whatever the text size/density
        tp.color = faintArgb; tp.textSize = 12.5.sp.toPx()
        hp.color = textArgb; hp.textSize = 13.sp.toPx()
        val dotR = 3.2f.dp.toPx()
        val dotGap = 10f
        val lineGap = 4f
        val lineH = -hp.ascent() + hp.descent() + lineGap   // ~ two-line block
        // label density controls how much breathing room the curve reserves
        val labelPad = when {
            !showMarkers || labelDensity == "hidden" -> dotR + 8f
            labelDensity == "compact" -> dotR + dotGap + lineH + 6f
            else -> dotR + dotGap + lineH * 2 - lineGap + 6f
        }
        val crabStrip = if (showCreatures && sceneT >= 0f) 22.dp.toPx() else 0f
        val chartH = (h - labelPad * 2 - bottomReserve.toPx() - crabStrip)
            .coerceAtLeast(1f)
        val cy = labelPad

        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        if (rangeOverride != null) {
            // shared ruler — the override is already padded
            lo = rangeOverride.first; hi = rangeOverride.second
        } else {
            for (e in extrema) {
                lo = minOf(lo, e.heightMeters); hi = maxOf(hi, e.heightMeters)
            }
            // the drawn curve, not just its anchors — edge values plus a
            // sweep of the window, so a guided gap's interior excursion
            // can't clip at the canvas edge
            val sweepStep = ((toMillis - fromMillis) / 40).coerceAtLeast(60_000L)
            var ts = fromMillis
            while (ts <= toMillis) {
                sampler.at(ts)?.let {
                    lo = minOf(lo, it); hi = maxOf(hi, it)
                }
                ts += sweepStep
            }
            if (hi <= lo) { lo = 0.0; hi = 1.0 }
            val pad = (hi - lo) * 0.10
            lo -= pad; hi += pad
        }
        if (hi <= lo) { lo = 0.0; hi = 1.0 }

        fun x(t: Long) = ((t - fromMillis).toFloat() / (toMillis - fromMillis)) * w

        // ---- night bands — soft twilight falloff at each edge, same recipe
        //  as the full chart so hero and Charts read as one instrument ----
        //  The bands dissolve ~30dp above the bottom overlay reserve so
        //  they never darken the glance capsule they float behind.
        if (showNight) {
            val shade = if (cs.background.luminance() < 0.5f)
                Color(TideTokens.NIGHT_SHADE) else Color(0x140D2436)
            val bandBottom = h - bottomReserve.toPx()
            val fadeStart = bandBottom - 30.dp.toPx()
            val fadeEnd = bandBottom - 10.dp.toPx()
            for (r in nightSpans) {
                val bx0 = x(r.first); val bx1 = x(r.last)
                val bw = bx1 - bx0
                if (bw <= 0f) continue
                // dusk is soft in every direction — a short ~30min ramp
                // reads as twilight without eating the night: the solid
                // band must span the actual dark hours, not just its core
                val feather = minOf(9.dp.toPx(), bw / 4f)
                val f = feather / bw
                // dusk is soft in every direction — the horizontal feather
                // eases the time edges while a slice stack melts the band's
                // top and bottom into the ocean gradient (a hard rectangle
                // reads as a rendering bug, not night). Enough slices that
                // each alpha step is imperceptible; exact seams, no overlap
                // — overlaps would double-darken into visible hairlines
                val slices = 48
                val sliceH = h / slices
                for (i in 0 until slices) {
                    val mid = (i + 0.5f) / slices
                    val tTop = (mid / 0.22f).coerceIn(0f, 1f)
                    val vFade = tTop * tTop * (3f - 2f * tTop)
                    // bottom ramp — full strength down to fadeStart, then
                    // linear to zero at fadeEnd so the shade lifts before
                    // the glance capsule instead of bleeding under it
                    val sliceMidY = i * sliceH + sliceH * 0.5f
                    val bFade = when {
                        sliceMidY <= fadeStart -> 1f
                        sliceMidY >= fadeEnd -> 0f
                        else -> (fadeEnd - sliceMidY) /
                            (fadeEnd - fadeStart)
                    }
                    val a = vFade * bFade
                    if (a <= 0f) continue
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent, f to shade,
                            (1f - f) to shade, 1f to Color.Transparent,
                            startX = bx0, endX = bx1,
                        ),
                        topLeft = Offset(bx0, i * sliceH),
                        size = androidx.compose.ui.geometry.Size(bw, sliceH),
                        alpha = a)
                }
            }
            // seeded stars inside the night spans — drawn under the fill
            // so only the sky portion shows through, same as TideChart
            drawNightStars(nightSpans, fromMillis, toMillis - fromMillis,
                0f, w, cy, chartH, sceneT, starColor, density,
                maxCount = 14)
        }

        // the waterline rises from the baseline on entry — everything that
        // maps height→y goes through here so curve, fill, dots and the scrub
        // cursor all ride the same rise
        val baseline = cy + chartH
        val rv = rise.value
        fun y(hm: Double) = baseline +
            (chartH * (1f - ((hm - lo) / (hi - lo)).toFloat()) - chartH) * rv
        // labels/dots fade in over the last 20% of the rise
        val labelA = ((rv - 0.8f) / 0.2f).coerceIn(0f, 1f)
        tp.alpha = ((faintArgb ushr 24) * labelA).toInt()
        hp.alpha = ((textArgb ushr 24) * labelA).toInt()

        // curve path + gradient fill to the baseline
        val step = ((toMillis - fromMillis) / 120).coerceAtLeast(60_000L)
        val line = linePath; val fill = fillPath
        line.rewind(); fill.rewind()
        var t = fromMillis
        var first = true
        while (t <= toMillis) {
            val hm = sampler.at(t) ?: break
            if (first) {
                line.moveTo(x(t), y(hm)); fill.moveTo(x(t), y(hm)); first = false
            } else { line.lineTo(x(t), y(hm)); fill.lineTo(x(t), y(hm)) }
            t += step
        }
        sampler.at(toMillis)?.let {
            line.lineTo(x(toMillis), y(it)); fill.lineTo(x(toMillis), y(it))
        }
        // the water runs to the canvas bottom — stopping at the label band
        // left a hard horizontal edge floating above the screen edge
        fill.lineTo(w, h); fill.lineTo(0f, h); fill.close()

        drawPath(fill, Brush.verticalGradient(
            listOf(fillColor.copy(alpha = (0.38f * fillScale * rv).coerceIn(0f, 1f)),
                fillColor.copy(alpha = (0.02f * fillScale * rv).coerceIn(0f, 1f))),
            startY = cy, endY = h))
        // now-rail — a soft vertical hairline at the current instant so
        // "where am I" reads even where the dot is small; sits under the
        // curve stroke and fades top→bottom like a depth cue
        if (showNow && nowMillis != null && nowMillis in fromMillis..toMillis) {
            val nx = x(nowMillis)
            drawRect(
                Brush.verticalGradient(
                    0f to Color(nowArgb).copy(alpha = 0.16f * labelA),
                    1f to Color(nowArgb).copy(alpha = 0.03f * labelA)),
                topLeft = Offset(nx - 0.75f.dp.toPx(), cy),
                size = androidx.compose.ui.geometry.Size(
                    1.5f.dp.toPx(), chartH))
        }
        drawPath(line, curve.copy(alpha = 0.92f * rv.coerceAtLeast(0.3f)),
            style = Stroke(width = 3f.dp.toPx()))

        // ambient shimmer — two soft light bands sweep the water on
        // counter-phase drifts, clipped to the fill so they read as
        // light ON the water
        if (animateEntry && ambient && rv >= 1f) {
            val sp = shimmerPhase
            clipPath(fill) {
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.07f),
                            Color.Transparent),
                        start = Offset(-0.35f * w + sp * 1.7f * w, cy),
                        end = Offset(-0.35f * w + sp * 1.7f * w + 0.5f * w, h)),
                    topLeft = Offset(0f, cy),
                    size = androidx.compose.ui.geometry.Size(w, h - cy))
                // counter-band — exits right, enters left; both endpoints
                // sit fully off-canvas at wrap so the loop is seamless
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.035f),
                            Color.Transparent),
                        start = Offset(w * 1.35f - sp * 1.7f * w, cy),
                        end = Offset(w * 1.35f - sp * 1.7f * w + 0.35f * w, h)),
                    topLeft = Offset(0f, cy),
                    size = androidx.compose.ui.geometry.Size(w, h - cy))
            }
        }

        val creatureScale = ((h / density.density) / 300f)
            .coerceIn(0.55f, 1.1f)
        val buoyFracPre = crosshair ?: scrub
        val buoyTPre = if (showCreatures && animateEntry && sceneT >= 0f && rv >= 1f) {
            when {
                buoyFracPre != null -> fromMillis +
                    ((toMillis - fromMillis) * buoyFracPre).toLong()
                nowMillis != null && nowMillis in fromMillis..toMillis ->
                    nowMillis
                else -> null
            }
        } else null
        val buoyXPre = buoyTPre?.let { x(it) }
        val buoyYPre = buoyTPre?.let { sampler.at(it) }?.let { y(it) }

        // extremum dots + labels — highs stack [time, height] above the dot,
        // lows stack [height, time] below it, matching the reference.
        // markerHigh/markerLow tint the dots; label density prunes text.
        // labelRects records every drawn text block so the time axis can
        // yield instead of printing "10:13pm12am" at large font scales
        val labelRects = mutableListOf<android.graphics.RectF>()
        if (showMarkers) for (e in extrema) {
            val ex = x(e.epochMillis); val ey = y(e.heightMeters)
            val high = e.type == com.nicetide.tides.data.TideType.HIGH
            val dotC = if (high) markerHigh else markerLow
            // gentle breathe — per-dot phase from its epoch minute so the
            // field pulses asynchronously; two integer cycles per scene
            // loop keeps the wrap seamless, static when ambient is off
            val pulse = if (sceneT >= 0f) kotlin.math.sin(
                sceneT * 6.2831855f * 2f +
                hash01((e.epochMillis / 60_000L).toInt(), 17) *
                    6.2831855f) else 0f
            drawCircle(dotC.copy(alpha = labelA * (0.92f + 0.08f * pulse)),
                dotR * (1f + 0.05f * pulse), Offset(ex, ey))
            if (labelDensity == "hidden") continue
            // the pin card already states this extremum's facts — drawing
            // the static stack too doubles the same information
            if (pinned?.let { it.epochMillis == e.epochMillis &&
                    it.heightMeters == e.heightMeters } == true) continue
            val timeStr = Instant.ofEpochMilli(e.epochMillis).atZone(offset)
                .format(eventFmt).lowercase(Locale.US)
            val hStr = Format.height(e.heightMeters, units)
            // clamp by actual text width so edge extrema labels stay inside
            // — margin is dp so the rounded card corner can't clip a glyph
            val edgePad = 14.dp.toPx()
            val tw = if (labelDensity == "compact") hp.measureText(hStr)
                else maxOf(tp.measureText(timeStr), hp.measureText(hStr))
            // a high's stack rises above the dot — if it would reach the
            // reserved top-right corner, don't drag it hundreds of px left
            // (the label orbits its dot); flip it under the dot instead,
            // the same stack order a low uses
            val resW = topEndReserve.width.toPx()
            val resH = topEndReserve.height.toPx()
            // if the buoy sits near this extremum, lift high labels above the
            // buoy's flag (or push low labels below the buoy's hull/wake) so
            // the buoy never paints over the digits
            val nearBuoy = buoyXPre != null && buoyYPre != null &&
                kotlin.math.abs(ex - buoyXPre) < (tw / 2f + (22f * creatureScale).dp.toPx())
            val anchorY = when {
                nearBuoy && high -> minOf(ey, buoyYPre!! - (17f * creatureScale).dp.toPx())
                nearBuoy && !high -> maxOf(ey, buoyYPre!! + (8f * creatureScale).dp.toPx())
                else -> ey
            }
            val stackTop = when {
                !high -> anchorY + dotR + dotGap
                labelDensity == "full" -> anchorY - dotR - dotGap - hp.descent() +
                    hp.ascent() - tp.descent() - lineGap + tp.ascent()
                else -> anchorY - dotR - dotGap - hp.descent() + hp.ascent()
            }
            val flipBelow = high && resW > 0f && stackTop < resH &&
                ex + tw / 2 > w - resW - edgePad
            val rightCap = if (!flipBelow && resW > 0f && stackTop < resH)
                w - resW - tw / 2 - edgePad else w - tw / 2 - edgePad
            var lx = ex.coerceIn(tw / 2 + edgePad, rightCap)
            // if lifting above the buoy would clip the top of the canvas,
            // slide the label horizontally clear of the buoy instead
            val liftedTooHigh = nearBuoy && high && !flipBelow && stackTop < 4.dp.toPx()
            val effAnchorY = if (liftedTooHigh) ey else anchorY
            if (liftedTooHigh && buoyXPre != null) {
                val clearance = tw / 2f + (22f * creatureScale).dp.toPx()
                lx = if (ex >= buoyXPre)
                    (buoyXPre + clearance).coerceAtMost(rightCap)
                else
                    (buoyXPre - clearance).coerceAtLeast(tw / 2 + edgePad)
            }
            fun track(str: String, p: android.graphics.Paint, cx: Float,
                baseline: Float) {
                val half = p.measureText(str) / 2f
                labelRects += android.graphics.RectF(cx - half,
                    baseline + p.ascent(), cx + half, baseline + p.descent())
            }
            if (high && !flipBelow) {
                // block above the dot: height line sits just over the dot,
                // time line a full line-height above it
                val hBase = effAnchorY - dotR - dotGap - hp.descent()
                if (labelDensity == "full") {
                    val tBase = hBase + hp.ascent() - tp.descent() - lineGap
                    drawContext.canvas.nativeCanvas.drawText(timeStr, lx, tBase, tp)
                    track(timeStr, tp, lx, tBase)
                }
                drawContext.canvas.nativeCanvas.drawText(hStr, lx, hBase, hp)
                track(hStr, hp, lx, hBase)
            } else {
                val lowY = if (nearBuoy && flipBelow && buoyYPre != null)
                    maxOf(ey, buoyYPre + (8f * creatureScale).dp.toPx())
                else effAnchorY
                var hBase = lowY + dotR + dotGap - hp.ascent()
                var tBase = hBase + hp.descent() - tp.ascent() + lineGap
                // keep the extremum's time line off the 6-hourly axis row —
                // lift the whole stack so "8:03pm" never reads like a tick
                if (timeAxis && labelDensity == "full") {
                    axisPaint.textSize = 10.sp.toPx()
                    val floor = (h - 3.dp.toPx() + axisPaint.ascent()) -
                        4.dp.toPx() - tp.descent()
                    val shift = tBase - floor
                    if (shift > 0f) { tBase -= shift; hBase -= shift }
                }
                drawContext.canvas.nativeCanvas.drawText(hStr, lx, hBase, hp)
                track(hStr, hp, lx, hBase)
                if (labelDensity == "full") {
                    drawContext.canvas.nativeCanvas.drawText(timeStr, lx, tBase, tp)
                    track(timeStr, tp, lx, tBase)
                }
            }
        }

        // now dot — coral with white ring; on the hero it also emits a soft
        // radar ping so "where am I" reads at a glance
        if (showNow && nowMillis != null && nowMillis in fromMillis..toMillis) {
            sampler.at(nowMillis)?.let { hm ->
                val nx = x(nowMillis); val ny = y(hm)
                if (animateEntry && ambient && rv >= 1f) {
                    drawCircle(Color(nowArgb).copy(alpha = 0.28f * (1f - pingPhase)),
                        (6f + 12f * pingPhase).dp.toPx(), Offset(nx, ny))
                }
                drawCircle(Color.White, 5.2f.dp.toPx(), Offset(nx, ny))
                drawCircle(Color(nowArgb), 3.6f.dp.toPx(), Offset(nx, ny))
            }
        }

        // ---- living ocean: the buoy rides the waterline at the scrub
        // cursor (or "now" at rest); the crab patrols the seabed. Today
        // hero only — Tables day cards keep the static curve ----
        if (showCreatures && animateEntry && sceneT >= 0f && rv >= 1f) {
            val phase = sceneT * 6.2831855f
            val buoyFrac = crosshair ?: scrub
            val buoyT = when {
                buoyFrac != null -> fromMillis +
                    ((toMillis - fromMillis) * buoyFrac).toLong()
                nowMillis != null && nowMillis in fromMillis..toMillis ->
                    nowMillis
                else -> null
            }
            val bh = buoyT?.let { sampler.at(it) }
            if (buoyT != null && bh != null) {
                val swell = (seaState?.swellHeightM ?: 0.6)
                    .coerceIn(0.0, 4.0)
                val bobAmp = with(density) {
                    (1.2f + swell * 0.9f).dp.toPx() }
                val bx = x(buoyT)
                val waterY = y(bh) + kotlin.math.sin(phase) * bobAmp
                val rock = kotlin.math.sin(phase * 2f + 1.1f) * 7f
                // trailing wake rings first so the hull draws over them
                drawBuoyWake(bx, waterY, sceneT, density,
                    wakeColor.copy(alpha = labelA))
                drawBuoy(Offset(bx, waterY), rock, density,
                    buoyHull.copy(alpha = labelA),
                    buoyFloat.copy(alpha = labelA),
                    cs.primary.copy(alpha = labelA), creatureScale)
            }
            if (crabT >= 0f) {
                val crabHalf = with(density) { (18f * creatureScale).dp.toPx() }
                // two ~1.8s pause-and-scratch windows per 30s loop hold
                // the patrol still while the legs stop — pure function
                // of crabT so the gate is seamless at every wrap
                fun winDist(t: Float, a: Float, b: Float) = when {
                    t < a -> a - t; t > b -> t - b; else -> 0f }
                val scratch = (1f - minOf(
                    winDist(crabT, 0.31f, 0.37f),
                    winDist(crabT, 0.81f, 0.87f)) / 0.02f)
                    .coerceIn(0f, 1f)
                val still = 1f - scratch
                // patrol clock — compresses crabT around the scratch
                // windows so position holds while the crab pauses
                val patrolT = when {
                    crabT < 0.31f -> crabT / 0.88f
                    crabT < 0.37f -> 0.31f / 0.88f
                    crabT < 0.81f -> 0.31f / 0.88f + (crabT - 0.37f) / 0.88f
                    crabT < 0.87f -> 0.31f / 0.88f + (0.81f - 0.37f) / 0.88f
                    else -> 0.31f / 0.88f + (0.81f - 0.37f) / 0.88f +
                        (crabT - 0.87f) / 0.88f
                }.coerceIn(0f, 1f)
                val tri = 1f - kotlin.math.abs(1f - 2f * patrolT)
                val spanX = (w - crabHalf * 2f).coerceAtLeast(0f)
                val cx = crabHalf + tri * spanX
                val dir = if (patrolT < 0.5f) 1f else -1f
                val scurry = kotlin.math.sin(crabT * 6.2831855f * 8f) *
                    with(density) { 1.1.dp.toPx() } * still
                // seabed: just above the bottom overlay reserve so the
                // patrol stays on open water, not under the glance row
                val seabedY = h - bottomReserve.toPx() -
                    with(density) { 11.dp.toPx() }
                // sandbar under the patrol — a soft dune mound with
                // seeded speckles so his strip reads as sand, not water
                val sandC = Color(0xFFD9B77A)
                val sandTop = seabedY - with(density) { 1.dp.toPx() }
                val sandH = with(density) { 13.dp.toPx() }
                drawOval(
                    Brush.radialGradient(
                        0f to sandC.copy(alpha = 0.26f * labelA),
                        0.7f to sandC.copy(alpha = 0.10f * labelA),
                        1f to Color.Transparent,
                        center = Offset(w / 2f, sandTop + sandH * 0.3f),
                        radius = w * 0.55f),
                    topLeft = Offset(w * 0.02f, sandTop),
                    size = androidx.compose.ui.geometry.Size(
                        w * 0.96f, sandH))
                for (i in 0..7) {
                    val h1 = hash01(i, 11)
                    val h2 = hash01(i, 37)
                    drawCircle(
                        sandC.copy(alpha =
                            (0.10f + h2 * 0.16f) * labelA),
                        with(density) { (0.8f + h1 * 1.2f).dp.toPx() },
                        Offset(w * (0.05f + h1 * 0.9f),
                            sandTop + sandH * (0.25f + h2 * 0.5f)))
                }
                drawCrab(Offset(cx, seabedY + scurry -
                    scratch * with(density) { 0.8.dp.toPx() }),
                    dir, density, crabColor.copy(alpha = labelA),
                    creatureScale)
            }
        }

        // ---- time axis — 6-hourly labels along the bottom edge, so the
        // curve reads as a timeline even where no extremum label lands ----
        if (timeAxis) {
            axisPaint.color = faintArgb; axisPaint.textSize = 10.sp.toPx()
            for (hh in 0..24 step 6) {
                val t = fromMillis + hh * 3600_000L
                if (t > toMillis) break
                val ax = x(t)
                val lbl = Instant.ofEpochMilli(t).atZone(offset)
                    .format(axisFmt).lowercase(Locale.US)
                val lx = ax.coerceIn(axisPaint.measureText(lbl) / 2 + 2f,
                    w - axisPaint.measureText(lbl) / 2 - 2f)
                val baseline = h - 3.dp.toPx()
                val half = axisPaint.measureText(lbl) / 2f
                val rect = android.graphics.RectF(lx - half,
                    baseline + axisPaint.ascent(), lx + half,
                    baseline + axisPaint.descent())
                // an extremum label already owns this spot — the event text
                // is more useful than the tick
                if (labelRects.any { android.graphics.RectF.intersects(it, rect) })
                    continue
                drawContext.canvas.nativeCanvas.drawText(
                    lbl, lx, baseline, axisPaint)
            }
        }

        // ---- scrub cursor / committed crosshair — time/height readout ----
        (scrub ?: crosshair)?.let { f ->
            val t = fromMillis + ((toMillis - fromMillis) * f).toLong()
            sampler.at(t)?.let { hm ->
                val sx = f * w
                val sy = y(hm)
                val pop = if (scrub != null) pillPop else 1f
                // cursor line + curve dot
                drawLine(
                    Color(nowArgb).copy(alpha = 0.9f * pop), Offset(sx, cy),
                    Offset(sx, cy + chartH), 1.5f.dp.toPx())
                drawCircle(Color.White.copy(alpha = pop), 5.6f.dp.toPx(), Offset(sx, sy))
                drawCircle(Color(nowArgb).copy(alpha = pop), 3.8f.dp.toPx(), Offset(sx, sy))

                // "3:45 PM · 12.4 ft" pill, edge-clamped, parked above the dot
                val tStr = Format.time(t, offset, timeFormat)
                val label = "$tStr  ·  ${Format.heightWithUnit(hm, units)}"
                val lp = pillPaint.apply {
                    textAlign = Paint.Align.CENTER; color = android.graphics.Color.WHITE
                    textSize = 14.sp.toPx()
                }
                val padX = 10f.dp.toPx(); val padY = 7f.dp.toPx()
                val tw = lp.measureText(label)
                val lineHt = -lp.ascent() + lp.descent()
                val pw = (tw + padX * 2) * (0.85f + 0.15f * pop)
                val ph = (lineHt + padY * 2) * (0.85f + 0.15f * pop)
                val px = (sx - pw / 2).coerceIn(6f, w - pw - 6f)
                // above the dot when there's room, else below
                var py = sy - dotR - 12f - ph
                if (py < cy + 4f) py = sy + dotR + 12f
                drawRoundRect(
                    Color(0xDD0B2239).copy(alpha = pop), androidx.compose.ui.geometry.Offset(px, py),
                    androidx.compose.ui.geometry.Size(pw, ph),
                    androidx.compose.ui.geometry.CornerRadius(ph / 2, ph / 2))
                lp.alpha = (255 * pop).toInt()
                lp.textAlign = Paint.Align.LEFT
                drawContext.canvas.nativeCanvas.drawText(
                    label, px + padX, py + padY - lp.ascent(), lp)
            }
        }

        // ---- pinned extremum — a tap on a dot holds its detail open ----
        pinned?.let { e ->
            val ex = x(e.epochMillis); val ey = y(e.heightMeters)
            // accent ring marks the pinned point
            drawCircle(Color(nowArgb).copy(alpha = 0.5f), dotR + 7f, Offset(ex, ey),
                style = Stroke(1.5f.dp.toPx()))
            drawCircle(Color(nowArgb), dotR + 2f, Offset(ex, ey))
            val tStr = Instant.ofEpochMilli(e.epochMillis).atZone(offset)
                .format(eventFmt).lowercase(Locale.US)
            val label = (if (e.type == com.nicetide.tides.data.TideType.HIGH) "High  " else "Low   ") +
                "$tStr  ·  ${Format.heightWithUnit(e.heightMeters, units)}"
            val lp = pillPaint.apply {
                textAlign = Paint.Align.LEFT; color = android.graphics.Color.WHITE
                textSize = 14.sp.toPx(); alpha = 255
            }
            val padX = 12f.dp.toPx(); val padY = 8f.dp.toPx()
            val tw = lp.measureText(label)
            val lineHt = -lp.ascent() + lp.descent()
            val pw = tw + padX * 2
            val ph = lineHt + padY * 2
            val px = (ex - pw / 2).coerceIn(6f, w - pw - 6f)
            // pin card sits above the dot unless the dot is too high
            var py = ey - dotR - 14f - ph
            if (py < cy) py = ey + dotR + 14f
            drawRoundRect(
                Color(nowArgb), Offset(px, py),
                androidx.compose.ui.geometry.Size(pw, ph),
                androidx.compose.ui.geometry.CornerRadius(ph / 2, ph / 2))
            drawContext.canvas.nativeCanvas.drawText(
                label, px + padX, py + padY - lp.ascent(), lp)
        }
    }
}
