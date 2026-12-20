package com.nicetide.tides.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideTokens
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * "Today" — the ocean window. A centered masthead names the place and carries
 * local time, conditions and provenance; the live hero (giant height with an
 * inline direction glyph, next-event line) floats above a full-bleed tide
 * curve; an instrument ribbon of sun/moon/range facts rides the waterline,
 * expanding into the day's details on demand.
 */
@Composable
fun TodayScreen(
    data: TideData,
    units: String,
    timeFormat: String,
    offset: ZoneId,
    now: Long,
    windUnit: String = "auto",
    tempUnit: String = "auto",
    dateFormat: String = "us",
    chartFill: Float = 1f,
    chartLabels: String = "full",
    chartMarkers: Boolean = true,
    chartNowline: Boolean = true,
    chartNight: Boolean = true,
    /** user-facing place name for the masthead title. */
    placeName: String = "",
    /** true while stale/offline data is being served — colors provenance. */
    stale: Boolean = false,
    /** conditions line → Weather tab. */
    onWeather: (() -> Unit)? = null,
    /** glance-row celestial cells → Solunar tab. */
    onSolunar: (() -> Unit)? = null,
    /** glance-row range cell → Tables tab. */
    onTables: (() -> Unit)? = null,
    /** masthead title → Places. */
    onOpenLocations: (() -> Unit)? = null,
    /** night-band toggle living on the hero curve. */
    onNightToggle: (() -> Unit)? = null,
    /** merged forecast for the outlook line (Open-Meteo chain). */
    loadWeather: suspend (Double, Double) -> com.nicetide.tides.data.WeatherReport? =
        { _, _ -> null },
    /** no-tide places only: nearest covered station for the explore card. */
    loadNearestTide: suspend (Double, Double) -> com.nicetide.tides.data.TideLocation? =
        { _, _ -> null },
    /** tap on the explore card — switches to the nearest covered station. */
    onExploreTides: ((com.nicetide.tides.data.TideLocation) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val report by androidx.compose.runtime.produceState<
        com.nicetide.tides.data.WeatherReport?>(
        null, data.latitude, data.longitude) {
        val la = data.latitude; val lo = data.longitude
        if (la != null && lo != null) value = loadWeather(la, lo)
    }
    val today = LocalDate.now(offset)
    // browsable day — the curve is the interface, so swiping days moves the
    // whole screen: hero number, events, celestial and curve all follow
    val todayIdx = data.days.indexOfFirst { it.date == today.toString() }
        .coerceAtLeast(0)
    // the pager owns day position — swiping moves hero + curve as one
    // ocean window sliding under the fixed instrument chrome
    val pageCount = maxOf(1, data.days.size)
    val pagerState = rememberPagerState(initialPage = todayIdx) { pageCount }
    val dayIdx = pagerState.settledPage.coerceIn(0, pageCount - 1)
    val day = data.days.getOrNull(dayIdx)
    val date = day?.let { LocalDate.parse(it.date) } ?: today
    val isToday = date == today
    // a new ocean — land on the new station's today instead of whichever
    // page the previous location happened to be browsing
    androidx.compose.runtime.LaunchedEffect(data.locationSlug, pageCount) {
        val target = todayIdx.coerceIn(0, pageCount - 1)
        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
    }
    var detailsOpen by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(false)
    }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val goDay: (Int) -> Unit = { delta ->
        val n = (pagerState.settledPage + delta).coerceIn(0, pageCount - 1)
        if (n != pagerState.settledPage) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { pagerState.animateScrollToPage(n) }
        }
    }

    val dayLo = day?.events?.minOfOrNull { it.heightMeters }
    val dayHi = day?.events?.maxOfOrNull { it.heightMeters }
    val dayRange = if (dayLo != null && dayHi != null) dayHi - dayLo else null

    Column(
        modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // the masthead names this ocean — the place is the title of the
        // window and its own selector, with local time, live conditions
        // and provenance breathing underneath
        OceanMasthead(
            placeName = placeName.ifBlank {
                data.locationName.substringBefore(",") },
            data = data,
            stale = stale,
            offset = offset,
            timeFormat = timeFormat,
            now = now,
            units = units,
            windUnit = windUnit,
            tempUnit = tempUnit,
            onOpenLocations = onOpenLocations,
            onWeather = onWeather,
            // short viewports starve the ocean window to nothing — drop the
            // display-size title stack for a one-line masthead there
            compact = androidx.compose.ui.platform.LocalConfiguration.current
                .screenHeightDp < 500,
        )

        // advisory chip — opens an in-app detail sheet rendering the issuing
        // agency's bulletin; several advisories expand into a chooser first
        if (data.advisories.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val context = LocalContext.current
            var advisoryMenu by remember { mutableStateOf(false) }
            var advisoryDetail by remember {
                mutableStateOf<com.nicetide.tides.data.Advisory?>(null) }
            val openAdvisory: (com.nicetide.tides.data.Advisory) -> Unit = { a ->
                if (a.hasDetail()) advisoryDetail = a
                else if (a.url.isNotBlank()) runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse(a.url)))
                }
            }
            advisoryDetail?.let {
                AdvisorySheet(it, offset, timeFormat) { advisoryDetail = null }
            }
            val severe = data.advisories.first().severity.let {
                it.equals("Extreme", true) || it.equals("Severe", true) ||
                    it.equals("Red", true)
            }
            val advColor = if (severe) MaterialTheme.colorScheme.error
                else androidx.compose.ui.graphics.Color(TideTokens.WARNING)
            GlassCard(corner = TideRadius.Pill) {
                Box {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(TideRadius.Pill))
                            .clickable(
                                role = androidx.compose.ui.semantics.Role.Button) {
                                if (data.advisories.size == 1)
                                    openAdvisory(data.advisories.first())
                                else advisoryMenu = true
                            }
                            .semantics {
                                contentDescription =
                                    "Weather advisory — tap for details"
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = advColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            data.advisories.first().event +
                                if (data.advisories.size > 1)
                                    " +${data.advisories.size - 1}" else "",
                            style = MaterialTheme.typography.labelLarge,
                            color = advColor,
                        )
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = advisoryMenu,
                        onDismissRequest = { advisoryMenu = false },
                    ) {
                        data.advisories.forEach { a ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(a.event,
                                            style = MaterialTheme.typography
                                                .titleSmall)
                                        if (a.source.isNotBlank()) Text(
                                            a.source,
                                            style = MaterialTheme.typography
                                                .labelSmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurface.copy(alpha = 0.6f),
                                        )
                                    }
                                },
                                onClick = {
                                    advisoryMenu = false
                                    openAdvisory(a)
                                },
                            )
                        }
                    }
                }
            }
        }

        // synthesized offline data gets the same warning treatment as advisories —
        // honesty about provenance is part of the interface
        if (data.estimated) {
            Spacer(Modifier.height(8.dp))
            GlassCard(corner = TideRadius.Pill) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.Warning,
                        contentDescription = null,
                        tint = androidx.compose.ui.graphics.Color(TideTokens.WARNING),
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Estimated tides",
                        style = MaterialTheme.typography.labelLarge,
                        color = androidx.compose.ui.graphics.Color(TideTokens.WARNING),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // ---- day navigator — the label follows the page that currently
        // dominates the window: it flips exactly when the incoming day
        // crosses halfway, like a physical drum counter ----
        val labelDate = data.days.getOrNull(pagerState.currentPage)
            ?.let { LocalDate.parse(it.date) } ?: today
        DayStrip(
            date = labelDate,
            today = today,
            canPrev = dayIdx > 0,
            canNext = dayIdx < pageCount - 1,
            dateFormat = dateFormat,
            onDay = goDay,
            onToday = { scope.launch {
                pagerState.animateScrollToPage(todayIdx) } },
        )

        Spacer(Modifier.height(6.dp))

        // ---- the ocean window: one page per day — hero + curve slide
        // together as a unit, one body of water moving under glass ----
        // one ruler for every page: the curve a day draws must meet its
        // neighbours at the shared boundary during a swipe, so the y-range
        // is computed once over the whole series instead of per page
        val sharedRange = remember(data.allEvents) {
            TideMath.heightRange(data.allEvents) }
        // the glance row and details sheet float ON the water — the curve
        // runs full-bleed to the window's bottom edge. Reserve their
        // measured height so curve geometry stays clear of the overlay.
        var overlayH by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableIntStateOf(0) }
        val overlayReserve = with(LocalDensity.current) { overlayH.toDp() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        androidx.compose.runtime.key(data.locationSlug) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                DayPage(page, data, units, timeFormat, offset, now, today,
                    chartFill, chartLabels, chartMarkers, chartNowline,
                    chartNight, onNightToggle, sharedRange,
                    bottomReserve = overlayReserve,
                    loadNearestTide = loadNearestTide,
                    onExploreTides = onExploreTides,
                    outlookLine = report?.let { r ->
                        com.nicetide.tides.data.Insights.outlook(
                            r, now, offset, timeFormat, units, windUnit) })
            }
        }

        // weather scene — rain/snow/clouds/sun over the water, drawn above
        // the curve but under the glance overlay; no-ops without a report
        // or when ambient motion isn't "full". The scene follows the
        // browsed day: today anchors at the real time, other pages anchor
        // at that day's mid-afternoon forecast.
        val sceneAnchor = if (isToday) now else date.atTime(15, 0)
            .atZone(offset).toInstant().toEpochMilli()
        val sceneDaylight = androidx.compose.runtime.remember(
            data.days, sceneAnchor, offset) {
            com.nicetide.tides.data.daylightNow(data.days, sceneAnchor, offset) }
        WeatherParticles(
            scene = androidx.compose.runtime.remember(report, sceneAnchor) {
                com.nicetide.tides.data.sceneWeather(report, sceneAnchor) },
            daylight = sceneDaylight,
            // the sun lives on the screen-level sky layer so its bloom
            // can reach the status-bar corner — this window keeps the
            // rain, clouds, fog and wind streaks
            showSun = false,
            modifier = Modifier.fillMaxSize())

        // ---- glance line: sun + moon + range at a glance, Details expands ----
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .onSizeChanged { overlayH = it.height }) {
        GlanceRow(day, dayRange, offset, timeFormat, units, detailsOpen,
            onSolunar = onSolunar, onTables = onTables,
            onToggle = {
                detailsOpen = !detailsOpen
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            })

        androidx.compose.animation.AnimatedVisibility(
            visible = detailsOpen,
            enter = androidx.compose.animation.expandVertically(
                motionSpec(androidx.compose.animation.core.tween(TideMotion.SETTLE,
                    easing = TideMotion.EaseOut))) +
                androidx.compose.animation.fadeIn(
                    motionSpec(androidx.compose.animation.core.tween(TideMotion.SETTLE))),
            exit = androidx.compose.animation.shrinkVertically(
                motionSpec(androidx.compose.animation.core.tween(TideMotion.SETTLE,
                    easing = TideMotion.EaseOut))) +
                androidx.compose.animation.fadeOut(
                    motionSpec(androidx.compose.animation.core.tween(TideMotion.SNAPPY))),
        ) {
            DayDetails(day, offset, timeFormat, units)
        }
        }
        }
    }
}

