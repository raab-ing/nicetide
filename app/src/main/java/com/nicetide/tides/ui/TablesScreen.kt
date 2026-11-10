package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import com.nicetide.tides.data.DayTides
import com.nicetide.tides.ui.theme.LocalTidePalette
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.data.WeatherPeriod
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * "Tables" — one glass card per day: date + moon phase, a mini tide curve,
 * the day's extrema, celestial times, and any weather that overlaps the day.
 * Mirrors the reference app's Tables view.
 */
@Composable
fun TablesScreen(
    data: TideData,
    units: String,
    timeFormat: String,
    offset: ZoneId,
    now: Long,
    windUnit: String = "auto",
    dateFormat: String = "us",
    chartFill: Float = 1f,
    chartLabels: String = "full",
    chartMarkers: Boolean = true,
    chartNowline: Boolean = true,
    modifier: Modifier = Modifier,
    /** 365-day envelope loader — feeds the "1 Year" month strip. */
    loadYear: (suspend (TideData) -> com.nicetide.tides.data.YearSeries?)? = null,
    /** back-fill loader for the "Past" tag — the days before the table's
     *  first day, as a full TideData (same DayCard path, real provenance). */
    loadPast: (suspend (TideData) -> TideData?)? = null,
    /** (ruleType, thresholdM) — the finder card's one-tap alert links. */
    onAddAlertRule: ((String, Double) -> Unit)? = null,
    /** slack/flood/ebb events from the nearest CO-OPS current station —
     *  (provenance label, events); null when no station is in range. */
    loadCurrents: (suspend (TideData) -> Pair<String, List<com.nicetide.tides.data.CurrentEvent>>?)? = null,
) {
    val today = LocalDate.now(offset)
    val listState = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // "week" | "all" | "past" | "year" — period pills are a proper
    // segmented control: every tag stays visible in every mode, and the
    // month-shortcut pills only make sense while the day list is showing
    var rangeMode by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf("all") }
    val yearMode = rangeMode == "year"
    val weekMode = rangeMode == "week"
    val pastMode = rangeMode == "past"
    val yearSeries by androidx.compose.runtime.produceState<com.nicetide.tides.data.YearSeries?>(
        null, yearMode, data.locationSlug, data.fetchedAt) {
        if (yearMode && loadYear != null) value = loadYear(data)
    }
    val pastData by androidx.compose.runtime.produceState<TideData?>(
        null, pastMode, data.locationSlug, data.fetchedAt) {
        if (pastMode && loadPast != null) value = loadPast(data)
    }
    // extreme-tide finder — deciles over the loaded window (~two
    // spring-neap cycles), honest "of the next N days" percentiles
    val extremes = androidx.compose.runtime.remember(
        data.days, data.locationSlug) {
        TideMath.extremeTides(data.days, now)
    }
    // the finder + flow cards lead the LazyColumn so the whole page
    // scrolls — only the period pills stay pinned. Every day-card index
    // into the list is shifted by however many headers precede it.
    val finderShown = extremes != null && !yearMode && !pastMode &&
        (extremes!!.minus.isNotEmpty() || extremes!!.kings.isNotEmpty())
    val flowShown = !yearMode && !pastMode && data.hasTides &&
        TideMath.flowAt(data.allEvents, now) != null
    val currents by androidx.compose.runtime.produceState<
        Pair<String, List<com.nicetide.tides.data.CurrentEvent>>?>(
        null, data.locationSlug, data.fetchedAt) {
        if (loadCurrents != null && data.hasTides &&
            data.latitude != null) value = loadCurrents(data)
    }
    val currentsShown = currents != null && !yearMode && !pastMode
    val headerCount = (if (finderShown) 1 else 0) + (if (flowShown) 1 else 0) +
        (if (currentsShown) 1 else 0)
    val ambient = motionEnabled()

    // open (and return to "all") with today at the top — earlier days stay
    // reachable by scrolling up, but the table should start at the day you
    // asked about. Other modes snap back to their own first item.
    androidx.compose.runtime.LaunchedEffect(
        data.locationSlug, data.fetchedAt, rangeMode, headerCount) {
        if (rangeMode == "all") {
            val idx = data.days.indexOfFirst {
                runCatching { LocalDate.parse(it.date) }
                    .getOrNull()?.let { !it.isBefore(today) } == true
            }
            if (idx > 0) listState.scrollToItem(idx + headerCount)
        } else {
            listState.scrollToItem(0)
        }
    }
    // month pills scroll to that month's first day — the reference's
    // "10 Days | Jul Aug Sep…" strip, but functional
    val months = data.days.map { LocalDate.parse(it.date) }
        .map { it.monthValue to it.format(DateTimeFormatter.ofPattern("MMM", Locale.US)) }
        .distinct()
    val monthGroups = yearSeries?.days
        ?.groupBy { LocalDate.parse(it.date).monthValue }?.toSortedMap()
    Column(modifier.fillMaxSize()) {
        // period pill row — pinned above the list so the range switcher is
        // always reachable (the day list opens scrolled to today, which
        // would push these off-screen if they were a list item). Month
        // pills appear only in the full list, scrolling to a month's first
        // day.
        Row(
            Modifier.align(Alignment.CenterHorizontally)
                .widthIn(max = CONTENT_MAX_W).fillMaxWidth()
                // month pills must never be squeezed into wrapping —
                // they scroll past the period pills instead
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val periodPills = buildList {
                add("week" to "1 Week")
                add("all" to "${data.days.size} Days")
                if (loadPast != null) add("past" to "Past Days")
                if (loadYear != null) add("year" to "1 Year")
            }
            for ((mode, label) in periodPills) {
                val on = rangeMode == mode
                val pillColor by androidx.compose.animation.animateColorAsState(
                    if (on) MaterialTheme.colorScheme.primary
                        .copy(alpha = 0.28f) else glassColor(),
                    motionSpec(androidx.compose.animation.core.tween(
                        TideMotion.SNAPPY)), label = "pillBg")
                val pillLabel by androidx.compose.animation.animateColorAsState(
                    if (on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.8f),
                    motionSpec(androidx.compose.animation.core.tween(
                        TideMotion.SNAPPY)), label = "pillLabel")
                Surface(
                    shape = androidx.compose.foundation.shape
                        .RoundedCornerShape(TideRadius.Pill),
                    color = pillColor,
                    border = glassBorder(),
                    onClick = { rangeMode = mode },
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = pillLabel,
                        fontWeight = if (on) FontWeight.SemiBold
                            else FontWeight.Normal,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.padding(
                            horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            // hairline separates range filters from month jump pills —
            // identical pill styling made "Nov" read as a range option
            if (rangeMode == "all" && months.size > 1) {
                Box(
                    Modifier.padding(horizontal = 2.dp)
                        .width(1.dp).height(22.dp)
                        .background(MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.32f)))
            }
            if (rangeMode == "all") months.drop(1).forEach { (monthValue, name) ->
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(TideRadius.Pill),
                    color = glassColor(),
                    border = glassBorder(),
                    onClick = {
                        val idx = data.days.indexOfFirst {
                            LocalDate.parse(it.date).monthValue == monthValue
                        }
                        if (idx > 0) scope.launch {
                            if (ambient) listState.animateScrollToItem(idx + headerCount)
                            else listState.scrollToItem(idx + headerCount)
                        }
                    },
                ) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f)
            .align(Alignment.CenterHorizontally)
            .widthIn(max = CONTENT_MAX_W).fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (finderShown) {
            item(key = "finder") {
                FinderCard(extremes!!, units, timeFormat, offset,
                    dateFormat, onAddAlertRule)
            }
        }
        if (flowShown) {
            item(key = "flow") {
                FlowCard(data, now, offset, timeFormat, units)
            }
        }
        if (currentsShown) {
            item(key = "currents") {
                CurrentsCard(currents!!.second, currents!!.first,
                    now, offset, timeFormat)
            }
        }
        if (yearMode) {
            // 12 month cards — the year envelope at a glance. This is the
            // same YearSeries the Charts Year tab draws; day cards for 365
            // days would be a wall of repetition, months aggregate it.
            val yd = yearSeries
            if (yd == null || monthGroups == null) {
                item(key = "yearLoading") {
                    Text("Loading the year…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.6f),
                        modifier = Modifier.padding(16.dp))
                }
            } else {
                item(key = "yearSrc") {
                    Text(
                        if (yd.estimated)
                            "Estimated — harmonic fit of the ${data.days.size}-day table"
                        else "via ${yd.source}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                monthGroups.forEach { (mValue, monthDays) ->
                    item(key = "month_$mValue") {
                        MonthCard(mValue, monthDays, units, offset,
                            modifier = Modifier.cascade("m$mValue", mValue))
                    }
                }
            }
        }
        if (pastMode) {
            // the days before the table — newest first so "yesterday" leads;
            // curves/labels reuse the same DayCard against the fetched data
            val pd = pastData
            if (pd == null) {
                item(key = "pastLoading") {
                    Text(
                        if (loadPast == null) "Past days aren't available here"
                            else "Loading past days…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.6f),
                        modifier = Modifier.padding(16.dp))
                }
            } else {
                item(key = "pastSrc") {
                    Text(
                        (if (pd.estimated) "Estimated — harmonic fit"
                            else "via ${pd.source}") +
                            " · predictions, not observed history",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                val pLo = pd.days.mapNotNull {
                    it.events.minOfOrNull(TideEvent::heightMeters) }.minOrNull()
                val pHi = pd.days.mapNotNull {
                    it.events.maxOfOrNull(TideEvent::heightMeters) }.maxOrNull()
                for ((i, day) in pd.days.asReversed().withIndex()) {
                    val date = LocalDate.parse(day.date)
                    item(key = "past_${day.date}") {
                        DayCard(day, date, today, pd, units, timeFormat, offset, now,
                            windUnit = windUnit, dateFormat = dateFormat,
                            chartFill = chartFill, chartLabels = chartLabels,
                            chartMarkers = chartMarkers, chartNowline = chartNowline,
                            periodLo = pLo, periodHi = pHi,
                            modifier = Modifier.cascade(day.date, i + 1))
                    }
                }
            }
        }
        // period-wide tide range — each day's bar positions itself inside this
        val periodLo = data.days.mapNotNull {
            it.events.minOfOrNull(TideEvent::heightMeters) }.minOrNull()
        val periodHi = data.days.mapNotNull {
            it.events.maxOfOrNull(TideEvent::heightMeters) }.maxOrNull()
        // week mode keeps the same DayCard treatment — the 7 days from
        // today (the table can lead with back days; a week-old stale table
        // falls back to its first 7 so the mode never renders empty)
        val shownDays = if (!weekMode) data.days else {
            val upcoming = data.days.filter {
                runCatching { LocalDate.parse(it.date) }
                    .getOrNull()?.let { !it.isBefore(today) } == true
            }
            (if (upcoming.isNotEmpty()) upcoming else data.days).take(7)
        }
        if (!yearMode && !pastMode) for ((i, day) in shownDays.withIndex()) {
            val date = LocalDate.parse(day.date)
            item(key = day.date) {
                DayCard(day, date, today, data, units, timeFormat, offset, now,
                    windUnit = windUnit, dateFormat = dateFormat,
                    chartFill = chartFill, chartLabels = chartLabels,
                    chartMarkers = chartMarkers, chartNowline = chartNowline,
                    periodLo = periodLo, periodHi = periodHi,
                    modifier = Modifier.cascade(day.date, i + 1))
            }
        }
    }
    }
}

@Composable
private fun DayCard(
    day: DayTides,
    date: LocalDate,
    today: LocalDate,
    data: TideData,
    units: String,
    timeFormat: String,
    offset: ZoneId,
    now: Long,
    windUnit: String = "auto",
    dateFormat: String = "us",
    chartFill: Float = 1f,
    chartLabels: String = "full",
    chartMarkers: Boolean = true,
    chartNowline: Boolean = true,
    periodLo: Double? = null,
    periodHi: Double? = null,
    modifier: Modifier = Modifier,
) {
    val dayStart = date.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
    val dayEnd = dayStart + 24 * 3600_000L
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)

    GlassCard(modifier.fillMaxWidth(), corner = TideRadius.L) {
        Column(Modifier.padding(14.dp)) {
            // header — "Today · Jul 31" + moon glyph
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when (date) {
                            today -> "Today"
                            today.plusDays(1) -> "Tomorrow"
                            else -> date.format(DateTimeFormatter.ofPattern("EEEE", Locale.US))
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = dim,
                    )
                    Text(
                        date.format(DateTimeFormatter.ofPattern(
                            if (dateFormat == "intl") "d MMM" else "MMM d",
                            Locale.US)),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (day.moonPhase != null) {
                        CelestialGlyph("moon", day.moonPhase, day.moonIllumination, size = 30.dp)
                    }
                    val range = day.events
                        .let { ev -> (ev.maxOfOrNull { it.heightMeters }
                            ?.minus(ev.minOfOrNull { it.heightMeters } ?: 0.0)) }
                    // a one-event day spans ~0 — "Range 0.00" is noise, not data
                    if (range != null && range >= 0.01) {
                        Text(
                            "Range ${Format.heightWithUnit(range, units)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = dim,
                        )
                        // Apple-10-day pattern: where this day's min→max sits
                        // inside the whole period — spring days show a wide
                        // bar, neap days a narrow one
                        val dayLo = day.events.minOfOrNull { it.heightMeters }
                        val dayHi = day.events.maxOfOrNull { it.heightMeters }
                        if (dayLo != null && dayHi != null &&
                            periodLo != null && periodHi != null &&
                            periodHi - periodLo > 0.01) {
                            val span = (periodHi - periodLo).toFloat()
                            val f0 = ((dayLo - periodLo) / span).toFloat()
                                .coerceIn(0f, 1f)
                            val f1 = ((dayHi - periodLo) / span).toFloat()
                                .coerceIn(0f, 1f)
                            val track = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.18f)
                            val bar = MaterialTheme.colorScheme.primary
                            Canvas(Modifier.padding(top = 3.dp).width(68.dp).height(5.dp)) {
                                drawRoundRect(
                                    track,
                                    cornerRadius = androidx.compose.ui.geometry
                                        .CornerRadius(size.height / 2, size.height / 2))
                                drawRoundRect(
                                    bar,
                                    topLeft = Offset(f0 * size.width, 0f),
                                    size = androidx.compose.ui.geometry.Size(
                                        ((f1 - f0) * size.width).coerceAtLeast(4f),
                                        size.height),
                                    cornerRadius = androidx.compose.ui.geometry
                                        .CornerRadius(size.height / 2, size.height / 2))
                            }
                        }
                    }
                    // Spring/Neap stage + range index — this day's range as
                    // a % of the window's biggest day (the tidal-coefficient
                    // idea, computed honestly from our own window)
                    val stage = com.nicetide.tides.data.MoonPhase
                        .tideStage(day.moonAgeDays)
                    val idx = TideMath.rangeIndex(day, data.days)
                    if (stage != null || idx != null) {
                        Text(
                            listOfNotNull(stage,
                                idx?.let { "$it%" }).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            MiniCurve(
                data, dayStart, dayEnd, offset, units, timeFormat,
                modifier = Modifier.padding(vertical = 2.dp),
                height = 118.dp,
                nowMillis = now.takeIf { it in dayStart..dayEnd },
                interactive = true,
                tapCrosshair = true,
                timeAxis = true,
                // the living-water entry + shimmer belongs to the one card
                // whose window holds right now — the rest stay static
                animateEntry = now in dayStart..dayEnd,
                fillScale = chartFill,
                labelDensity = chartLabels,
                showMarkers = chartMarkers,
                showNow = chartNowline,
            )

            // weather for this day, if the source carried any
            val wx = data.weather.firstOrNull {
                it.startMillis in dayStart..dayEnd && it.summary.isNotBlank()
            }
            if (wx != null) WeatherRow(wx, units, windUnit, dim)

            // celestial row — rise/set for sun and moon
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                CelestialTime("sunrise", day.sunrise, offset, timeFormat)
                CelestialTime("sunset", day.sunset, offset, timeFormat)
                CelestialTime("moonrise", day.moonrise, offset, timeFormat)
                CelestialTime("moonset", day.moonset, offset, timeFormat)
            }

            if (day.events.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider(
                    Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f),
                )
            }

            // extrema chips
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (e in day.events) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (e.type == TideType.HIGH) Icons.Outlined.ArrowUpward
                            else Icons.Outlined.ArrowDownward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Column {
                            Text(
                                Instant.ofEpochMilli(e.epochMillis).atZone(offset)
                                    .format(DateTimeFormatter.ofPattern(
                                        if (timeFormat == "24") "HH:mm" else "h:mma", Locale.US))
                                    .lowercase(Locale.US),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                Format.heightWithUnit(e.heightMeters, units),
                                style = MaterialTheme.typography.labelMedium,
                                color = dim,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherRow(p: WeatherPeriod, units: String, windUnit: String,
    dim: androidx.compose.ui.graphics.Color) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(weatherLabel(p.summary), style = MaterialTheme.typography.labelMedium, color = dim)
        Spacer(Modifier.weight(1f))
        p.windSpeedKmh?.let {
            Text(
                "Wind ${Format.windSpeed(it, units, windUnit)}",
                style = MaterialTheme.typography.labelSmall, color = dim,
            )
        }
        if ((p.swellHeightM ?: 0.0) > 0) {
            Text(
                if (units == "ft")
                    "Swell ${((p.swellHeightM ?: 0.0) * 3.28084).roundToInt()} ft"
                else "Swell %.1f m".format(p.swellHeightM ?: 0.0),
                style = MaterialTheme.typography.labelSmall, color = dim,
            )
        }
    }
}

@Composable
private fun CelestialTime(kind: String, millis: Long?, offset: ZoneId, timeFormat: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // fixed crescent for moonrise/moonset — the day's true phase glyph
        // is nearly invisible at low illumination
        CelestialGlyph(
            kind,
            if (kind.startsWith("moon"))
                com.nicetide.tides.data.MoonPhase.WANING_CRESCENT else null,
            if (kind.startsWith("moon")) 0.4 else null,
            size = 16.dp,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            millis?.let {
                Instant.ofEpochMilli(it).atZone(offset)
                    .format(DateTimeFormatter.ofPattern(
                        if (timeFormat == "24") "HH:mm" else "h:mma", Locale.US))
                    .lowercase(Locale.US)
            } ?: "—",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )
    }
}


/**
 * One month of the year envelope — name, a mini range strip, and the
 * month's peak range. Tides bigger/smaller than the month's own spread
 * tint brighter/dimmer so spring weeks read at a glance.
 */
@Composable
private fun MonthCard(
    monthValue: Int,
    days: List<com.nicetide.tides.data.YearDay>,
    units: String,
    offset: ZoneId,
    modifier: Modifier = Modifier,
) {
    val month = java.time.Month.of(monthValue)
    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePalette.current
    val barColor = palette.curve ?: cs.primary
    val dim = cs.onSurface.copy(alpha = 0.65f)
    val lo = days.minOf { it.minM }
    val hi = days.maxOf { it.maxM }
    val span = (hi - lo).coerceAtLeast(0.01)
    val peak = days.maxByOrNull { it.maxM - it.minM }
    val peakDate = peak?.let { LocalDate.parse(it.date) }

    GlassCard(modifier.fillMaxWidth(), corner = TideRadius.L) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(month.name.lowercase(Locale.US)
                        .replaceFirstChar { it.titlecase(Locale.US) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                    peakDate?.let {
                        Text("biggest tide ${it.format(
                            DateTimeFormatter.ofPattern("MMM d", Locale.US))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = dim)
                    }
                }
                Text("Range ${Format.height(hi - lo, units)}",
                    style = MaterialTheme.typography.labelSmall, color = dim)
            }
            // mini range strip with a left water-level axis — hi/mid/lo in
            // the display unit, with faint gridlines so bar heights read as
            // feet (or meters) rather than bare bars
            val axisW = 34.dp
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(
                    Modifier.width(axisW).height(52.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    for (v in listOf(hi, lo + span / 2, lo)) {
                        Text(Format.heightWithUnit(v, units),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            color = dim, maxLines = 1,
                            softWrap = false)
                    }
                }
                val gridColor = dim.copy(alpha = 0.18f)
                Canvas(Modifier.weight(1f).height(52.dp)) {
                    val w = size.width; val h = size.height
                    val dayW = w / days.size
                    val barW = (dayW * 0.66f).coerceAtLeast(1.5f)
                    fun y(v: Double) = ((hi - v) / span * h).toFloat()
                    for (f in listOf(0f, 0.5f, 1f)) {
                        val gy = f * h
                        drawLine(gridColor, Offset(0f, gy),
                            Offset(w, gy), strokeWidth = 1f)
                    }
                    days.forEachIndexed { i, d ->
                        if (d.maxM - d.minM < 0.001) return@forEachIndexed
                        drawRoundRect(
                            color = barColor.copy(
                                alpha = if (d.real) 0.85f else 0.3f),
                            topLeft = Offset(i * dayW + (dayW - barW) / 2f,
                                y(d.maxM)),
                            size = androidx.compose.ui.geometry.Size(
                                barW, (y(d.minM) - y(d.maxM)).coerceAtLeast(2f)),
                            cornerRadius = androidx.compose.ui.geometry
                                .CornerRadius(barW / 2f, barW / 2f))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "low ${Format.heightWithUnit(lo, units)} – " +
                        "high ${Format.heightWithUnit(hi, units)}",
                    style = MaterialTheme.typography.labelSmall, color = dim)
                val est = days.count { !it.real }
                if (est > 0) Text("$est est.",
                    style = MaterialTheme.typography.labelSmall,
                    color = dim.copy(alpha = 0.5f))
            }
        }
    }
}

/** Minus-tide / king-tide finder — decile extremes over the loaded window
 *  with one-tap alert-rule links. Pinned under the period pills. */
@Composable
private fun FinderCard(
    ex: TideMath.Extremes,
    units: String,
    timeFormat: String,
    offset: ZoneId,
    dateFormat: String,
    onAddAlertRule: ((String, Double) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var alertSet by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<String?>(null) }
    GlassCard(
        modifier.fillMaxWidth(),
        corner = TideRadius.L) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("EXTREME TIDES",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 6.dp))
            if (ex.minus.isNotEmpty()) {
                FinderRows("Minus tides", ex.minus.take(3),
                    units, timeFormat, offset, dateFormat)
            }
            if (ex.kings.isNotEmpty()) {
                FinderRows("King tides", ex.kings.take(3),
                    units, timeFormat, offset, dateFormat)
            }
            if (onAddAlertRule != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (ex.minus.isNotEmpty() && alertSet != "low") {
                        TextButton(onClick = {
                            onAddAlertRule("tide_below", ex.lowThresholdM)
                            alertSet = "low"
                        }) { Text("Alert on minus tides",
                            style = MaterialTheme.typography.labelMedium) }
                    }
                    if (ex.kings.isNotEmpty() && alertSet != "high") {
                        TextButton(onClick = {
                            onAddAlertRule("tide_above", ex.highThresholdM)
                            alertSet = "high"
                        }) { Text("Alert on king tides",
                            style = MaterialTheme.typography.labelMedium) }
                    }
                    if (alertSet != null) {
                        Text("Alert saved — manage in Settings → Alerts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.5f),
                            modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
        }
    }
}

@Composable
private fun FinderRows(
    label: String,
    rows: List<TideMath.Extreme>,
    units: String, timeFormat: String, offset: ZoneId, dateFormat: String,
) {
    Text(label, style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
    rows.forEach { e ->
        val d = runCatching { LocalDate.parse(e.date) }.getOrNull()
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (d != null) Format.dayDate(d, dateFormat) else e.date) +
                    " · " + Format.time(e.epochMillis, offset, timeFormat),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f))
            Text(Format.heightWithUnit(e.heightMeters, units),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * "Flow & slack" — how fast the water level is moving right now, the
 * countdown to the next slack water, and the six-hour breakdown of this
 * half-cycle (the rule-of-twelfths idea: slowest near the extrema, fastest
 * in the middle hours). This is *level* flow from the prediction curve —
 * not horizontal current speed — so the card says so.
 */
@Composable
private fun FlowCard(
    data: TideData, now: Long, offset: ZoneId,
    timeFormat: String, units: String,
    modifier: Modifier = Modifier,
) {
    val flow = TideMath.flowAt(data.allEvents, now) ?: return
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val faint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val accent = MaterialTheme.colorScheme.primary
    val slack = flow.fraction < 0.08
    GlassCard(modifier.fillMaxWidth(), corner = TideRadius.L) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Flow & slack",
                        style = MaterialTheme.typography.labelMedium,
                        color = dim)
                    Text(
                        if (slack) "Slack water"
                        else (if (flow.rising) "Rising" else "Falling") +
                            " · " + (flow.fraction * 100).roundToInt() +
                            "% of peak",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "slack " +
                            (if (flow.nextEvent.type == TideType.HIGH) "high"
                            else "low"),
                        style = MaterialTheme.typography.labelSmall,
                        color = dim)
                    Text(
                        Format.time(flow.nextEvent.epochMillis, offset,
                            timeFormat),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        "in " + TideMath.formatCountdown(
                            flow.nextEvent.epochMillis - now),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent)
                }
            }
            // Rule-of-twelfths strip — six bars sized by the share of the
            // half-range each hour actually moves (cosine model, close to
            // the classic 1/2/3/3/2/1 twelfths). The hour we're in is lit.
            val maxShare = flow.sixthShares.max().coerceAtLeast(0.001)
            Row(
                Modifier.fillMaxWidth().height(34.dp).padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                flow.sixthShares.forEachIndexed { i, share ->
                    Box(
                        Modifier.weight(1f)
                            .height((6 + 26 * (share / maxShare)).dp)
                            .background(
                                if (i == flow.activeSixth) accent
                                else accent.copy(alpha = 0.28f),
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(3.dp)))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                flow.sixthShares.forEachIndexed { i, share ->
                    Text(
                        "" + (share * 100).roundToInt() + "%",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = if (i == flow.activeSixth) accent else faint,
                        textAlign = androidx.compose.ui.text.style
                            .TextAlign.Center,
                        modifier = Modifier.weight(1f))
                }
            }
            Text(
                "Water-level change per hour of this half-cycle — " +
                    "slowest near slack, fastest mid-cycle. " +
                    "Not current speed.",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = faint,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** Predicted slack / max-flood / max-ebb from a nearby CO-OPS current
 *  station — real current speeds, unlike the Flow card's level-derivative.
 *  Hidden when no station is in range (US coasts only); the card only
 *  ever receives a non-empty list. */
@Composable
private fun CurrentsCard(
    events: List<com.nicetide.tides.data.CurrentEvent>,
    stationLabel: String,
    now: Long, offset: ZoneId, timeFormat: String,
    modifier: Modifier = Modifier,
) {
    val upcoming = events.filter { it.epochMillis >= now - 1800_000 }
        .sortedBy { it.epochMillis }.take(6)
    if (upcoming.isEmpty()) return
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val faint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val accent = MaterialTheme.colorScheme.primary
    GlassCard(modifier.fillMaxWidth(), corner = TideRadius.L) {
        Column(Modifier.padding(14.dp)) {
            Text("Currents", style = MaterialTheme.typography.labelMedium,
                color = dim)
            Text(
                stationLabel,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = faint,
            )
            upcoming.forEachIndexed { i, ev ->
                Row(
                    Modifier.fillMaxWidth()
                        .padding(top = if (i == 0) 8.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (ev.type) {
                            com.nicetide.tides.data.CurrentType.SLACK ->
                                "Slack water"
                            com.nicetide.tides.data.CurrentType.FLOOD ->
                                "Max flood"
                            com.nicetide.tides.data.CurrentType.EBB ->
                                "Max ebb"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (i == 0) FontWeight.SemiBold
                            else FontWeight.Normal,
                        color = if (i == 0) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.8f),
                        modifier = Modifier.weight(1f),
                    )
                    if (ev.type != com.nicetide.tides.data.CurrentType.SLACK) {
                        Text(
                            "%.1f kn".format(java.util.Locale.US, ev.speedKn) +
                                (ev.dirDeg?.let { " · ${it}°" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            Format.time(ev.epochMillis, offset, timeFormat),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold)
                        if (i == 0) Text(
                            "in " + TideMath.formatCountdown(
                                ev.epochMillis - now),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent)
                    }
                }
            }
            Text(
                "Predicted current at the named NOAA station — flood/ebb " +
                    "directions are where the water runs toward, °T.",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = faint,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}
