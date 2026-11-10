package com.nicetide.tides.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.DayTides
import com.nicetide.tides.data.HarmonicFit
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.ui.theme.LocalTidePalette
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private val NowColor get() = Color(TideTokens.NOW)
private val SunColor get() = Color(TideTokens.SUN)
private val SunsetColor get() = Color(TideTokens.SUNSET)
private val MoonColor get() = Color(TideTokens.MOON)

/**
 * Interactive tide curve. Horizontal drag scrolls across the 30-day window,
 * pinch zooms (12 h – 10 d), tap places a cursor showing height at that time.
 */
@Composable
fun TideChart(
    data: TideData,
    units: String,
    timeFormat: String,
    timeZone: String,
    showSunMoon: Boolean,
    nowMillis: Long,
    chartMode: String = "curve",
    /** Personalization: horizontal gridlines behind the curve. */
    showGrid: Boolean = false,
    /** "full" = time+height · "compact" = height only · "hidden" = dots only. */
    labelDensity: String = "full",
    /** Fill intensity 0.3..1.5 (1 = designed look). */
    fillScale: Float = 1f,
    /** Extremum dots+labels; false draws a pure curve. */
    showMarkers: Boolean = true,
    /** Coral now-line + dot + label. */
    showNowLine: Boolean = true,
    /** Feathered day/night bands behind the curve. */
    showNight: Boolean = true,
    /** Reports the visible time window whenever it changes — auxiliary lanes
     *  below the chart render against the same coordinates. */
    onWindow: ((startMillis: Long, visibleMillis: Long) -> Unit)? = null,
    /** Reports the tap cursor's epoch millis (null when cleared) so lanes
     *  under the chart can continue the crosshair and read out values. */
    onCursor: ((cursorMillis: Long?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val events = remember(data) { data.allEvents }
    if (events.isEmpty()) return

    val offset = remember(data, timeZone) { Format.displayOffset(data, timeZone) }
    val unitFactor = if (units == "ft") 3.28084 else 1.0
    val unitLabel = if (units == "ft") "ft" else "m"

    // theme-driven palette + user overrides from the appearance editor
    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePalette.current
    val curveTop = palette.curve ?: cs.primary
    val curveFillTop = (palette.fill ?: cs.primary).copy(alpha = 0.8f)
    val curveFillBottom = (palette.fill ?: cs.primary).copy(alpha = 0.12f)
    val gridLine = cs.onSurface.copy(alpha = 0.07f)
    val dayDivider = cs.onSurface.copy(alpha = 0.22f)
    val accentColor = cs.primary
    val accentArgb = accentColor.toArgb()
    val nightShade = if (cs.background.luminance() < 0.5f)
        Color(TideTokens.NIGHT_SHADE) else Color(0x140D2436)
    val labelArgb = cs.onSurface.copy(alpha = 0.75f).toArgb()
    val extremumArgb = cs.onSurface.toArgb()
    val cursorColor = cs.onSurface
    val dotColor = cs.onSurface
    // marker overrides tint the per-type extrema dots
    val highDotColor = palette.markerHigh ?: dotColor
    val lowDotColor = palette.markerLow ?: dotColor
    // living-ocean palette — stars/sheen adapt to backdrop luminance; the
    // buoy keeps its classic red/white so it reads on every theme
    val starColor = if (cs.background.luminance() < 0.5f)
        Color(0xFFCBDCF5) else Color(0xFF54677F)
    val sheenColor = if (cs.background.luminance() < 0.5f)
        Color.White else cs.onSurface
    // warm terracotta reads as crustacean on every theme's water and
    // stays visible at a glance — the old onSurface@40% was a smudge
    val crabColor = Color(0xE6C96B4A)
    val buoyHull = Color(TideTokens.NOW)
    val buoyFloat = Color(TideTokens.MOON)

    val dataStart = events.first().epochMillis - 6 * 3600_000L
    val dataEnd = events.last().epochMillis + 6 * 3600_000L
    val dataSpan = dataEnd - dataStart

    val density = LocalDensity.current
    val padLeftPx = with(density) { 2.dp.toPx() }
    val padBottomPx = with(density) { 22.dp.toPx() }
    val padTopPx = with(density) { 30.dp.toPx() }
    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            fontFeatureSettings = "tnum"   // aligned numerals in tick labels
        }
    }
    val extremumPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            fontFeatureSettings = "tnum"
        }
    }
    val accentPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            fontFeatureSettings = "tnum"
        }
    }
    labelPaint.color = labelArgb
    extremumPaint.color = extremumArgb
    accentPaint.color = accentArgb

    // ~40h shows two clean day columns — 48h spilled a sliver of a third
    // day at both edges, which read as "two and a half days"
    var visibleMillis by remember { mutableLongStateOf(40L * 3600_000) }
    var windowStart by remember { mutableLongStateOf(0L) }
    var cursorMillis by remember { mutableStateOf<Long?>(null) }
    var cursorEvent by remember { mutableStateOf<TideEvent?>(null) }
    var windowStartF by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    // render modes — "curve" keeps the sinusoid at every zoom (user's pick),
    // "range" swaps in a per-day min/max envelope at any zoom; "year" is
    // handled by the parent swapping in YearTideChart entirely
    val rangeMode = chartMode == "range"

    val ambient = motionEnabled()
    val ambientLive = ambientLoopsEnabled()
    // metamorphosis: 0 = pure curve, 1 = pure range bars — during the
    // transition both draw, bars blooming out of the curve's midline
    val morph = remember { Animatable(if (rangeMode) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(rangeMode, ambient) {
        val target = if (rangeMode) 1f else 0f
        if (ambient) morph.animateTo(
            target, tween(TideMotion.MORPH, easing = TideMotion.EaseOut))
        else morph.snapTo(target)
    }
    val m = morph.value
    // one-time draw-on reveal of the curve on first composition
    val reveal = remember { Animatable(if (ambient) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(data.locationSlug, ambient) {
        if (reveal.value < 1f) reveal.animateTo(
            1f, tween(TideMotion.REVEAL, easing = TideMotion.EaseOut))
    }
    val nowPing by rememberInfiniteTransition(label = "chartPing").run {
        if (ambientLive && appForegrounded()) animateFloat(0f, 1f,
            infiniteRepeatable(tween(2400), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(0f) }
    }

    // shared clocks for the living-ocean layers — one linear phase per
    // effect family; every particle/creature derives a deterministic
    // position from it, so frames allocate nothing. sceneT loops in 9s
    // (shimmer/stars/bob), crabT in 30s (one full seabed patrol round
    // trip per loop — ping-pong lands back at phase 0 seamlessly).
    // -1 = ambient motion off → every living layer skips drawing entirely
    val sceneT by rememberInfiniteTransition(label = "oceanScene").run {
        if (ambientLive && appForegrounded()) animateFloat(0f, 1f,
            infiniteRepeatable(tween(9000), RepeatMode.Restart), label = "t")
        else remember { mutableStateOf(-1f) }
    }
    val crabT by rememberInfiniteTransition(label = "crabPatrol").run {
        if (ambientLive && appForegrounded()) animateFloat(0f, 1f,
            infiniteRepeatable(tween(30000), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(-1f) }
    }
    // NB: sceneT/crabT are only ever read inside the Canvas draw lambda —
    // reading them at composition level would recompose the whole chart
    // every frame. `living` is derived there instead.

    // sea state at "now" — swell height/period give the buoy its bob and
    // rock; null fields fall back to gentle defaults below
    val seaState = remember(data.weather, nowMillis) {
        data.weather.firstOrNull {
            nowMillis >= it.startMillis &&
                nowMillis < it.startMillis + it.durationSeconds * 1000
        }
    }

    // Broadcast the visible window so under-chart lanes stay aligned.
    androidx.compose.runtime.LaunchedEffect(windowStart, visibleMillis) {
        onWindow?.invoke(windowStart, visibleMillis)
    }
    // Broadcast the tap cursor so lanes can draw the same crosshair.
    androidx.compose.runtime.LaunchedEffect(cursorMillis) {
        onCursor?.invoke(cursorMillis)
    }

    // Initialise the window once data arrives: "now" sits ~22% in from the left.
    androidx.compose.runtime.LaunchedEffect(data.locationSlug, data.fetchedAt) {
        val now = System.currentTimeMillis()
        windowStartF = (now - visibleMillis * 0.22f)
            .coerceIn(dataStart.toFloat(), max(dataStart, dataEnd - visibleMillis).toFloat())
        windowStart = windowStartF.toLong()
    }

    // Range mode is only meaningful over weeks — entering it snaps the window
    // out to ~21d so the spring/neap cycle is actually visible
    androidx.compose.runtime.LaunchedEffect(rangeMode) {
        if (rangeMode && visibleMillis < min(dataSpan, 21L * 24 * 3600_000)) {
            visibleMillis = min(dataSpan, 21L * 24 * 3600_000)
            val now = System.currentTimeMillis()
            windowStartF = (now - visibleMillis * 0.22f)
                .coerceIn(dataStart.toFloat(), max(dataStart, dataEnd - visibleMillis).toFloat())
            windowStart = windowStartF.toLong()
        }
    }

    val hourFmt = remember(timeFormat) {
        if (timeFormat == "24") DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    }
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE d", Locale.US) }
    val monthFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }

    // Draw-loop reuse: pan/zoom/reveal redraw at 60fps, so the sampler and
    // every Path/PathMeasure live across frames — rebuilt state is rewound,
    // not reallocated
    // sparse-source guidance: a harmonic fit of this station's own extrema
    // reshapes suspicious >9h gaps into the mixed-tide shoulder the
    // provider skipped — gated inside the sampler by the fit's own RMSE
    val shapeModel = remember(events) { HarmonicFit.fit(events) }
    val sampler = remember(events, shapeModel) { TideMath.sampler(events, shapeModel) }
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val segPath = remember { Path() }
    val sheenPath = remember { Path() }
    val topLinePath = remember { Path() }
    val botLinePath = remember { Path() }
    val pathMeasure = remember { androidx.compose.ui.graphics.PathMeasure() }
    // dash patterns are immutable — build once, reuse every frame
    val dayDividerFx = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f)) }
    val nowLineFx = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 10f)) }
    val cursorFx = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Tide chart, ${Format.dayLabel(
                    java.time.LocalDate.now(offset), offset)}. " +
                    "Drag to explore, pinch to zoom, tap for height at a time."
            }
            .pointerInput(data) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val w = size.width - padLeftPx
                    val msPerPx = visibleMillis.toDouble() / w
                    if (zoom != 1f) {
                        val anchorT = windowStartF + ((centroid.x - padLeftPx) * msPerPx).toFloat()
                        val newVisible = (visibleMillis / zoom).toLong()
                            .coerceIn(12 * 3600_000L, dataSpan)
                        val newMsPerPx = newVisible.toDouble() / w
                        windowStartF = (anchorT - (centroid.x - padLeftPx) * newMsPerPx).toFloat()
                        visibleMillis = newVisible
                    }
                    windowStartF -= (pan.x * msPerPx).toFloat()
                    val maxStart = max(dataStart.toFloat(), (dataEnd - visibleMillis).toFloat())
                    windowStartF = windowStartF.coerceIn(dataStart.toFloat(), maxStart)
                    windowStart = windowStartF.toLong()
                }
            }
            .pointerInput(data) {
                detectTapGestures(onTap = { pos ->
                    val w = size.width - padLeftPx
                    if (pos.x < padLeftPx) {
                        cursorMillis = null; cursorEvent = null
                    } else {
                        val t = (windowStart + (pos.x - padLeftPx) * visibleMillis / w).toLong()
                        // snap to the nearest extremum within ~28dp — users tap
                        // peaks/troughs meaning "what is this tide", not the
                        // interpolated value 3 minutes off
                        val snapPx = 28.dp.toPx()
                        val msPerPx = visibleMillis.toDouble() / w
                        val vEnd = windowStart + visibleMillis
                        val nearest = events
                            .filter { it.epochMillis in windowStart..vEnd }
                            .minByOrNull { abs(it.epochMillis - t) }
                        if (nearest != null &&
                            abs(nearest.epochMillis - t).toDouble() * msPerPx <= snapPx) {
                            if (cursorEvent?.epochMillis != nearest.epochMillis) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            cursorMillis = nearest.epochMillis
                            cursorEvent = nearest
                        } else {
                            cursorMillis = t
                            cursorEvent = null
                        }
                    }
                })
            }
    ) {
        val living = sceneT >= 0f
        val w = size.width
        val h = size.height
        val chartW = w - padLeftPx
        val chartH = h - padTopPx - padBottomPx
        if (chartW <= 0 || chartH <= 0) return@Canvas

        val wStart = windowStart
        val wEnd = wStart + visibleMillis

        // y-range: window-local for the curve (keeps waves tall), but global
        // in range mode so bar heights encode the spring/neap modulation
        val (minH, maxH) = if (rangeMode) {
            var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
            for (e in events) { lo = min(lo, e.heightMeters); hi = max(hi, e.heightMeters) }
            (lo * unitFactor) to (hi * unitFactor)
        } else {
            // the remembered sampler carries its own sorted list + cursor —
            // no per-frame sorting, and the window scan early-exits
            sampler.range(wStart, wEnd).let {
                it.first * unitFactor to it.second * unitFactor
            }
        }
        val span = (maxH - minH).coerceAtLeast(0.1)

        fun x(t: Long) = padLeftPx + ((t - wStart).toDouble() / visibleMillis * chartW).toFloat()
        fun y(hv: Double) = padTopPx + ((maxH - hv) / span * chartH).toFloat()

        // ---- night shading — soft twilight falloff at each edge ----
        val nightSpans = if (rangeMode || !showNight) emptyList()
            else TideMath.nightIntervals(data.days, wStart, wEnd, offset)
        for (r in nightSpans) {
            val bx0 = x(r.first)
            val bx1 = x(r.last)
            val bw = bx1 - bx0
            if (bw <= 0f) continue
            // short twilight ramp — same recipe as MiniCurve so both
            // charts fade into night identically; the solid band keeps
            // the night's real length instead of feathering it away
            val feather = min(with(density) { 9.dp.toPx() }, bw / 4f)
            val f = feather / bw
            // slice stack melts the band's top edge into the sky and its
            // bottom into the axis — a hard rectangle reads as a bug,
            // not night. Same smoothstep/linear recipe as MiniCurve so
            // Charts and Today dissolve identically
            val bandH = padTopPx + chartH
            val fadeStart = bandH * 0.90f
            val fadeEnd = bandH * 0.985f
            val slices = 48
            val sliceH = bandH / slices
            for (i in 0 until slices) {
                val mid = (i + 0.5f) / slices
                val tTop = (mid / 0.22f).coerceIn(0f, 1f)
                val vFade = tTop * tTop * (3f - 2f * tTop)
                val sliceMidY = i * sliceH + sliceH * 0.5f
                val bFade = when {
                    sliceMidY <= fadeStart -> 1f
                    sliceMidY >= fadeEnd -> 0f
                    else -> (fadeEnd - sliceMidY) / (fadeEnd - fadeStart)
                }
                val a = vFade * bFade
                if (a <= 0f) continue
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent, f to nightShade,
                        (1f - f) to nightShade, 1f to Color.Transparent,
                        startX = bx0, endX = bx1,
                    ),
                    topLeft = Offset(bx0, i * sliceH),
                    size = androidx.compose.ui.geometry.Size(bw, sliceH),
                    alpha = a)
            }
        }

        // ---- stars — shared seeded field; twinkle is a pure function of
        // sceneT, nothing allocates. Drawn under the grid/curve: the
        // water fill covers whatever falls below the surface ----
        if (living) {
            drawNightStars(nightSpans, wStart, visibleMillis,
                padLeftPx, chartW, padTopPx, chartH, sceneT,
                starColor, density, maxCount = 34)
        }

        // ---- day gridLines + labels ----
        val firstDay = Instant.ofEpochMilli(wStart).atZone(offset).toLocalDate()
        val lastDay = Instant.ofEpochMilli(wEnd).atZone(offset).toLocalDate()
        var d = firstDay
        // sp — chart text must respect the system + in-app font scales;
        // these were dp until the readability audit, i.e. never scaled
        labelPaint.textSize = with(density) { 13.sp.toPx() }
        extremumPaint.textSize = with(density) { 13.sp.toPx() }
        accentPaint.textSize = with(density) { 13.sp.toPx() }
        // far zoom = beyond ~10 days — day dividers/6h ticks turn to noise;
        // keep month-start dividers and label Mondays + month starts instead
        val far = visibleMillis > 10L * 24 * 3600_000
        while (!d.isAfter(lastDay)) {
            val t0 = d.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
            val t1 = t0 + 24 * 3600_000L
            if (t1 > wStart && t0 < wEnd) {
                val x0 = x(maxOf(t0, wStart))
                val x1 = x(minOf(t1, wEnd))
                val monthStart = d.dayOfMonth == 1
                if (t0 >= wStart && (!far || monthStart) && showGrid) {
                    drawLine(
                        if (monthStart && far) dayDivider.copy(alpha = 0.4f) else dayDivider,
                        Offset(x(t0), padTopPx), Offset(x(t0), padTopPx + chartH), 1f,
                        pathEffect = dayDividerFx)
                }
                if (!far) {
                    // small tick at 6h intervals
                    for (hh in longArrayOf(6, 12, 18)) {
                        val tx = x(t0 + hh * 3600_000)
                        if (tx in padLeftPx..w) {
                            drawLine(gridLine, Offset(tx, padTopPx + chartH), Offset(tx, padTopPx + chartH + with(density) { 4.dp.toPx() }), 1f)
                        }
                    }
                }
                val cx = (x0 + x1) / 2
                if (cx > padLeftPx) {
                    if (!far && x1 - x0 > with(density) { 46.dp.toPx() }) {
                        drawContext.canvas.nativeCanvas.drawText(
                            d.format(dayFmt),
                            cx.coerceIn(padLeftPx + 30f, w - 30f), h - 4f, labelPaint
                        )
                    } else if (far &&
                        (monthStart || d.dayOfWeek == java.time.DayOfWeek.MONDAY)) {
                        drawContext.canvas.nativeCanvas.drawText(
                            d.format(monthFmt),
                            cx.coerceIn(padLeftPx + 34f, w - 34f), h - 4f, labelPaint
                        )
                    }
                }
            }
            d = d.plusDays(1)
        }

        // ---- y-axis ticks — labels inside the chart, no left gutter ----
        val step = Format.niceStep(span / 4)
        var tv = floor(minH / step) * step
        var topTickDrawn = false
        labelPaint.textAlign = android.graphics.Paint.Align.LEFT
        while (tv <= maxH + 0.0001) {
            val ty = y(tv)
            if (ty in padTopPx..(padTopPx + chartH)) {
                if (showGrid)
                    drawLine(gridLine, Offset(padLeftPx, ty), Offset(w, ty), 1f)
                var txt = if (abs(tv) < 0.005) "0" else String.format(Locale.US, "%.2f", tv).trimEnd('0').trimEnd('.')
                drawContext.canvas.nativeCanvas.drawText(txt, padLeftPx + with(density) { 4.dp.toPx() }, ty - with(density) { 2.dp.toPx() }, labelPaint)
                topTickDrawn = true
            }
            tv += step
        }
        labelPaint.textAlign = android.graphics.Paint.Align.CENTER
        // unit rides inside the Now label — every other corner is spoken for

        // ---- curve (fill + stroke) or per-day range bars — both draw during
        // the morph so the transition shows one shape becoming the other ----
        // O(1) amortized sampling via the remembered sampler's cursor —
        // rebuilt only when the event list itself changes
        if (m < 1f) {
            strokePath.rewind(); fillPath.rewind(); sheenPath.rewind()
            // sheen rides ~6dp under the curve with a slow sine wobble —
            // surface light on the water. driftPx is a whole number of
            // wavelengths per sceneT loop so the wrap is seamless.
            val sheenWl = with(density) { 130.dp.toPx() }
            val sheenDrift = sheenWl * 8f
            var px = padLeftPx
            var first = true
            while (px <= w) {
                val t = wStart + ((px - padLeftPx) / chartW * visibleMillis).toLong()
                val hv = (sampler.at(t) ?: minH) * unitFactor
                val py = y(hv).coerceIn(0f, h)
                val sy = if (living) {
                    val wob = sin((px - sceneT * sheenDrift) / sheenWl * 6.2831855f) *
                        with(density) { 1.4.dp.toPx() }
                    (py + with(density) { 6.dp.toPx() } + wob).coerceIn(0f, h)
                } else Float.NaN
                if (first) {
                    strokePath.moveTo(px, py); fillPath.moveTo(px, py)
                    if (living) sheenPath.moveTo(px, sy)
                    first = false
                } else {
                    strokePath.lineTo(px, py); fillPath.lineTo(px, py)
                    if (living) sheenPath.lineTo(px, sy)
                }
                px += 2f
            }
            fillPath.lineTo(w, padTopPx + chartH)
            fillPath.lineTo(padLeftPx, padTopPx + chartH)
            fillPath.close()
            val curveA = (1f - m)
            drawPath(fillPath, Brush.verticalGradient(
                listOf(curveFillTop.copy(alpha = (curveFillTop.alpha * curveA * fillScale).coerceIn(0f, 1f)),
                    curveFillBottom.copy(alpha = (curveFillBottom.alpha * curveA * fillScale).coerceIn(0f, 1f))),
                startY = padTopPx, endY = padTopPx + chartH))
            // entrance: stroke draws itself on left→right via path trim
            if (reveal.value < 1f) {
                // forceClosed must stay false — a closed measure adds a
                // straight closing chord (last point → first point), which the
                // trimmed segment would draw as a line across the whole chart
                pathMeasure.setPath(strokePath, false)
                segPath.rewind()
                pathMeasure.getSegment(0f, pathMeasure.length * reveal.value, segPath, true)
                drawPath(segPath, curveTop.copy(alpha = curveA),
                    style = Stroke(with(density) { 2.5.dp.toPx() }))
            } else {
                drawPath(strokePath, curveTop.copy(alpha = curveA),
                    style = Stroke(with(density) { 2.5.dp.toPx() }))
            }
            // surface sheen — clipped inside the fill so it can only ever
            // live on the water, never over the crisp curve stroke
            if (living) {
                drawContext.canvas.save()
                drawContext.canvas.nativeCanvas.clipPath(fillPath.asAndroidPath())
                drawPath(sheenPath, sheenColor.copy(
                    alpha = 0.15f * curveA * reveal.value),
                    style = Stroke(with(density) { 3.2.dp.toPx() }))
                drawContext.canvas.restore()
            }
        }
        if (m > 0f) {
            // per-day min→max bars + faint envelope outlines — the
            // spring/neap cycle reads straight off the bar heights; bars
            // bloom outward from each day's midline during the morph
            val topLine = topLinePath; val botLine = botLinePath
            topLine.rewind(); botLine.rewind()
            var tp = true
            val barW = (chartW / data.days.size.coerceAtLeast(1) * 0.5f)
                .coerceIn(with(density) { 2.dp.toPx() }, with(density) { 14.dp.toPx() })
            for (day in data.days) {
                val evs = day.events
                if (evs.isEmpty()) continue
                val d0 = LocalDate.parse(day.date).atStartOfDay().atZone(offset).toInstant().toEpochMilli()
                val dMid = d0 + 12 * 3600_000L
                if (dMid < wStart || dMid > wEnd) continue
                val lo = evs.minOf { it.heightMeters } * unitFactor
                val hi = evs.maxOf { it.heightMeters } * unitFactor
                val cx = x(dMid)
                val yMid = (y(hi) + y(lo)) / 2f
                val yTop = yMid + (y(hi) - yMid) * m
                val yBot = yMid + (y(lo) - yMid) * m
                drawRoundRect(
                    color = curveTop.copy(alpha = 0.55f * m),
                    topLeft = Offset(cx - barW / 2f, yTop),
                    size = androidx.compose.ui.geometry.Size(barW, (yBot - yTop).coerceAtLeast(2f * m)),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f),
                )
                if (tp) { topLine.moveTo(cx, yTop); botLine.moveTo(cx, yBot); tp = false }
                else { topLine.lineTo(cx, yTop); botLine.lineTo(cx, yBot) }
            }
            drawPath(topLine, curveTop.copy(alpha = 0.5f * m),
                style = Stroke(with(density) { 1.dp.toPx() }))
            drawPath(botLine, curveTop.copy(alpha = 0.5f * m),
                style = Stroke(with(density) { 1.dp.toPx() }))
        }

        // ---- extrema labels: stacked "2:26 AM / 12.4'" like the reference —
        // highs get [time, height] above the dot, lows get [height, time]
        // below it; baselines come from font metrics so lines never merge
        val now = nowMillis
        val nx = if (now in wStart..wEnd) x(now) else Float.NaN
        val nextExtremum = TideMath.nextEvent(events, now)?.epochMillis
        val placedLabels = mutableListOf<androidx.compose.ui.geometry.Rect>()
        if (!rangeMode && visibleMillis <= 5L * 24 * 3600_000 && showMarkers) {
            val placed = placedLabels
            extremumPaint.textAlign = android.graphics.Paint.Align.CENTER
            accentPaint.textAlign = android.graphics.Paint.Align.CENTER
            labelPaint.textAlign = android.graphics.Paint.Align.CENTER
            val dotR = with(density) { 3.dp.toPx() }
            val dotGap = with(density) { 5.dp.toPx() }
            val lineGap = 3f
            val topPad = padTopPx
            val plotBottom = padTopPx + chartH
            for (e in events) {
                if (e.epochMillis < wStart || e.epochMillis > wEnd) continue
                val ex = x(e.epochMillis)
                val ey = y(e.heightMeters * unitFactor)
                val timeStr = Instant.ofEpochMilli(e.epochMillis).atZone(offset).format(hourFmt)
                val hStr = String.format(Locale.US, "%.2f", e.heightMeters * unitFactor)
                val tw = extremumPaint.measureText(timeStr)
                val hw = labelPaint.measureText(hStr)
                val halfW = maxOf(tw, hw) / 2f + with(density) { 3.dp.toPx() }
                val isNext = e.epochMillis == nextExtremum
                val timePaint = if (isNext) accentPaint else extremumPaint

                // stacked baselines — highs above the dot, lows below
                var above = e.type == TideType.HIGH
                fun layout(): Pair<Float, Float> {
                    val hb = if (above) ey - dotR - dotGap - labelPaint.descent()
                        else ey + dotR + dotGap - labelPaint.ascent()
                    val tb = if (above)
                        hb + labelPaint.ascent() - extremumPaint.descent() - lineGap
                    else hb + labelPaint.descent() - extremumPaint.ascent() + lineGap
                    return hb to tb
                }
                var (hBase, tBase) = layout()
                // flip the label block when it would clip off the plot —
                // lows that fall past the bottom go above, highs that would
                // clip the top edge drop below the peak
                if (!above && tBase > plotBottom - 2f) {
                    above = true
                    val p = layout(); hBase = p.first; tBase = p.second
                } else if (above && tBase - extremumPaint.textSize < topPad) {
                    above = false
                    val p = layout(); hBase = p.first; tBase = p.second
                    if (tBase > plotBottom - 2f) {   // no room either side — clamp
                        above = true
                        val p2 = layout(); hBase = p2.first
                        tBase = topPad + extremumPaint.textSize
                    }
                }
                var lx = ex.coerceIn(padLeftPx + halfW, w - halfW)
                // dodge the Now line and buoy (18dp clearance covers the
                // scaled buoy float + wake rings so digits never overlap it)
                val buoyClear = with(density) { 18.dp.toPx() }
                if (!nx.isNaN() && abs(lx - nx) < halfW + buoyClear) {
                    lx = if (lx >= nx) nx + halfW + buoyClear
                    else nx - halfW - buoyClear
                    lx = lx.coerceIn(padLeftPx + halfW, w - halfW)
                }
                // dodge already-placed labels — slide right, else drop
                val rcTop = minOf(tBase - extremumPaint.textSize, hBase - labelPaint.textSize)
                var rc = androidx.compose.ui.geometry.Rect(
                    lx - halfW, rcTop, lx + halfW, maxOf(tBase, hBase) + 2f)
                var dropped = false
                for (o in placed) {
                    if (o.overlaps(rc)) {
                        val nl = o.right + with(density) { 6.dp.toPx() }
                        if (nl + rc.width > w) { dropped = true; break }
                        rc = androidx.compose.ui.geometry.Rect(
                            nl, rc.top, nl + rc.width, rc.bottom)
                    }
                }
                if (!dropped) {
                    val cx = rc.left + rc.width / 2f
                    // label density: "compact" drops the time line, "hidden"
                    // drops both — the dodged rect keeps its slot either way
                    if (above) {
                        if (labelDensity == "full")
                            drawContext.canvas.nativeCanvas.drawText(timeStr, cx, tBase, timePaint)
                        if (labelDensity != "hidden")
                            drawContext.canvas.nativeCanvas.drawText(hStr, cx, hBase, labelPaint)
                    } else {
                        if (labelDensity != "hidden")
                            drawContext.canvas.nativeCanvas.drawText(hStr, cx, hBase, labelPaint)
                        if (labelDensity == "full")
                            drawContext.canvas.nativeCanvas.drawText(timeStr, cx, tBase, timePaint)
                    }
                    placed.add(rc)
                }
                // the upcoming extremum — the one the summary card names — gets
                // the accent halo tying the chart to the card
                if (isNext) {
                    drawCircle(accentColor.copy(alpha = 0.35f), with(density) { 7.dp.toPx() }, Offset(ex, ey))
                }
                drawCircle(if (e.type == TideType.HIGH) highDotColor else lowDotColor,
                    dotR, Offset(ex, ey))
            }
            extremumPaint.textAlign = android.graphics.Paint.Align.CENTER
        } else if (!rangeMode && visibleMillis <= 12L * 24 * 3600_000 && showMarkers) {
            // plain dots until ~12d — past that they're a solid stripe
            for (e in events) {
                if (e.epochMillis < wStart || e.epochMillis > wEnd) continue
                if (e.epochMillis == nextExtremum) {
                    drawCircle(accentColor.copy(alpha = 0.35f), with(density) { 7.dp.toPx() },
                        Offset(x(e.epochMillis), y(e.heightMeters * unitFactor)))
                }
                drawCircle(if (e.type == TideType.HIGH) highDotColor else lowDotColor,
                    with(density) { 3.dp.toPx() },
                    Offset(x(e.epochMillis), y(e.heightMeters * unitFactor)))
            }
        }

        // ---- sun / moon markers — clutter past ~8 days ----
        if (showSunMoon && !rangeMode && visibleMillis <= 8L * 24 * 3600_000) {
            for (day in data.days) {
                drawSunMoon(day, offset, ::x, { t -> y((sampler.at(t) ?: 0.0) * unitFactor) }, wStart, wEnd, padTopPx + chartH, density, w, padTopPx, placedLabels)
            }
        }

        // ---- now line + dot + label ----
        if (showNowLine && now in wStart..wEnd) {
            drawLine(
                NowColor, Offset(nx, padTopPx), Offset(nx, padTopPx + chartH), with(density) { 1.5.dp.toPx() },
                pathEffect = nowLineFx
            )
            val nowH = sampler.at(now)
            if (nowH != null) {
                // halo + dot on the curve — the "where am I" anchor; a slow
                // sonar ping keeps the eye anchored without shouting
                val ny = y(nowH * unitFactor)
                if (nowPing > 0f) {
                    drawCircle(
                        NowColor.copy(alpha = 0.35f * (1f - nowPing)),
                        with(density) { 9.dp.toPx() } + nowPing * with(density) { 14.dp.toPx() },
                        Offset(nx, ny), style = Stroke(with(density) { 1.5.dp.toPx() }))
                }
                drawCircle(NowColor.copy(alpha = 0.25f), with(density) { 9.dp.toPx() }, Offset(nx, ny))
                drawCircle(NowColor, with(density) { 4.dp.toPx() }, Offset(nx, ny))
                val txt = "Now  ${String.format(Locale.US, "%.2f", nowH * unitFactor)} $unitLabel"
                extremumPaint.textAlign = android.graphics.Paint.Align.CENTER
                // glass tag instead of bare text — the chart's only heading
                // that can land over ink, so it gets its own capsule
                val padX = with(density) { 9.dp.toPx() }
                val padY = with(density) { 3.5.dp.toPx() }
                val tw = extremumPaint.measureText(txt)
                val baseY = padTopPx - with(density) { 10.dp.toPx() }
                val pillW = tw + padX * 2f
                val pillH = extremumPaint.descent() - extremumPaint.ascent() + padY * 2f
                val pcx = nx.coerceIn(padLeftPx + pillW / 2f, w - pillW / 2f)
                val rectTop = baseY + extremumPaint.ascent() - padY
                drawRoundRect(Color(0xC2142038),
                    topLeft = Offset(pcx - pillW / 2f, rectTop),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(pillH / 2f))
                drawRoundRect(NowColor.copy(alpha = 0.45f),
                    topLeft = Offset(pcx - pillW / 2f, rectTop),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(pillH / 2f),
                    style = Stroke(with(density) { 1.dp.toPx() }))
                drawContext.canvas.nativeCanvas.drawText(txt, pcx, baseY, extremumPaint)
            }
        }

        // ---- cursor ----
        cursorMillis?.let { c ->
            if (c in wStart..wEnd) {
                val cx = x(c)
                drawLine(
                    cursorColor.copy(alpha = 0.7f), Offset(cx, padTopPx), Offset(cx, padTopPx + chartH), with(density) { 1.dp.toPx() },
                    pathEffect = cursorFx
                )
                val snapped = cursorEvent
                val hv = snapped?.heightMeters ?: sampler.at(c)
                if (hv != null) {
                    val tStr = Instant.ofEpochMilli(c).atZone(offset).format(hourFmt)
                    val txt = if (snapped != null)
                        "${if (snapped.type == TideType.HIGH) "High" else "Low"}  $tStr  " +
                            "${String.format(Locale.US, "%.2f", hv * unitFactor)} $unitLabel"
                    else
                        "$tStr  ${String.format(Locale.US, "%.2f", hv * unitFactor)} $unitLabel"
                    if (snapped != null) {
                        // accent ring marks the snapped extremum on the curve
                        drawCircle(NowColor.copy(alpha = 0.3f), with(density) { 8.dp.toPx() },
                            Offset(cx, y(hv * unitFactor)))
                        drawCircle(NowColor, with(density) { 3.5f.dp.toPx() },
                            Offset(cx, y(hv * unitFactor)))
                    }
                    // Now tag already occupies the top strip — drop the cursor
                    // label rather than stack two headings at the same Y
                    val collidesWithNow = !nx.isNaN() &&
                        abs(cx - nx) < with(density) { 90.dp.toPx() }
                    if (!collidesWithNow) {
                        drawContext.canvas.nativeCanvas.drawText(txt,
                            cx.coerceIn(padLeftPx + 60f, w - 60f),
                            padTopPx - with(density) { 10.dp.toPx() }, extremumPaint)
                    }
                }
            }
        }

        // ---- living ocean: the buoy rides the waterline at the scrub
        // cursor (or "now" at rest); the crab patrols the seabed. Both
        // fade out through the curve→range morph via creatureA ----
        if (living && m < 0.98f) {
            val creatureA = (1f - m).coerceIn(0f, 1f)
            val bt = (cursorMillis?.takeIf { it in wStart..wEnd } ?: now)
                .takeIf { it in wStart..wEnd }
            val bh = bt?.let { sampler.at(it) }
            if (bt != null && bh != null) {
                val swell = (seaState?.swellHeightM ?: 0.6).coerceIn(0.0, 4.0)
                val bobAmp = with(density) { (1.2f + swell * 0.9f).dp.toPx() }
                val phase = sceneT * 6.2831855f
                val bx = x(bt)
                val waterY = y(bh * unitFactor) + sin(phase) * bobAmp
                // integer cycle counts only — a fractional rate would snap
                // the rock angle at every sceneT loop restart
                val rock = sin(phase * 2f + 1.1f) * 7f
                // trailing wake rings first so the hull draws over them
                drawBuoyWake(bx, waterY, sceneT, density,
                    sheenColor.copy(alpha = creatureA))
                drawBuoy(Offset(bx, waterY), rock, density,
                    buoyHull.copy(alpha = creatureA),
                    buoyFloat.copy(alpha = creatureA),
                    accentColor.copy(alpha = creatureA))
            }
            // crab — ping-pong patrol along the seabed; far zoom turns it
            // to noise, so it only patrols the near/mid window
            if (visibleMillis <= 5L * 24 * 3600_000) {
                val crabHalf = with(density) { 16.dp.toPx() }
                // two ~1.8s pause-and-scratch windows per 30s loop — same
                // patrol warp as MiniCurve so both surfaces tell one story
                fun winDist(t: Float, a: Float, b: Float) = when {
                    t < a -> a - t; t > b -> t - b; else -> 0f }
                val scratch = (1f - minOf(
                    winDist(crabT, 0.31f, 0.37f),
                    winDist(crabT, 0.81f, 0.87f)) / 0.02f)
                    .coerceIn(0f, 1f)
                val still = 1f - scratch
                val patrolT = when {
                    crabT < 0.31f -> crabT / 0.88f
                    crabT < 0.37f -> 0.31f / 0.88f
                    crabT < 0.81f -> 0.31f / 0.88f + (crabT - 0.37f) / 0.88f
                    crabT < 0.87f -> 0.31f / 0.88f + (0.81f - 0.37f) / 0.88f
                    else -> 0.31f / 0.88f + (0.81f - 0.37f) / 0.88f +
                        (crabT - 0.87f) / 0.88f
                }.coerceIn(0f, 1f)
                val tri = 1f - abs(1f - 2f * patrolT)
                val spanX = (chartW - crabHalf * 2f).coerceAtLeast(0f)
                val cx = padLeftPx + crabHalf + tri * spanX
                val dir = if (patrolT < 0.5f) 1f else -1f
                val scurry = sin(crabT * 6.2831855f * 8f) *
                    with(density) { 1.1.dp.toPx() } * still
                drawCrab(
                    Offset(cx, padTopPx + chartH -
                        with(density) { 9.dp.toPx() } + scurry -
                        scratch * with(density) { 0.8.dp.toPx() }),
                    dir, density, crabColor.copy(alpha = creatureA))
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSunMoon(
    day: DayTides,
    offset: ZoneId,
    x: (Long) -> Float,
    yAt: (Long) -> Float,
    wStart: Long,
    wEnd: Long,
    bottom: Float,
    density: androidx.compose.ui.unit.Density,
    canvasW: Float,
    plotTop: Float,
    placedLabels: List<androidx.compose.ui.geometry.Rect> = emptyList(),
) {
    val nc = drawContext.canvas.nativeCanvas
    val sunR = with(density) { 6.5f.dp.toPx() }
    val moonR = with(density) { 6f.dp.toPx() }
    val iconHalf = with(density) { 9f.dp.toPx() }
    val cueH = with(density) { 4f.dp.toPx() }
    val gap = with(density) { 4f.dp.toPx() }

    // Marker stays anchored to its true time on the curve; when a low point
    // would push the glyph past the plot bottom (or into an extremum text
    // label) it lifts and a hairline connector keeps the association honest.
    fun drawAnchored(t: Long, draw: (Float, Float) -> Unit) {
        if (t < wStart || t > wEnd) return
        val cx = x(t).coerceIn(iconHalf, canvasW - iconHalf)
        val trueCy = yAt(t)
        var cy = trueCy
        val maxCy = bottom - iconHalf - cueH - 1f
        if (cy > maxCy) cy = maxCy
        val box = androidx.compose.ui.geometry.Rect(
            cx - iconHalf - gap, cy - iconHalf - gap,
            cx + iconHalf + gap, cy + iconHalf + cueH + gap)
        for (lbl in placedLabels) {
            if (lbl.overlaps(box)) {
                cy = minOf(cy, lbl.top - iconHalf - cueH - gap)
            }
        }
        if (cy < plotTop + iconHalf) {
            cy = plotTop + iconHalf
        }
        if (kotlin.math.abs(cy - trueCy) > 2f) {
            drawLine(
                SunColor.copy(alpha = 0.35f),
                Offset(cx, trueCy), Offset(cx, cy), with(density) { 1.dp.toPx() })
        }
        draw(cx, cy)
    }

    day.sunrise?.let { t -> drawAnchored(t) { cx, cy ->
        CelestialIcons.drawSunMarker(nc, cx, cy, sunR, SunColor.toArgb(), true) } }
    day.sunset?.let { t -> drawAnchored(t) { cx, cy ->
        CelestialIcons.drawSunMarker(nc, cx, cy, sunR, SunsetColor.toArgb(), false) } }
    day.moonrise?.let { t -> drawAnchored(t) { cx, cy ->
        CelestialIcons.drawMoonMarker(nc, cx, cy, moonR, day.moonPhase, day.moonIllumination,
            MoonColor.toArgb(), android.graphics.Color.argb(110, 30, 42, 54), true) } }
    day.moonset?.let { t -> drawAnchored(t) { cx, cy ->
        CelestialIcons.drawMoonMarker(nc, cx, cy, moonR, day.moonPhase, day.moonIllumination,
            MoonColor.toArgb(), android.graphics.Color.argb(110, 30, 42, 54), false) } }
}