/** One page of the ocean window: on today the live hero (giant height,
 *  direction badge, next-event countdown); on other days the range is the
 *  headline. The curve fills all remaining space — it IS the page. */
@Composable
private fun DayPage(
    page: Int,
    data: TideData,
    units: String,
    timeFormat: String,
    offset: ZoneId,
    now: Long,
    today: LocalDate,
    chartFill: Float = 1f,
    chartLabels: String = "full",
    chartMarkers: Boolean = true,
    chartNowline: Boolean = true,
    chartNight: Boolean = true,
    onNightToggle: (() -> Unit)? = null,
    sharedRange: Pair<Double, Double>? = null,
    outlookLine: String? = null,
    /** canvas bottom space reserved for overlay UI (glance row/details):
     *  the water runs beneath it to the window's edge. */
    bottomReserve: androidx.compose.ui.unit.Dp = 0.dp,
    /** no-tide places only: nearest covered station for the explore card. */
    loadNearestTide: suspend (Double, Double) -> com.nicetide.tides.data.TideLocation? =
        { _, _ -> null },
    /** tap on the explore card — switches to the nearest covered station. */
    onExploreTides: ((com.nicetide.tides.data.TideLocation) -> Unit)? = null,
) {
    val day = data.days.getOrNull(page)
    val date = day?.let { LocalDate.parse(it.date) } ?: today
    val dayStart = date.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
    val dayEnd = dayStart + 24 * 3600_000L
    val isToday = date == today
    // one-time curve hint — persisted; retires forever once the user
    // proves the scrub/pin gesture by actually using it (onInteract)
    val hintPrefs = LocalContext.current.getSharedPreferences(
        "nicetide_hints", android.content.Context.MODE_PRIVATE)
    var curveHintSeen by remember {
        mutableStateOf(hintPrefs.getBoolean("curve_scrub", false)) }
    val markCurveHintSeen: () -> Unit = {
        hintPrefs.edit().putBoolean("curve_scrub", true).apply()
        curveHintSeen = true
    }
    // The headline block — captured once, placed either above the curve
    // (portrait) or beside it (short/wide viewports where stacking would
    // squeeze the chart to nothing). In compact mode the display type and
    // secondary lines shrink to what a short pane can honestly carry.
    val hero: @Composable (compact: Boolean, paneH: androidx.compose.ui.unit.Dp,
            paneW: androidx.compose.ui.unit.Dp) -> Unit =
            hero@{ compact, paneH, paneW ->
        if (isToday) {
            val height = TideMath.heightAt(data.allEvents, now)
            val next = TideMath.nextEvent(data.allEvents, now)
            val rising = TideMath.isRising(data.allEvents, now)
            // flow state — slack near the extrema, else % of the
            // half-cycle's peak rate; same math Tables' FlowCard shows
            val flow = TideMath.flowAt(data.allEvents, now)
            val flowPct = flow?.fraction?.let { (it * 100).roundToInt() }
            val slack = flow != null && flow.fraction < 0.08
            val dirRising = flow?.rising ?: rising
            // the instrument cluster — number, unit and direction read as
            // one baseline; the accent glyph carries the state, no badge
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the hero still grows under text scaling, but at a damped
                // rate — a 2x fontScale won't push "12.34 ft" off the screen,
                // and narrow panes shrink it so the glyph stays on-screen
                val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val heroSp = (104f / (1f + 0.55f * (fs - 1f).coerceAtLeast(0f)))
                    .let { if (compact) minOf(it, paneH.value * 0.46f) else it }
                    .coerceAtMost(paneW.value * 0.23f)
                val heroOffsetSpec = motionSpec(
                    androidx.compose.animation.core.tween<
                        androidx.compose.ui.unit.IntOffset>(TideMotion.SNAPPY))
                val heroFadeSpec = motionSpec(
                    androidx.compose.animation.core.tween<Float>(TideMotion.SNAPPY))
                androidx.compose.animation.AnimatedContent(
                    targetState = height?.let { Format.height(it, units) } ?: "—",
                    transitionSpec = {
                        (androidx.compose.animation.slideInVertically(
                            heroOffsetSpec) { it / 4 } +
                            androidx.compose.animation.fadeIn(heroFadeSpec))
                            .togetherWith(
                                androidx.compose.animation.slideOutVertically(
                                    heroOffsetSpec) { -it / 4 } +
                                androidx.compose.animation.fadeOut(heroFadeSpec))
                    },
                    label = "heroHeight",
                ) { txt ->
                    Text(
                        txt,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = heroSp.sp,
                            lineHeight = (heroSp + 2f).sp,
                            letterSpacing = (-2).sp,
                            fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    if (units == "ft") "ft" else "m",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = if (compact) 20.sp else 30.sp,
                        lineHeight = if (compact) 24.sp else 34.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.padding(start = 2.dp,
                        top = if (compact) 10.dp else 34.dp),
                )
                // direction glyph — morphs on rising↔falling and bobs at a
                // rate ∝ the real flow fraction; ambient-gated like every
                // other living layer (full motion + foregrounded only)
                val glyphLive = ambientLoopsEnabled() && appForegrounded()
                val glyphPhase by
                    androidx.compose.animation.core.rememberInfiniteTransition(
                        "dirGlyph").run {
                    if (glyphLive)
                        animateFloat(
                            0f, 1f,
                            androidx.compose.animation.core.infiniteRepeatable(
                                androidx.compose.animation.core.tween(2400),
                                androidx.compose.animation.core.RepeatMode.Restart),
                            label = "p")
                    else remember { mutableStateOf(-1f) }
                }
                // bigger hero glyph — the amplitude scales with it so the
                // bob still reads at the new size
                val bobAmp = with(LocalDensity.current) {
                    (((flow?.fraction ?: 0.4) * 5.0).toFloat()).dp.toPx() }
                val dirOffsetSpec = motionSpec(
                    androidx.compose.animation.core.tween<
                        androidx.compose.ui.unit.IntOffset>(TideMotion.SNAPPY))
                val dirFadeSpec = motionSpec(
                    androidx.compose.animation.core.tween<Float>(TideMotion.SNAPPY))
                androidx.compose.animation.AnimatedContent(
                    targetState = dirRising,
                    transitionSpec = {
                        (androidx.compose.animation.slideInVertically(
                            dirOffsetSpec) {
                                if (targetState) it / 3 else -it / 3 } +
                            androidx.compose.animation.fadeIn(dirFadeSpec))
                            .togetherWith(
                                androidx.compose.animation.slideOutVertically(
                                    dirOffsetSpec) {
                                        if (targetState) -it / 3 else it / 3 } +
                                androidx.compose.animation.fadeOut(dirFadeSpec))
                    },
                    label = "dirGlyph",
                    modifier = Modifier.padding(start = 10.dp)
                        .graphicsLayer {
                            translationY = if (glyphPhase >= 0f)
                                kotlin.math.sin(glyphPhase * 6.2831855f) *
                                    bobAmp
                            else 0f },
                ) { dir ->
                    Icon(
                        if (dir) Icons.Outlined.ArrowUpward
                            else Icons.Outlined.ArrowDownward,
                        contentDescription = if (dir) "Tide is rising"
                            else "Tide is falling",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(
                            if (compact) 55.dp else 75.dp),
                    )
                }
            }
            // Two-tier status stack so the flow badge and the next-extremum
            // countdown never wrap with a dangling em-dash:
            //   Line 1: "Rising  ·  18% of peak" (or "Slack water")
            //   Line 2: "High 15.52 ft at 1:53 pm  ·  in 18 min"
            val stateStr = when {
                slack -> "Slack water"
                flow != null -> (if (dirRising) "Rising" else "Falling") +
                    "  ·  ${flowPct ?: 0}% of peak"
                else -> if (rising) "Rising" else "Falling"
            }
            Surface(
                shape = RoundedCornerShape(TideRadius.Pill),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
            ) {
                Text(
                    stateStr,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                )
            }
            next?.let {
                val cdMin = TideMath.countdownTo(it, now) / 60_000
                val cdStr = if (cdMin >= 60)
                    "${cdMin / 60} hr ${cdMin % 60} min" else "$cdMin min"
                val cdKey = if (cdMin <= 0) "now" else "in $cdStr"
                val haptics = LocalHapticFeedback.current
                var lastNowEvent by remember {
                    mutableStateOf<Long?>(null) }
                androidx.compose.runtime.LaunchedEffect(cdKey) {
                    if (cdKey == "now" && lastNowEvent != it.epochMillis) {
                        lastNowEvent = it.epochMillis
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
                val cdOffsetSpec = motionSpec(
                    androidx.compose.animation.core.tween<
                        androidx.compose.ui.unit.IntOffset>(TideMotion.SNAPPY))
                val cdFadeSpec = motionSpec(
                    androidx.compose.animation.core.tween<Float>(TideMotion.SNAPPY))
                val eventPrefix = (if (it.type == TideType.HIGH) "High " else "Low ") +
                    Format.heightWithUnit(it.heightMeters, units) +
                    " at " +
                    Format.time(it.epochMillis, offset, timeFormat)
                        .lowercase(java.util.Locale.US) + "  ·  "
                val lineStyle = if (compact)
                    MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum")
                else MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp, lineHeight = 22.sp,
                    fontFeatureSettings = "tnum")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Text(
                        eventPrefix,
                        style = lineStyle,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        maxLines = 1,
                    )
                    androidx.compose.animation.AnimatedContent(
                        targetState = cdKey,
                        transitionSpec = {
                            (androidx.compose.animation.slideInVertically(
                                cdOffsetSpec) { it / 4 } +
                                androidx.compose.animation.fadeIn(cdFadeSpec))
                                .togetherWith(
                                    androidx.compose.animation.slideOutVertically(
                                        cdOffsetSpec) { -it / 4 } +
                                        androidx.compose.animation.fadeOut(cdFadeSpec))
                        },
                        label = "countdown",
                    ) { key ->
                        Text(
                            key,
                            style = lineStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = if (key == "now")
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                            maxLines = 1,
                        )
                    }
                }
                // the turn after next — planning a launch window needs the
                // swing, not just the nearest extremum. Quiet line, same
                // truthful values the curve labels draw.
                if (!compact) TideMath.nextEvent(data.allEvents,
                        it.epochMillis)?.let { after ->
                    Text(
                        "then " + (if (after.type == TideType.HIGH) "High"
                            else "Low") + " " +
                            Format.heightWithUnit(after.heightMeters, units) +
                            " at " + Format.time(after.epochMillis, offset,
                                timeFormat).lowercase(java.util.Locale.US),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            // NOAA gauge reading — a measured level beside the prediction.
            // The residual is only shown when predictions are NOAA's too:
            // both are MLLW so obs-minus-pred is a real surge signal; other
            // sources use a different datum and a delta would be fictitious.
            if (!compact) data.observedLevelM?.let { obs ->
                val sameDatum = data.source.startsWith("NOAA")
                val pred = if (sameDatum)
                    TideMath.heightAt(data.allEvents, data.observedAt)
                else null
                val delta = pred?.let { obs - it }
                    ?.takeIf { kotlin.math.abs(it) <= 0.75 }
                Text(
                    buildString {
                        append("Measured ")
                        append(Format.heightWithUnit(obs, units))
                        // the gauge can be a different named station (nearest
                        // real-time sensor) — "at" marks it as attribution,
                        // not a second location
                        data.observedStation?.let { append(" at $it") }
                        delta?.let {
                            append(if (it >= 0) " · +" else " · ")
                            append(Format.heightWithUnit(it, units))
                            append(" vs predicted")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            // one honest line about what's changing — nothing when the
            // next 24 h is flat
            if (!compact) outlookLine?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                        .copy(alpha = 0.8f),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            // the water is an instrument — teach hold-to-scrub and tap-to-pin
            // once, then the line retires itself after the gesture is used
            if (!compact && !curveHintSeen) Text(
                "hold the water to read it · tap a dot to pin it",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        } else {
            // another day — the range is the headline number
            val lo = day?.events?.minOfOrNull { it.heightMeters }
            val hi = day?.events?.maxOfOrNull { it.heightMeters }
            val fs2 = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val heroSp2 = (104f / (1f + 0.55f * (fs2 - 1f).coerceAtLeast(0f)))
                .let { if (compact) minOf(it, paneH.value * 0.46f) else it }
                .coerceAtMost(paneW.value * 0.23f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (lo != null && hi != null)
                        Format.height(hi - lo, units) else "—",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = heroSp2.sp,
                        lineHeight = (heroSp2 + 2f).sp,
                        letterSpacing = (-2).sp,
                        fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (units == "ft") "ft" else "m",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = if (compact) 20.sp else 30.sp,
                        lineHeight = if (compact) 24.sp else 34.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    modifier = Modifier.padding(start = 2.dp,
                        top = if (compact) 10.dp else 34.dp),
                )
            }
            Text(
                "Tidal range" + (day?.events?.size?.let { "  ·  $it tides" } ?: ""),
                style = if (compact)
                    MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum")
                else MaterialTheme.typography.titleMedium.copy(
                    fontSize = 19.sp, lineHeight = 23.sp,
                    fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            val lunarLine = listOfNotNull(
                day?.moonAgeDays?.let {
                    com.nicetide.tides.data.MoonPhase.tideStage(it)
                        ?.let { s -> "$s tide" } },
                day?.moonPhase?.displayName,
            ).joinToString("  ·  ")
            if (lunarLine.isNotEmpty()) Text(
                lunarLine,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        // a wide short pane is an instrument panel, not a wall of gradient —
        // the day's remaining events stack under the headline so the split
        // layout earns its width
        if (compact) CompactDayEvents(day, now, isToday, offset, timeFormat, units)
    }

    // the water itself — fills whatever space the headline leaves
    val chart: @Composable (Modifier) -> Unit = { mod ->
        Box(mod) {
            // measure the toggle's real footprint — a hardcoded reserve both
            // overshoots the circle and can't know when a compressed chart
            // pushes labels under it
            var togglePx by remember {
                mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            val toggleReserve = with(LocalDensity.current) {
                if (onNightToggle == null || togglePx ==
                        androidx.compose.ui.unit.IntSize.Zero)
                    androidx.compose.ui.unit.DpSize.Zero
                else androidx.compose.ui.unit.DpSize(
                    // from-right reserve: circle + its end padding + margin
                    togglePx.width.toDp() + 16.dp,
                    // from-top reserve: circle + its top padding + margin
                    togglePx.height.toDp() + 10.dp)
            }
            MiniCurve(
                data, dayStart, dayEnd, offset, units, timeFormat,
                modifier = Modifier.fillMaxSize(),
                height = null,
                nowMillis = now.takeIf { isToday },
                interactive = true,
                animateEntry = true,
                showCreatures = true,
                fillScale = chartFill,
                labelDensity = chartLabels,
                showMarkers = chartMarkers,
                showNow = chartNowline,
                showNight = chartNight,
                rangeOverride = sharedRange,
                bottomReserve = bottomReserve,
                topEndReserve = toggleReserve,
                onInteract = markCurveHintSeen,
            )
            // night-band switch lives on the water it controls — a quiet
            // moon glyph, top-right, lit accent while shading is on
            if (onNightToggle != null) {
                Surface(
                    onClick = onNightToggle,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = glassColor(),
                    border = glassBorder(),
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 10.dp)
                        .onSizeChanged { togglePx = it }
                        .semantics {
                            role = androidx.compose.ui.semantics.Role.Switch
                            contentDescription =
                                "Night shading " + if (chartNight) "on" else "off"
                        },
                ) {
                    Icon(
                        Icons.Outlined.Bedtime,
                        contentDescription = null,
                        tint = if (chartNight) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.72f),
                        modifier = Modifier.padding(9.dp).size(18.dp),
                    )
                }
            }
        }
    }

    // no tide coverage here — the page becomes the day's sky instead of an
    // empty ocean: sun arc with rise/set times, moon times beside it, and
    // the weather outlook line. The day pager still sweeps the astro window.
    if (!data.hasTides) {
        Column(
            // scrollable — on short screens the sky card plus the explore
            // jump overflow a centered column and the overflow clips away
            Modifier.fillMaxSize()
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.Waves, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                "No tide coverage",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "weather · astronomy · forecasts still live for this place",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            if (isToday) outlookLine?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                )
            }
            Spacer(Modifier.height(18.dp))
            GlassCard {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    val sunAlt = remember(data.latitude, data.longitude) {
                        val la = data.latitude; val lo = data.longitude
                        if (la == null || lo == null) null
                        else { t: Long ->
                            com.nicetide.tides.data.SolarMath
                                .sunAltAz(t, la, lo).first }
                    }
                    ArcChart(day?.sunrise, day?.sunset,
                        if (isToday) now else -1L, offset,
                        color = TideTokens.SUN, belowTail = true,
                        altAt = sunAlt)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth()) {
                        CelestialCell("sunrise", day?.sunrise, offset,
                            timeFormat, Modifier.weight(1f))
                        CelestialCell("sunset", day?.sunset, offset,
                            timeFormat, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        CelestialCell("moonrise", day?.moonrise, offset,
                            timeFormat, Modifier.weight(1f))
                        CelestialCell("moonset", day?.moonset, offset,
                            timeFormat, Modifier.weight(1f))
                    }
                }
            }
            // the ocean is never far — offer the nearest covered station as
            // an explore jump so no-tide users still meet the tide engine
            val nearest by androidx.compose.runtime.produceState<
                com.nicetide.tides.data.TideLocation?>(
                null, data.latitude, data.longitude) {
                val la = data.latitude; val lo = data.longitude
                if (la != null && lo != null)
                    value = runCatching { loadNearestTide(la, lo) }.getOrNull()
            }
            val explore = onExploreTides
            nearest?.let { loc ->
                if (explore != null) {
                    Spacer(Modifier.height(12.dp))
                    GlassCard(
                        modifier = Modifier.clickable { explore(loc) }) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Waves, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Nearest tides: " + loc.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style
                                        .TextOverflow.Ellipsis,
                                )
                                Text(
                                    "tap to explore the tide engine",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = 0.6f),
                                )
                            }
                            Icon(
                                androidx.compose.material.icons.Icons.AutoMirrored
                                    .Outlined.KeyboardArrowRight,
                                contentDescription = "Explore tides at " + loc.name,
                                tint = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.5f),
                            )
                        }
                    }
                }
            }
            // clear the fixed overlay chrome — without this the column's tail
            // scrolls up only to hide behind the glance capsule and nav bar
            Spacer(Modifier.height(bottomReserve + 24.dp))
        }
        return
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // short + wide (landscape, split panes): headline beside the curve
        // instead of squeezing the chart into an unreadable band
        val paneH = maxHeight
        val paneW = maxWidth
        if (maxHeight < 470.dp && maxWidth > 560.dp) {
            Row(Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(0.44f).padding(bottom = bottomReserve),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    hero(true, (paneH - bottomReserve).coerceAtLeast(160.dp),
                        paneW * 0.44f)
                }
                chart(Modifier.weight(0.56f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                hero(false, paneH, paneW)
                chart(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

/** Day navigator — ‹ Today · Oct 14 ›. Chevron taps and a horizontal swipe
 *  anywhere on the strip both move through the forecast window. */
@Composable
private fun DayStrip(
    date: LocalDate,
    today: LocalDate,
    canPrev: Boolean,
    canNext: Boolean,
    dateFormat: String = "us",
    onDay: (Int) -> Unit,
    /** Tap the day label to jump straight back to today. */
    onToday: (() -> Unit)? = null,
) {
    val dim = MaterialTheme.colorScheme.onSurface
    var dragPx by remember { mutableFloatStateOf(0f) }
    val (prevSrc, prevScale) = rememberPressScale()
    val (nextSrc, nextScale) = rememberPressScale()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragEnd = {
                    when {
                        dragPx < -48.dp.toPx() -> onDay(1)
                        dragPx > 48.dp.toPx() -> onDay(-1)
                    }
                    dragPx = 0f
                },
                onDragCancel = { dragPx = 0f },
            ) { _, d -> dragPx += d }
        },
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
            contentDescription = "Previous day",
            tint = dim.copy(alpha = if (canPrev) 0.85f else 0.25f),
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer {
                    scaleX = prevScale.value; scaleY = prevScale.value }
                .clip(RoundedCornerShape(TideRadius.Pill))
                .let { if (canPrev) it.clickable(prevSrc,
                    androidx.compose.foundation.LocalIndication.current)
                        { onDay(-1) } else it }
                .padding(8.dp),
        )
        val daySlideSpec = motionSpec(
            androidx.compose.animation.core.tween<
                androidx.compose.ui.unit.IntOffset>(TideMotion.SETTLE,
                easing = TideMotion.EaseOut))
        val dayFadeSpec = motionSpec(
            androidx.compose.animation.core.tween<Float>(TideMotion.SNAPPY))
        androidx.compose.animation.AnimatedContent(
            targetState = date,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (androidx.compose.animation.slideInHorizontally(
                    daySlideSpec) { dir * it / 3 } +
                    androidx.compose.animation.fadeIn(dayFadeSpec))
                    .togetherWith(
                        androidx.compose.animation.slideOutHorizontally(
                            daySlideSpec) { -dir * it / 3 } +
                        androidx.compose.animation.fadeOut(dayFadeSpec))
            },
            label = "dayLabel",
        ) { d ->
            Text(
                when (d) {
                    today -> "Today  ·  " + Format.dayDate(d, dateFormat)
                    today.plusDays(1) -> "Tomorrow  ·  " + Format.dayDate(d, dateFormat)
                    else -> Format.dayDate(d, dateFormat)
                },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp, lineHeight = 26.sp,
                    fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = dim.copy(alpha = 0.9f),
                modifier = if (onToday != null && d != today)
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClick = onToday)
                        .semantics {
                            contentDescription = "Return to today" }
                else Modifier,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = "Next day",
            tint = dim.copy(alpha = if (canNext) 0.85f else 0.25f),
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer {
                    scaleX = nextScale.value; scaleY = nextScale.value }
                .clip(RoundedCornerShape(TideRadius.Pill))
                .let { if (canNext) it.clickable(nextSrc,
                    androidx.compose.foundation.LocalIndication.current)
                        { onDay(1) } else it }
                .padding(8.dp),
        )
    }
}

/** At-a-glance celestial strip — sunrise/sunset/moon/range as centered
 *  cells (glyph over value over label), the Details chevron at the
 *  trailing edge. Uses the full strip width instead of squeezing the
 *  facts onto one scrolling line. */
@Composable
private fun GlanceRow(
    day: com.nicetide.tides.data.DayTides?,
    range: Double?,
    offset: ZoneId,
    timeFormat: String,
    units: String,
    open: Boolean,
    onToggle: () -> Unit,
    /** celestial cells → Solunar tab. */
    onSolunar: (() -> Unit)? = null,
    /** range cell → Tables tab. */
    onTables: (() -> Unit)? = null,
) {
    val chevronAngle by androidx.compose.animation.core.animateFloatAsState(
        if (open) 180f else 0f,
        motionSpec(androidx.compose.animation.core.tween(TideMotion.SETTLE)),
        label = "detailsChevron")
    // one frosted capsule groups the glance facts — hairline dividers
    // between cells, the details chevron riding inside the same pill
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
        shape = RoundedCornerShape(TideRadius.Pill),
        color = glassColor(),
        border = glassBorder(),
    ) {
    Row(
        Modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (day != null) {
                val divider = @Composable {
                    androidx.compose.material3.VerticalDivider(
                        Modifier.height(30.dp),
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.14f))
                }
                GlanceCell(
                    glyph = { CelestialGlyph("sunrise", null, null, size = 28.dp) },
                    value = day.sunrise?.let {
                        Format.time(it, offset, timeFormat)
                            .lowercase(java.util.Locale.US) } ?: "—",
                    label = "Sunrise",
                    onClick = onSolunar, destLabel = "Solunar")
                divider()
                GlanceCell(
                    glyph = { CelestialGlyph("sunset", null, null, size = 28.dp) },
                    value = day.sunset?.let {
                        Format.time(it, offset, timeFormat)
                            .lowercase(java.util.Locale.US) } ?: "—",
                    label = "Sunset",
                    onClick = onSolunar, destLabel = "Solunar")
                divider()
                GlanceCell(
                    glyph = {
                        CelestialGlyph("moon", day.moonPhase,
                            day.moonIllumination, size = 28.dp) },
                    value = day.moonIllumination?.let {
                        "${(it * 100).roundToInt()}%" } ?: "—",
                    label = day.moonPhase?.shortName ?: "Moon",
                    onClick = onSolunar, destLabel = "Solunar")
                if (range != null) divider()
            }
            range?.let {
                GlanceCell(
                    glyph = {
                        Icon(Icons.Outlined.Waves, null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)) },
                    value = Format.heightWithUnit(it, units),
                    label = "Range",
                    onClick = onTables, destLabel = "Tables")
            }
        }
        val (detSrc, detScale) = rememberPressScale()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = detScale.value; scaleY = detScale.value }
                .clip(RoundedCornerShape(TideRadius.Pill))
                .clickable(detSrc,
                    androidx.compose.foundation.LocalIndication.current,
                    onClick = onToggle)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = if (open) "Hide details" else "Show details",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp).rotate(chevronAngle),
            )
        }
    }
    }
}

