package com.nicetide.tides.ui

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideSpace
import com.nicetide.tides.ui.theme.TideTokens
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * "Today" — the reference hero screen: conditions pill, giant height with
 * direction badge, countdown, a 2x2 celestial grid, compact extrema rows —
 * all floating on the gradient — then a full-bleed tide curve at the bottom.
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
    /** conditions pill → Weather tab. */
    onWeather: (() -> Unit)? = null,
    /** night-band toggle living on the hero curve. */
    onNightToggle: (() -> Unit)? = null,
    /** merged forecast for the outlook line (Open-Meteo chain). */
    loadWeather: suspend (Double, Double) -> com.nicetide.tides.data.WeatherReport? =
        { _, _ -> null },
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
        // conditions pill — first upcoming weather period
        val period = remember(data, now) {
            data.weather.firstOrNull { it.startMillis + it.durationSeconds * 1000 > now }
        }
        period?.let {
            ConditionsPill(it, units, data.airTempC, data.waterTempC,
                windUnit, tempUnit, onWeather)
        }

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
        androidx.compose.runtime.key(data.locationSlug) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { page ->
                DayPage(page, data, units, timeFormat, offset, now, today,
                    chartFill, chartLabels, chartMarkers, chartNowline,
                    chartNight, onNightToggle,
                    outlookLine = report?.let { r ->
                        com.nicetide.tides.data.Insights.outlook(
                            r, now, offset, timeFormat, units, windUnit) })
            }
        }

        // ---- glance line: sun + moon + range at a glance, Details expands ----
        GlanceRow(day, dayRange, offset, timeFormat, units, detailsOpen,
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
    outlookLine: String? = null,
) {
    val day = data.days.getOrNull(page)
    val date = day?.let { LocalDate.parse(it.date) } ?: today
    val dayStart = date.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
    val dayEnd = dayStart + 24 * 3600_000L
    val isToday = date == today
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the hero still grows under text scaling, but at a damped
                // rate — a 2x fontScale won't push "12.34 ft" off the screen,
                // and narrow panes shrink it so the badge stays on-screen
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
                Spacer(Modifier.width(12.dp))
                // tonal, not solid — the direction reads without a heavy
                // filled square competing with the hero number
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    border = glassBorder(),
                ) {
                    Icon(
                        if (rising) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                        contentDescription = if (rising) "Tide is rising"
                            else "Tide is falling",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(7.dp).size(22.dp),
                    )
                }
            }
            if (!compact) Text(
                if (rising) "Rising Tide" else "Falling Tide",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 34.sp, lineHeight = 38.sp),
                fontWeight = FontWeight.SemiBold,
            )
            next?.let {
                Text(
                    "${if (it.type == TideType.HIGH) "High" else "Low"} in " +
                        TideMath.formatCountdown(TideMath.countdownTo(it, now))
                            .replace("h ", " hr, ").replace("m", " min") +
                        "  ·  " + Format.heightWithUnit(it.heightMeters, units),
                    style = if (compact)
                        MaterialTheme.typography.titleSmall.copy(
                            fontFeatureSettings = "tnum")
                    else MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp, lineHeight = 26.sp,
                        fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                )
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
                )
            }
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
            if (!compact) Text(
                "Tidal range",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 34.sp, lineHeight = 38.sp),
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                listOfNotNull(
                    day?.events?.size?.let { "$it tides" },
                    day?.moonAgeDays?.let {
                        com.nicetide.tides.data.MoonPhase.tideStage(it)
                    },
                ).joinToString("  ·  "),
                style = if (compact)
                    MaterialTheme.typography.titleSmall
                else MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp, lineHeight = 26.sp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
            )
        }
    }

    // the water itself — fills whatever space the headline leaves
    val chart: @Composable (Modifier) -> Unit = { mod ->
        Box(mod) {
            MiniCurve(
                data, dayStart, dayEnd, offset, units, timeFormat,
                modifier = Modifier.fillMaxSize(),
                height = null,
                nowMillis = now.takeIf { isToday },
                interactive = true,
                animateEntry = true,
                fillScale = chartFill,
                labelDensity = chartLabels,
                showMarkers = chartMarkers,
                showNow = chartNowline,
                showNight = chartNight,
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
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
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
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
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
                    ArcChart(day?.sunrise, day?.sunset,
                        if (isToday) now else -1L, offset,
                        color = TideTokens.SUN, belowTail = true)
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
                Column(Modifier.weight(0.44f),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    hero(true, paneH, paneW * 0.44f)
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
) {
    val chevronAngle by androidx.compose.animation.core.animateFloatAsState(
        if (open) 180f else 0f,
        motionSpec(androidx.compose.animation.core.tween(TideMotion.SETTLE)),
        label = "detailsChevron")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f)) {
            if (day != null) {
                GlanceCell(
                    glyph = { CelestialGlyph("sunrise", null, null, size = 28.dp) },
                    value = day.sunrise?.let {
                        Format.time(it, offset, timeFormat)
                            .lowercase(java.util.Locale.US) } ?: "—",
                    label = "Sunrise")
                GlanceCell(
                    glyph = { CelestialGlyph("sunset", null, null, size = 28.dp) },
                    value = day.sunset?.let {
                        Format.time(it, offset, timeFormat)
                            .lowercase(java.util.Locale.US) } ?: "—",
                    label = "Sunset")
                GlanceCell(
                    glyph = {
                        CelestialGlyph("moon", day.moonPhase,
                            day.moonIllumination, size = 28.dp) },
                    value = day.moonIllumination?.let {
                        "${(it * 100).roundToInt()}%" } ?: "—",
                    label = day.moonPhase?.displayName ?: "Moon")
            }
            range?.let {
                GlanceCell(
                    glyph = {
                        Icon(Icons.Outlined.Waves, null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)) },
                    value = Format.heightWithUnit(it, units),
                    label = "Range")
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

/** One centered glance cell — glyph, value, small-caps label stacked. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.GlanceCell(
    glyph: @Composable () -> Unit,
    value: String,
    label: String,
) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val bright = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f)
    Column(
        Modifier.weight(1f).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        glyph()
        Text(value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 19.sp, fontFeatureSettings = "tnum"),
            color = bright, maxLines = 1, fontWeight = FontWeight.SemiBold)
        Text(label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = dim, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Expanded secondary data — celestial grid, moon line, extrema rows,
 *  and the day's weather summary when the source carried one. */
@Composable
private fun DayDetails(
    day: com.nicetide.tides.data.DayTides?,
    offset: ZoneId,
    timeFormat: String,
    units: String,
) {
    Column(Modifier.fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        if (day != null) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                CelestialCell("sunrise", day.sunrise, offset, timeFormat,
                    Modifier.weight(1f))
                CelestialCell("sunset", day.sunset, offset, timeFormat,
                    Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                CelestialCell("moonrise", day.moonrise, offset, timeFormat,
                    Modifier.weight(1f))
                CelestialCell("moonset", day.moonset, offset, timeFormat,
                    Modifier.weight(1f))
            }
            day.moonPhase?.let { phase ->
                Spacer(Modifier.height(10.dp))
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
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }
            Spacer(Modifier.height(12.dp))
            val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (e in day.events) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (e.type == TideType.HIGH) Icons.Outlined.ArrowUpward
                            else Icons.Outlined.ArrowDownward,
                            contentDescription = if (e.type == TideType.HIGH) "High" else "Low",
                            tint = if (e.type == TideType.HIGH)
                                MaterialTheme.colorScheme.primary else dim,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            Format.time(e.epochMillis, offset, timeFormat)
                                .lowercase(java.util.Locale.US),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 22.sp, lineHeight = 26.sp,
                                fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(110.dp),
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            Format.heightWithUnit(e.heightMeters, units),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 22.sp, lineHeight = 26.sp,
                                fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }
}

/** Icon + time pair used in the celestial grid. */
@Composable
private fun CelestialCell(
    kind: String,
    millis: Long?,
    offset: ZoneId,
    timeFormat: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // fixed crescent for rise/set cells — the real phase glyph vanishes
        // at low illumination, which is most of a crescent moon
        CelestialGlyph(
            kind,
            if (kind.startsWith("moon")) com.nicetide.tides.data.MoonPhase.WANING_CRESCENT else null,
            if (kind.startsWith("moon")) 0.4 else null,
            size = 36.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            millis?.let {
                Format.time(it, offset, timeFormat).lowercase(java.util.Locale.US)
            } ?: "—",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 30.sp, lineHeight = 34.sp),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
        )
    }
}

/** Compact glass capsule showing the current weather period — tapping it
 *  deep-links to the Weather tab. */
@Composable
private fun ConditionsPill(
    p: com.nicetide.tides.data.WeatherPeriod, units: String,
    airTempC: Double?, waterTempC: Double?,
    windUnit: String = "auto", tempUnit: String = "auto",
    onClick: (() -> Unit)? = null,
) {
    GlassCard(corner = TideRadius.Pill) {
        Row(
            Modifier
                .let { m ->
                    if (onClick != null) m.clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClick = onClick) else m
                }
                .semantics {
                    if (onClick != null)
                        contentDescription = "Weather conditions — opens the weather page"
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            // NBSP inside each segment keeps "Swell 2 ft" (or the wind's
            // speed + compass pair) together when the pill wraps under
            // large font scales — the pill grows a line instead of
            // clipping a half-token at the edge
            val nbsp = ' '
            val segments = buildList {
                if (p.summary.isNotBlank()) add(weatherLabel(p.summary))
                // wind reads "9 mph NNW" — letters name the from-direction,
                // matching the Forecast wind tile; a bare rotated arrow
                // was ambiguous (from? to? trend?)
                p.windSpeedKmh?.let { w ->
                    add(Format.windSpeed(w, units, windUnit) +
                        (p.windAngleDeg?.let {
                            "$nbsp${Format.compass16(it)}" } ?: ""))
                }
                // NOAA observations — only present for US stations
                airTempC?.let {
                    add("Air$nbsp${Format.temp(it, units, tempUnit)}") }
                waterTempC?.let {
                    add("Sea$nbsp${Format.temp(it, units, tempUnit)}") }
                if ((p.swellHeightM ?: 0.0) > 0) {
                    val h = if (units == "ft")
                        "${((p.swellHeightM ?: 0.0) * 3.28084).roundToInt()} ft"
                    else "%.1f m".format(p.swellHeightM ?: 0.0)
                    val per = if (p.swellPeriodS > 0)
                        "$nbsp·$nbsp${p.swellPeriodS.roundToInt()}$nbsp s" else ""
                    add("Swell$nbsp$h$per")
                }
            }
            Text(
                segments.joinToString("  ·  "),
                style = MaterialTheme.typography.labelLarge, color = dim,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