/** One centered instrument cell — glyph over value over a quiet label. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.GlanceCell(
    glyph: @Composable () -> Unit,
    value: String,
    label: String,
    /** when set the cell is a deep link — same affordance family as the
     *  conditions line's tap-to-Weather. */
    onClick: (() -> Unit)? = null,
    destLabel: String? = null,
) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val bright = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
    val (pressSrc, pressScale) = rememberPressScale()
    Column(
        Modifier.weight(1f)
            .graphicsLayer { scaleX = pressScale.value; scaleY = pressScale.value }
            .clip(RoundedCornerShape(10.dp))
            .let { m ->
                if (onClick != null) m.clickable(
                    pressSrc, androidx.compose.foundation.LocalIndication.current,
                    onClick = onClick)
                else m }
            .let { m ->
                if (onClick != null) m.semantics {
                    role = androidx.compose.ui.semantics.Role.Button
                    contentDescription = "$label $value" +
                        (destLabel?.let { " — opens $it" } ?: "")
                } else m }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        glyph()
        Spacer(Modifier.height(3.dp))
        Text(value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 19.sp, fontFeatureSettings = "tnum"),
            color = bright, maxLines = 1, fontWeight = FontWeight.SemiBold,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(label,
            style = MaterialTheme.typography.labelMedium,
            color = dim, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Compact-pane event stack — today's remaining tides (the next one already
 *  headlines the hero, so it drops out) or another day's full set. */
@Composable
private fun CompactDayEvents(
    day: com.nicetide.tides.data.DayTides?,
    now: Long,
    isToday: Boolean,
    offset: ZoneId,
    timeFormat: String,
    units: String,
) {
    val events = day?.events.orEmpty().let { evs ->
        if (isToday) evs.filter { it.epochMillis > now }.drop(1).take(3)
        else evs.take(4)
    }
    if (events.isEmpty()) return
    val dim = MaterialTheme.colorScheme.onSurface
    Spacer(Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (e in events) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (e.type == TideType.HIGH) Icons.Outlined.ArrowUpward
                    else Icons.Outlined.ArrowDownward,
                    contentDescription = if (e.type == TideType.HIGH)
                        "High" else "Low",
                    tint = if (e.type == TideType.HIGH)
                        MaterialTheme.colorScheme.primary
                    else dim.copy(alpha = 0.45f),
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    Format.time(e.epochMillis, offset, timeFormat)
                        .lowercase(java.util.Locale.US),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum"),
                    color = dim.copy(alpha = 0.8f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    Format.heightWithUnit(e.heightMeters, units),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum"),
                    color = dim.copy(alpha = 0.6f),
                )
            }
        }
    }
}

/** Expanded secondary data — frosted glass drawer with moonrise/moonset,
 *  lunar phase summary, and aligned tabular tide extrema rows. */
@Composable
private fun DayDetails(
    day: com.nicetide.tides.data.DayTides?,
    offset: ZoneId,
    timeFormat: String,
    units: String,
) {
    if (day == null) return
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, bottom = 8.dp),
        corner = 22.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CelestialCell("moonrise", day.moonrise, offset, timeFormat,
                    Modifier.weight(1f))
                CelestialCell("moonset", day.moonset, offset, timeFormat,
                    Modifier.weight(1f))
            }
            day.moonPhase?.let { phase ->
                Spacer(Modifier.height(6.dp))
                Text(
                    listOfNotNull(
                        phase.name.lowercase(java.util.Locale.US).split('_')
                            .joinToString(" ") { w ->
                                w.replaceFirstChar { it.titlecase(java.util.Locale.US) }
                            },
                        day.moonIllumination?.let {
                            "${(it * 100).roundToInt()}% illuminated" },
                        day.moonAgeDays?.let { "Day $it" },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (day.events.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (e in day.events) {
                        val isHigh = e.type == TideType.HIGH
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (isHigh) Icons.Outlined.ArrowUpward
                                else Icons.Outlined.ArrowDownward,
                                contentDescription = if (isHigh) "High" else "Low",
                                tint = if (isHigh)
                                    MaterialTheme.colorScheme.primary else dim,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isHigh) "High" else "Low",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isHigh)
                                    MaterialTheme.colorScheme.primary else dim,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(44.dp),
                            )
                            Text(
                                Format.time(e.epochMillis, offset, timeFormat)
                                    .lowercase(java.util.Locale.US),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                Format.heightWithUnit(e.heightMeters, units),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Icon + time pair used in the expanded celestial drawer. */
@Composable
private fun CelestialCell(
    kind: String,
    millis: Long?,
    offset: ZoneId,
    timeFormat: String,
    modifier: Modifier = Modifier,
) {
    val label = when (kind) {
        "sunrise" -> "Sunrise"
        "sunset" -> "Sunset"
        "moonrise" -> "Moonrise"
        "moonset" -> "Moonset"
        else -> ""
    }
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CelestialGlyph(
            kind,
            if (kind.startsWith("moon")) com.nicetide.tides.data.MoonPhase.WANING_CRESCENT else null,
            if (kind.startsWith("moon")) 0.4 else null,
            size = 28.dp,
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                millis?.let {
                    Format.time(it, offset, timeFormat).lowercase(java.util.Locale.US)
                } ?: "—",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
            )
            if (label.isNotEmpty()) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
        }
    }
}

/** Live conditions ribbon under the top header's LocationPill — shows
 *  current sky, wind, air/sea temperature, and swell, deep-linking to the
 *  Forecast tab on tap. */
@Composable
private fun OceanMasthead(
    placeName: String,
    data: TideData,
    stale: Boolean,
    offset: ZoneId,
    timeFormat: String,
    now: Long,
    units: String,
    windUnit: String,
    tempUnit: String,
    onOpenLocations: (() -> Unit)?,
    onWeather: (() -> Unit)?,
    compact: Boolean = false,
) {
    val dim = MaterialTheme.colorScheme.onSurface
    val haptics = LocalHapticFeedback.current
    val period = remember(data, now) {
        data.weather.firstOrNull {
            it.startMillis + it.durationSeconds * 1000 > now }
    }
    val line = conditionsLine(period, units, data.airTempC,
        data.waterTempC, windUnit, tempUnit)
    if (line.isEmpty()) return
    val (condSrc, condScale) = rememberPressScale()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            line,
            style = (if (compact) MaterialTheme.typography.labelLarge
                else MaterialTheme.typography.titleSmall).copy(
                fontFeatureSettings = "tnum"),
            color = dim.copy(alpha = 0.85f),
            maxLines = if (compact) 1 else 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .graphicsLayer {
                    scaleX = condScale.value; scaleY = condScale.value }
                .clip(RoundedCornerShape(8.dp))
                .let { m ->
                    if (onWeather != null)
                        m.clickable(condSrc,
                            androidx.compose.foundation.LocalIndication.current,
                            onClick = {
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.LongPress)
                                onWeather()
                            })
                            .semantics {
                                contentDescription = "Weather conditions —" +
                                    " opens the weather page" }
                    else m }
                .padding(horizontal = 10.dp, vertical = 2.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** One honest sentence about the air over the water — "Clear · 9 mph NNW ·
 *  Air 81° · Sea 82° · Swell 2 ft · 9 s". Every segment is real provider
 *  data; missing values simply drop out. */
@Composable
private fun conditionsLine(
    p: com.nicetide.tides.data.WeatherPeriod?,
    units: String,
    airTempC: Double?,
    waterTempC: Double?,
    windUnit: String,
    tempUnit: String,
): AnnotatedString {
    if (p == null) return AnnotatedString("")
    val hero = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
    val quiet = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val nbsp = ' '
    // NBSP inside each segment keeps "Swell 2 ft" (or the wind's speed +
    // compass pair) together when the line wraps under large font scales —
    // it grows a line instead of clipping a half-token at the edge
    return buildAnnotatedString {
        var first = true
        fun seg(text: String, emphasis: Boolean = false) {
            if (!first) append("  ·  ")
            first = false
            withStyle(SpanStyle(
                fontWeight = if (emphasis) FontWeight.SemiBold
                    else FontWeight.Normal,
                color = if (emphasis) hero else quiet)) { append(text) }
        }
        if (p.summary.isNotBlank())
            seg(weatherLabel(p.summary), emphasis = true)
        // wind reads "9 mph NNW" — letters name the from-direction,
        // matching the Forecast wind tile; a bare rotated arrow
        // was ambiguous (from? to? trend?)
        p.windSpeedKmh?.let { w ->
            seg(Format.windSpeed(w, units, windUnit) +
                (p.windAngleDeg?.let {
                    "$nbsp${Format.compass16(it)}" } ?: ""))
        }
        // NOAA observations — only present for US stations
        airTempC?.let { seg("Air$nbsp${Format.temp(it, units, tempUnit)}") }
        waterTempC?.let { seg("Sea$nbsp${Format.temp(it, units, tempUnit)}") }
        if ((p.swellHeightM ?: 0.0) > 0) {
            val h = if (units == "ft")
                "${((p.swellHeightM ?: 0.0) * 3.28084).roundToInt()}${nbsp}ft"
            else "%.1f${nbsp}m".format(p.swellHeightM ?: 0.0)
            val per = if (p.swellPeriodS > 0)
                "$nbsp·$nbsp${p.swellPeriodS.roundToInt()}$nbsp s" else ""
            seg("Swell$nbsp$h$per")
        }
    }
}
