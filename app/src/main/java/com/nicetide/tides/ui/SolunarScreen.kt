package com.nicetide.tides.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.DayTides
import com.nicetide.tides.data.TideData
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * "Solunar" — sun and moon arc cards for today plus the 7-day moon-phase
 * strip. Arc height is a simple daylight sinusoid between rise and set.
 */
/** Arrangeable Solunar modules — ids match the LazyColumn items. */
private val SOLUNAR_CARDS = listOf(
    "sun", "moon", "strip", "events", "launches", "swx")

private val SOLUNAR_TITLES = mapOf(
    "sun" to "Sun arc", "moon" to "Moon arc",
    "strip" to "Moon week", "swx" to "Space weather",
    "launches" to "Launches", "events" to "Sky events")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SolunarScreen(
    data: TideData,
    timeFormat: String,
    offset: ZoneId,
    now: Long,
    modifier: Modifier = Modifier,
    loadLaunches: (suspend () -> List<com.nicetide.tides.data.RocketLaunch>)? = null,
    loadSpaceWeather: (suspend () -> com.nicetide.tides.data.SpaceWeather?)? = null,
) {
    val today = LocalDate.now(offset)
    val day = data.days.firstOrNull { it.date == today.toString() }
    val days = remember(data) { data.days.filter { it.moonPhase != null }.take(7) }
    val swx by produceState<com.nicetide.tides.data.SpaceWeather?>(
        null, loadSpaceWeather) {
        if (loadSpaceWeather != null) value = loadSpaceWeather()
    }
    val launches by produceState(
        emptyList<com.nicetide.tides.data.RocketLaunch>(), loadLaunches) {
        if (loadLaunches != null) value = loadLaunches()
    }

    // ---- jiggle/edit mode (iOS-style arrange, same as Forecast) ----
    val context = LocalContext.current
    val repo = remember { TideRepository.get(context) }
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    var editMode by remember { mutableStateOf(false) }
    BackHandler(editMode) { editMode = false }

    var cardOrder by remember {
        mutableStateOf(applyModuleOrder(SOLUNAR_CARDS, repo.solunarCardOrder)) }
    var cardsHidden by remember { mutableStateOf(repo.solunarCardsHidden) }
    val cardDrag = remember { CardDragState() }
    CardDragEdgeScroll(listState, cardDrag)

    val cardPresent = mapOf(
        "sun" to true,
        "moon" to true,
        "strip" to days.isNotEmpty(),
        "swx" to (swx != null),
        "launches" to launches.isNotEmpty(),
        "events" to true,
    )
    val visibleCards = cardOrder.filter {
        cardPresent[it] == true && it !in cardsHidden }
    val hiddenCards = cardOrder.filter { it in cardsHidden }

    Box(modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.align(Alignment.TopCenter)
            .widthIn(max = CONTENT_MAX_W).fillMaxWidth().fillMaxHeight(),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(visibleCards, key = { it }) { key ->
            Box(
                Modifier
                    .animateItem()
                    .zIndex(if (cardDrag.key == key) 1f else 0f)
                    .graphicsLayer {
                        if (key == cardDrag.key) {
                            val info = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == key }
                            if (info != null) translationY =
                                cardDrag.start + cardDrag.accum - info.offset
                        }
                    }
                    .jiggle(editMode, key.hashCode())
                    .then(if (!editMode) Modifier
                        .semantics {
                            onLongClick("Edit card layout") {
                                editMode = true; true
                            }
                        }
                        .pointerInput(key) {
                            detectTapGestures(onLongPress = {
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.LongPress)
                                editMode = true
                            })
                        } else Modifier)
                    .fillMaxWidth()
            ) {
                when (key) {
                    "sun" -> Box(Modifier.cascade("sol_sun", 0)) {
                        SunCard(day, now, timeFormat, offset,
                            data.latitude, data.longitude)
                    }
                    "moon" -> Box(Modifier.cascade("sol_moon", 1)) {
                        MoonCard(day, now, timeFormat, offset,
                            data.latitude, data.longitude)
                    }
                    "strip" ->
                        GlassCard(Modifier.fillMaxWidth()
                            .cascade("sol_strip", 2)) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement =
                                    Arrangement.SpaceEvenly,
                            ) {
                                for (d in days) {
                                    val date = LocalDate.parse(d.date)
                                    Column(horizontalAlignment =
                                        Alignment.CenterHorizontally) {
                                        Text(
                                            if (date == today) "Now"
                                            else date.format(DateTimeFormatter
                                                .ofPattern("EEE", Locale.US)),
                                            style = MaterialTheme.typography
                                                .labelSmall,
                                            color = if (date == today)
                                                MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                        CelestialGlyph("moon", d.moonPhase,
                                            d.moonIllumination, size = 30.dp)
                                        d.moonIllumination?.let {
                                            // the moon reads "full" for ~3
                                            // nights around the peak — only a
                                            // day named FULL_MOON may claim
                                            // 100%, so the strip agrees with
                                            // the full-moon milestone below
                                            val pct = (it * 100).roundToInt()
                                            val shown = if (pct >= 100 &&
                                                d.moonPhase != com.nicetide
                                                    .tides.data.MoonPhase
                                                    .FULL_MOON) 99 else pct
                                            Text(
                                                "$shown%",
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    "swx" -> swx?.let { sw ->
                        GlassCard(Modifier.fillMaxWidth()
                            .cascade("sol_swx", 3)) {
                            SpaceWeatherCard(sw, data.latitude)
                        }
                    }
                    "launches" -> if (launches.isNotEmpty()) {
                        GlassCard(Modifier.fillMaxWidth()
                            .cascade("sol_launches", 4)) {
                            LaunchesCard(launches, offset, timeFormat, now)
                        }
                    }
                    "events" ->
                        GlassCard(Modifier.fillMaxWidth()
                            .cascade("sol_events", 5)) {
                            SkyEventsCard(today)
                        }
                }
                if (editMode) {
                    ModuleEditChrome(
                        moduleKey = key,
                        listState = listState,
                        order = cardOrder,
                        onOrderChange = { nl ->
                            cardOrder = nl
                            repo.solunarCardOrder = nl
                        },
                        onHide = {
                            val nh = cardsHidden + key
                            cardsHidden = nh
                            repo.solunarCardsHidden = nh
                        },
                        drag = cardDrag,
                        haptics = haptics)
                }
            }
        }
        if (editMode && hiddenCards.isNotEmpty()) {
            item(key = "hidden") {
                HiddenModulesRow("Hidden modules",
                    hiddenCards.map { it to (SOLUNAR_TITLES[it] ?: it) },
                    onRestore = { k ->
                        val nh = cardsHidden - k
                        cardsHidden = nh
                        repo.solunarCardsHidden = nh
                    })
            }
        }
    }

    if (editMode) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 8.dp,
            modifier = Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 86.dp)
                .clickable { editMode = false },
        ) {
            Text("Done",
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 11.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.SemiBold)
        }
    }
    }
}

/**
 * Upcoming sky events — the next named full moon (with perigee/"supermoon"
 * flag), the next NASA-catalog eclipses, and the next meteor-shower peak.
 * Moon dates are computed on-device; eclipses and showers are the app's
 * baked astronomy tables, so every row is a real date, not an estimate.
 */
@Composable
private fun SkyEventsCard(today: LocalDate) {
    val context = LocalContext.current
    val events = remember(today) {
        com.nicetide.tides.data.SkyEvents.upcoming(today, 4) }
    if (events.isEmpty()) return
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text("UPCOMING SKY EVENTS",
            style = MaterialTheme.typography.labelMedium,
            color = dim, modifier = Modifier.padding(bottom = 6.dp))
        events.forEachIndexed { i, e ->
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, e.date)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                .clickable { openUrl(context, e.url) },
                verticalAlignment = Alignment.CenterVertically) {
                when (e.kind) {
                    com.nicetide.tides.data.SkyEvents.SkyEvent.Kind
                        .FULL_MOON -> CelestialGlyph("moon",
                        com.nicetide.tides.data.MoonPhase.FULL_MOON, 1.0,
                        size = 20.dp)
                    com.nicetide.tides.data.SkyEvents.SkyEvent.Kind
                        .ECLIPSE -> CelestialGlyph("moon",
                        com.nicetide.tides.data.MoonPhase.NEW_MOON, 0.0,
                        size = 20.dp)
                    com.nicetide.tides.data.SkyEvents.SkyEvent.Kind
                        .SHOWER -> CelestialGlyph("star", null, null,
                        size = 20.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(e.detail, style = MaterialTheme.typography.labelSmall,
                        color = dim)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(e.date.format(DateTimeFormatter.ofPattern(
                        "MMM d", Locale.US)),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text(when {
                        days <= 0 -> "today"
                        days == 1L -> "tomorrow"
                        days < 30 -> "in $days days"
                        days < 60 -> "in ${days / 7} wks"
                        else -> "in ${days / 30} mo"
                    }, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                Icon(Icons.Outlined.OpenInNew, contentDescription = null,
                    tint = dim.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 8.dp).size(13.dp))
            }
            if (i < events.size - 1) androidx.compose.material3
                .HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.07f))
        }
        Text("Moons computed on-device · eclipses: NASA canon · showers: annual peaks",
            style = MaterialTheme.typography.labelSmall,
            color = dim.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * Space-weather conditions — the geomagnetic half of the sky story.
 * Observed Kp with its NOAA G-scale label, the week's largest GOES
 * X-ray flare, the 3-day outlook peak, and an aurora hint when a storm
 * could reach the station's latitude. Carrington-class storms (G4+)
 * get the historical benchmark called out.
 */
@Composable
private fun SpaceWeatherCard(
    sw: com.nicetide.tides.data.SpaceWeather,
    lat: Double?,
) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val storm = sw.kp >= 5
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text("SPACE WEATHER", style = MaterialTheme.typography.labelMedium,
            color = dim, modifier = Modifier.padding(bottom = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kp %.1f".format(Locale.US, sw.kp),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (storm) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Text(sw.gScale, style = MaterialTheme.typography.bodyMedium,
                        color = if (storm) MaterialTheme.colorScheme.primary
                            else dim)
                }
                sw.carringtonNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("3-day outlook", style = MaterialTheme.typography.labelSmall,
                    color = dim)
                Text("Kp %.1f".format(Locale.US, sw.forecastMaxKp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
        }
        val flareLine = buildList {
            sw.biggestFlare?.let { add("Largest flare this week: $it") }
            if (sw.mxFlareCount > 0) add(
                "${sw.mxFlareCount} M/X-class event${if (sw.mxFlareCount == 1) "" else "s"}")
        }.joinToString(" · ")
        if (flareLine.isNotBlank()) {
            Text(flareLine, style = MaterialTheme.typography.labelSmall,
                color = dim, modifier = Modifier.padding(top = 8.dp))
        }
        sw.auroraHint(lat)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp))
        }
        Text("NOAA SWPC · observed ${relAgo(sw.observedMillis)}",
            style = MaterialTheme.typography.labelSmall,
            color = dim.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * Upcoming US-range launches — Vandenberg SFB, Cape Canaveral SFS, and
 * Kennedy SC. Each row shows the vehicle|mission name, the pad, the
 * T-0 in the display zone, and the provider's go/no-go status. Days-
 * precision NETs get a "≈" so a placeholder date doesn't read as firm.
 */
@Composable
private fun LaunchesCard(
    launches: List<com.nicetide.tides.data.RocketLaunch>,
    offset: ZoneId,
    timeFormat: String,
    now: Long,
) {
    val context = LocalContext.current
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val fmt = DateTimeFormatter.ofPattern(
        if (timeFormat == "24") "EEE MMM d · HH:mm" else "EEE MMM d · h:mm a",
        Locale.US)
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text("ROCKET LAUNCHES", style = MaterialTheme.typography.labelMedium,
            color = dim, modifier = Modifier.padding(bottom = 6.dp))
        launches.take(5).forEachIndexed { i, l ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                .clickable { l.pageUrl?.let { openUrl(context, it) } },
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.name, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = androidx.compose.ui.text.style
                            .TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            l.siteLabel, l.padName.takeIf { it.isNotBlank() },
                            l.provider.takeIf { it.isNotBlank() })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = dim)
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    val approx = !l.hasFirmNet
                    Text(
                        (if (approx) "≈ " else "") +
                            Instant.ofEpochMilli(l.netMillis).atZone(offset)
                                .format(fmt),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(relUntil(l.netMillis, now),
                            style = MaterialTheme.typography.labelSmall,
                            color = dim)
                        if (l.isGo) {
                            Spacer(Modifier.width(6.dp))
                            Text("GO", style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color(
                                    0xFF66BB6A))
                        }
                    }
                }
                if (l.pageUrl != null) Icon(Icons.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = dim.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 8.dp).size(13.dp))
            }
            if (i < minOf(launches.size, 5) - 1) androidx.compose.material3
                .HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.07f))
        }
        Text("Launch Library 2 · The Space Devs · Vandenberg, Cape Canaveral, Kennedy",
            style = MaterialTheme.typography.labelSmall,
            color = dim.copy(alpha = 0.6f),
            modifier = Modifier.padding(top = 8.dp))
    }
}

/** Open [url] in the user's browser — silent no-op when no handler
 *  exists (e.g. a stripped-down ROM without a browser). */
private fun openUrl(context: android.content.Context, url: String) {
    if (url.isBlank()) return
    runCatching {
        context.startActivity(android.content.Intent(
            android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
}

/** "3h ago" / "2d ago" for feed provenance stamps. */
private fun relAgo(millis: Long): String {
    if (millis <= 0) return "just now"
    val s = (System.currentTimeMillis() - millis) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60}m ago"
        s < 86_400 -> "${s / 3600}h ago"
        else -> "${s / 86_400}d ago"
    }
}

/** "in 4h" / "tomorrow" / "in 12d" for a future instant. */
private fun relUntil(millis: Long, now: Long): String {
    val s = (millis - now) / 1000
    return when {
        s < 0 -> "T-0 passed"
        s < 3600 -> "in ${maxOf(s / 60, 1)}m"
        s < 86_400 -> "in ${s / 3600}h"
        else -> "in ${s / 86_400}d"
    }
}

@Composable
private fun SunCard(
    day: DayTides?, now: Long, timeFormat: String, offset: ZoneId,
    lat: Double?, lon: Double?,
) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CelestialGlyph("sunrise", null, null, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Sun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                // daylight remaining between now and sunset
                day?.sunset?.let { set ->
                    if (now < set && (day.sunrise == null || now > day.sunrise)) {
                        val rem = set - now
                        Text(
                            "Daylight: ${rem / 3600_000}h ${(rem % 3600_000) / 60_000}m left",
                            style = MaterialTheme.typography.labelMedium, color = dim,
                        )
                    }
                }
            }
            if (day?.sunrise != null || day?.sunset != null) {
                val sunAlt = remember(lat, lon) {
                    if (lat == null || lon == null) null
                    else { t: Long ->
                        com.nicetide.tides.data.SolarMath
                            .sunAltAz(t, lat, lon).first }
                }
                ArcChart(day.sunrise, day.sunset, now, offset,
                    color = TideTokens.SUN, belowTail = true, altAt = sunAlt)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LabeledTime("Sunrise", day?.sunrise, timeFormat, offset)
                LabeledTime("Solar noon",
                    day?.let { d ->
                        if (d.sunrise != null && d.sunset != null)
                            (d.sunrise + d.sunset) / 2 else null
                    }, timeFormat, offset)
                LabeledTime("Sunset", day?.sunset, timeFormat, offset)
            }
            // day length + peak altitude — honest astronomy, no extra fetch
            if (lat != null && lon != null && day != null) {
                val noonAlt = remember(day.date) {
                    com.nicetide.tides.data.SolarMath.solarNoonAltitudeDeg(
                        LocalDate.parse(day.date), lat, lon)
                }
                val dayLen = if (day.sunrise != null && day.sunset != null)
                    day.sunset - day.sunrise else null
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Day length", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                        Text(
                            dayLen?.let { "${it / 3600_000}h ${(it % 3600_000) / 60_000}m" } ?: "—",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Peak altitude", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                        Text("${noonAlt.roundToInt()}°",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            // dawn/dusk grid — computed astronomically from station coords,
            // matching the reference's civil/nautical/astro rows
            if (lat != null && lon != null && day != null) {
                TwilightGrid(LocalDate.parse(day.date), lat, lon, offset, timeFormat, dim)
                SunGeometry(day, lat, lon, offset, timeFormat, dim)
            }
        }
    }
}

/**
 * Rise/set compass bearings (where the sun crosses the horizon) and the
 * golden-hour windows — the light photographers and surfers plan around,
 * defined as sun altitude between the horizon and +6° (zenith 84°).
 */
@Composable
private fun SunGeometry(
    day: DayTides, lat: Double, lon: Double,
    offset: ZoneId, timeFormat: String,
    dim: androidx.compose.ui.graphics.Color,
) {
    val date = LocalDate.parse(day.date)
    fun bearing(t: Long?): String? = t?.let {
        val (alt, az) = com.nicetide.tides.data.SolarMath
            .sunAltAz(it, lat, lon)
        if (alt > -3) "%d° %s".format(az.roundToInt(), compass16(az))
        else null
    }
    // effective offset on this date — honors DST boundaries in device mode
    val dateOffset = offset.rules.getOffset(
        date.atTime(12, 0).atZone(offset).toInstant())
    fun m(zenith: Double, rising: Boolean): Long? =
        com.nicetide.tides.data.SolarMath
            .sunTime(date, lat, lon, zenith, rising, dateOffset)
            ?.let { it.atDate(date).atZone(offset).toInstant().toEpochMilli() }
    // golden hour = horizon → +6° (zenith 90.833 → 84)
    val goldAm = day.sunrise?.let { it to m(84.0, true) }
    val goldPm = m(84.0, false)?.let { it to day.sunset }

    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Golden hour", style = MaterialTheme.typography.labelSmall,
                color = dim)
            val windows = buildList {
                goldAm?.let { (a, b) ->
                    if (b != null && b > a) add(
                        "${Format.time(a, offset, timeFormat).lowercase(Locale.US)} – " +
                            Format.time(b, offset, timeFormat).lowercase(Locale.US)) }
                goldPm?.let { (a, b) ->
                    if (b != null && b > a) add(
                        "${Format.time(a, offset, timeFormat).lowercase(Locale.US)} – " +
                            Format.time(b, offset, timeFormat).lowercase(Locale.US)) }
            }
            if (windows.isEmpty()) {
                Text("—", style = MaterialTheme.typography.labelLarge)
            } else {
                windows.forEach { w ->
                    Text(
                        w,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"),
                    )
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("Rises / sets", style = MaterialTheme.typography.labelSmall,
                color = dim)
            Text(
                "${bearing(day.sunrise) ?: "—"}  /  " +
                    (bearing(day.sunset) ?: "—"),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = "tnum"))
        }
    }
}

/** 3×2 grid of twilight times — Civil, Nautical, Astro dawn/dusk. */
@Composable
private fun TwilightGrid(
    date: LocalDate, lat: Double, lon: Double,
    offset: ZoneId, timeFormat: String, dim: androidx.compose.ui.graphics.Color,
) {
    // effective offset on this date — honors DST boundaries in device mode
    val dateOffset = offset.rules.getOffset(
        date.atTime(12, 0).atZone(offset).toInstant())
    fun t(zenith: Double, rising: Boolean): String =
        com.nicetide.tides.data.SolarMath.sunTime(date, lat, lon, zenith, rising, dateOffset)
            ?.let { lt ->
                lt.atDate(date).atZone(offset).toInstant().toEpochMilli()
                    .let { Format.time(it, offset, timeFormat).lowercase(Locale.US) }
            } ?: "—"
    val rows = listOf(
        Triple("Civil Dawn", t(com.nicetide.tides.data.SolarMath.ZENITH_CIVIL, true),
            "Civil Dusk" to t(com.nicetide.tides.data.SolarMath.ZENITH_CIVIL, false)),
        Triple("Nautical Dawn", t(com.nicetide.tides.data.SolarMath.ZENITH_NAUTICAL, true),
            "Nautical Dusk" to t(com.nicetide.tides.data.SolarMath.ZENITH_NAUTICAL, false)),
        Triple("Astro Dawn", t(com.nicetide.tides.data.SolarMath.ZENITH_ASTRO, true),
            "Astro Dusk" to t(com.nicetide.tides.data.SolarMath.ZENITH_ASTRO, false)),
    )
    // the two column pairs sit as a unit — letting them stretch the full
    // card leaves a dead gutter down the middle on tablets
    Column(Modifier.padding(top = 10.dp).widthIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((dawnLabel, dawnTime, dusk) in rows) {
            Row(Modifier.fillMaxWidth()) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        dawnTime,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(68.dp),
                    )
                    Text(dawnLabel, style = MaterialTheme.typography.labelSmall, color = dim)
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        dusk.second,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.width(68.dp),
                    )
                    Text(dusk.first, style = MaterialTheme.typography.labelSmall, color = dim)
                }
            }
        }
    }
}

@Composable
private fun MoonCard(
    day: DayTides?, now: Long, timeFormat: String, offset: ZoneId,
    lat: Double? = null, lon: Double? = null,
) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CelestialGlyph("moon", day?.moonPhase, day?.moonIllumination, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Moon", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (day?.moonrise != null || day?.moonset != null) {
                val moonAlt = remember(lat, lon) {
                    if (lat == null || lon == null) null
                    else { t: Long ->
                        com.nicetide.tides.data.SolarMath
                            .moonAltAz(t, lat, lon).first }
                }
                ArcChart(day.moonrise, day.moonset, now, offset,
                    color = TideTokens.MOON, belowTail = true, altAt = moonAlt)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    LabeledTime("Moonrise", day.moonrise, timeFormat, offset)
                    LabeledTime("Moonset", day.moonset, timeFormat, offset)
                }
            }
            day?.moonPhase?.let { phase ->
                Row(
                    Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CelestialGlyph("moon", phase, day.moonIllumination, size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(phase.displayName, style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium)
                        // status + moon age under the phase name — only real
                        // values, never fabricated when the source omits them
                        val sub = buildList {
                            day.moonIllumination?.let {
                                // cap at 99% unless today is the named full
                                // moon — same rule as the week strip
                                val pct = (it * 100).roundToInt()
                                add("${if (pct >= 100 && day.moonPhase !=
                                    com.nicetide.tides.data.MoonPhase
                                        .FULL_MOON) 99 else pct}% illuminated") }
                            day.moonAgeDays?.let { add("Day $it") }
                            if (day.moonrise != null && day.moonset != null) {
                                val above = if (day.moonrise < day.moonset)
                                    now in day.moonrise..day.moonset
                                else now > day.moonrise || now < day.moonset
                                add(if (above) "Above Horizon" else "Below Horizon")
                            }
                        }
                        if (sub.isNotEmpty()) {
                            Text(sub.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = dim)
                        }
                        com.nicetide.tides.data.MoonPhase.tideStage(day.moonAgeDays)?.let { stage ->
                            Text(
                                "$stage tide",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            SolunarActivity(day, now, offset, timeFormat, dim)
            MoonGeometry(day, now, offset, lat, lon, dim)
        }
    }
}

/**
 * Lunar geometry — geocentric distance now, the nearest perigee/apogee in
 * a ±15-day scan, moonrise bearing, and the perigean-spring flag when the
 * moon is both near perigee and near new/full (the king-tide setup).
 */
@Composable
private fun MoonGeometry(
    day: DayTides?, now: Long, offset: ZoneId,
    lat: Double?, lon: Double?,
    dim: androidx.compose.ui.graphics.Color,
) {
    val date = day?.let { LocalDate.parse(it.date) } ?: LocalDate.now(offset)
    val geo = remember(now / 3_600_000L, date) {
        val step = 3 * 3600_000L
        val window = 15 * 86_400_000L
        var minD = Double.MAX_VALUE; var minT = now
        var maxD = 0.0; var maxT = now
        var t = now - window
        while (t <= now + window) {
            val d = com.nicetide.tides.data.SolarMath.moonDistanceKm(t)
            if (d < minD) { minD = d; minT = t }
            if (d > maxD) { maxD = d; maxT = t }
            t += step
        }
        Triple(com.nicetide.tides.data.SolarMath.moonDistanceKm(now),
            minT, maxT)
    }
    val (distNow, perigeeT, apogeeT) = geo
    fun daysUntil(t: Long): String {
        val d = ((t - now).toDouble() / 86_400_000L)
        return when {
            kotlin.math.abs(d) < 0.75 -> "today"
            d > 0 -> "in ${d.roundToInt()} d"
            else -> "${(-d).roundToInt()} d ago"
        }
    }
    val age = com.nicetide.tides.data.SolarMath.lunarAge(date)
    val nearSyzygy = minOf(age, kotlin.math.abs(age - 14.765),
        29.5306 - age) < 1.5
    val nearPerigee = kotlin.math.abs(perigeeT - now) < 1.6 * 86_400_000L

    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Distance", style = MaterialTheme.typography.labelSmall,
                    color = dim)
                Text("%,d km".format(Locale.US, distNow.roundToInt()),
                    style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.weight(1f)) {
                Text("Perigee", style = MaterialTheme.typography.labelSmall,
                    color = dim)
                Text(daysUntil(perigeeT),
                    style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.weight(1f)) {
                Text("Apogee", style = MaterialTheme.typography.labelSmall,
                    color = dim)
                Text(daysUntil(apogeeT),
                    style = MaterialTheme.typography.labelLarge)
            }
            if (lat != null && lon != null) {
                day?.moonrise?.let { r ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("Rises",
                            style = MaterialTheme.typography.labelSmall,
                            color = dim)
                        val (alt, az) = com.nicetide.tides.data.SolarMath
                            .moonAltAz(r, lat, lon)
                        Text(if (alt > -3) "%d° %s".format(az.roundToInt(),
                            compass16(az)) else "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFeatureSettings = "tnum"))
                    }
                }
            }
        }
        if (nearSyzygy && nearPerigee) {
            Text(
                "Perigee near ${if (age < 7.4 || age > 22.1) "new" else "full"} " +
                    "moon — expect this month's largest range",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * Classical solunar table — major activity windows centered on the moon's
 * upper transit (midpoint of its up-arc) and the underfoot transit half a
 * lunar day later; minor windows at moonrise/moonset. Plus the upcoming
 * new/full moon dates from mean lunar age.
 */
@Composable
private fun SolunarActivity(
    day: DayTides?, now: Long, offset: ZoneId, timeFormat: String,
    dim: androidx.compose.ui.graphics.Color,
) {
    val r = day?.moonrise; val s = day?.moonset
    val date = day?.let { LocalDate.parse(it.date) } ?: LocalDate.now(offset)
    val dayMs = 24 * 3600_000L

    fun fmt(t: Long) = Format.time(t, offset, timeFormat).lowercase(Locale.US)
    fun window(center: Long, halfMs: Long) =
        "${fmt(center - halfMs)} – ${fmt(center + halfMs)}"

    data class Cell(val value: String, val label: String, val live: Boolean)
    val cells = ArrayList<Cell>(4)

    var moonUpMs: Long? = null
    if (r != null && s != null) {
        val upSpan = ((s - r) % dayMs + dayMs) % dayMs
        if (upSpan > 0) {
            moonUpMs = upSpan
            val overhead = r + upSpan / 2
            val underfoot = overhead + 12 * 3600_000L + 25 * 60_000L // 12h25m
            val major = 60 * 60_000L   // ±1h around a transit
            val minor = 45 * 60_000L   // ±45m around rise/set
            cells.add(Cell(window(overhead, major), "Major · overhead",
                now in overhead - major..overhead + major))
            cells.add(Cell(window(underfoot, major), "Major · underfoot",
                now in underfoot - major..underfoot + major))
            cells.add(Cell(window(r, minor), "Minor · moonrise",
                now in r - minor..r + minor))
            cells.add(Cell(window(s, minor), "Minor · moonset",
                now in s - minor..s + minor))
        }
    }

    // next phase milestones — mean synodic motion, ±0.3 day
    val synodic = 29.530588853
    val age = com.nicetide.tides.data.SolarMath.lunarAge(date)
    val toFull = (((14.765 - age) % synodic) + synodic) % synodic
    val toNew = (((-age) % synodic) + synodic) % synodic
    val dateFmt = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)
    val nextFull = date.plusDays(toFull.roundToInt().toLong())
    val nextNew = date.plusDays(toNew.roundToInt().toLong())

    if (cells.isEmpty() && day?.moonPhase == null) return

    Column(Modifier.padding(top = 12.dp)) {
        if (cells.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                Text("Activity", style = MaterialTheme.typography.labelSmall, color = dim)
                moonUpMs?.let {
                    Text(
                        "Moon up ${it / 3600_000}h ${(it % 3600_000) / 60_000}m",
                        style = MaterialTheme.typography.labelSmall, color = dim,
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in cells.chunked(2)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (c in row) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(c.value, style = MaterialTheme.typography.labelLarge,
                                    color = if (c.live) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (c.live) FontWeight.Bold else null,
                                    maxLines = 1, softWrap = false)
                                Text(c.label, style = MaterialTheme.typography.labelSmall,
                                    color = if (c.live) MaterialTheme.colorScheme.primary else dim,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(nextFull.format(dateFmt), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(6.dp))
                Text("Full moon", style = MaterialTheme.typography.labelSmall, color = dim)
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(nextNew.format(dateFmt), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(6.dp))
                Text("New moon", style = MaterialTheme.typography.labelSmall, color = dim)
            }
        }
    }
}

/**
 * Celestial altitude track plotted on a full 24-hour axis — the real
 * altitude curve when [altAt] is supplied (sun/moon ephemeris at an
 * instant), drawn as one continuous wave like the tide chart: a single
 * linear scale anchored to the horizon, colored above the horizon and
 * dimmed below when [belowTail]. Falls back to the old stitched-sine arc
 * when no sampler exists (previews without coordinates).
 */
@Composable
internal fun ArcChart(
    rise: Long?, set: Long?, now: Long, offset: ZoneId,
    color: Int, belowTail: Boolean = false,
    altAt: ((Long) -> Double)? = null,
) {
    val lineColor = androidx.compose.ui.graphics.Color(color)
    val tailColor = lineColor.copy(alpha = 0.35f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val axisArgb = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f).toArgb()
    val nowColor = androidx.compose.ui.graphics.Color(TideTokens.NOW)
    // the arc draws itself on first composition — the sun "travels" the sky
    val ambient = motionEnabled()
    val reveal = androidx.compose.runtime.remember {
        androidx.compose.animation.core.Animatable(if (ambient) 0f else 1f)
    }
    androidx.compose.runtime.LaunchedEffect(rise, set, ambient) {
        if (reveal.value < 1f) reveal.animateTo(
            1f, androidx.compose.animation.core.tween(
                TideMotion.REVEAL, easing = TideMotion.EaseOut))
    }
    val rv = reveal.value
    // the now marker pings like the hero chart's — ambient loops only
    val pingOn = ambientLoopsEnabled() && appForegrounded()
    val ping = androidx.compose.runtime.remember {
        androidx.compose.animation.core.Animatable(0f)
    }
    androidx.compose.runtime.LaunchedEffect(pingOn) {
        while (pingOn) {
            ping.snapTo(0f)
            ping.animateTo(1f, androidx.compose.animation.core.tween(1800,
                easing = androidx.compose.animation.core.LinearEasing))
        }
        if (!pingOn) ping.snapTo(0f)
    }
    val pv = ping.value
    // the real altitude track for this day — sampled once per (day, body)
    val dayMs = 24 * 3600_000L
    val dayStart = remember(rise, set, now, offset) {
        // moonrise/moonset skip ~3% of days (and polar suns skip whole
        // seasons) — anchor the axis to "today" when no event exists so
        // the altitude track still draws
        val any = (rise ?: set) ?: now
        Instant.ofEpochMilli(any).atZone(offset).toLocalDate()
            .atStartOfDay().atZone(offset).toInstant().toEpochMilli()
    }
    val track2 = remember(dayStart, altAt) {
        if (altAt == null) null
        else (0..96).map { i ->
            val t = dayStart + i * dayMs / 96
            t to altAt(t)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(118.dp).padding(top = 6.dp)) {
        val w = size.width; val h = size.height
        if (w <= 0f) return@Canvas
        val horizonY = h * 0.62f
        val labelStrip = 14.dp.toPx()
        val dayEnd = dayStart + dayMs
        fun x(t: Long) = ((t - dayStart).toFloat() / dayMs) * w

        // horizon first — the hour labels go on LAST so the wave can
        // never paint through them
        drawLine(track, Offset(0f, horizonY), Offset(w, horizonY), 1f.dp.toPx())
        val axisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            this.color = axisArgb; textSize = 11.5.sp.toPx()
        }
        fun axisLabels() {
            for (hour in intArrayOf(6, 12, 18)) {
                val lx = w * hour / 24f
                drawContext.canvas.nativeCanvas.drawText(
                    if (hour == 12) "12 PM" else if (hour < 12) "$hour AM"
                    else "${hour - 12} PM",
                    lx, horizonY + labelStrip - 2f, axisPaint)
            }
        }

        fun nowDot(nx: Float, ny: Float) {
            if (pv > 0f) {
                val pr = 4.4f.dp.toPx() + pv * 11f.dp.toPx()
                drawCircle(nowColor.copy(alpha = 0.45f * (1f - pv)), pr,
                    Offset(nx, ny), style = Stroke(width = 1.6f.dp.toPx()))
            }
            drawCircle(androidx.compose.ui.graphics.Color.White, 4.4f.dp.toPx(), Offset(nx, ny))
            drawCircle(nowColor, 3f.dp.toPx(), Offset(nx, ny))
        }

        if (track2 != null) {
            // real altitude — one linear scale anchored at the horizon so
            // the wave crosses rise/set smoothly (no stitched kinks). The
            // deeper of the day's extremes picks the scale, so a high-noon
            // sun really does arc taller than a winter one.
            val aMax = track2.maxOf { it.second }.coerceAtLeast(3.0)
            val aMin = track2.minOf { it.second }.coerceAtMost(-3.0)
            val sy = min((horizonY - 10f) / aMax,
                (h - horizonY - labelStrip) / (-aMin)).toFloat()
            fun y(alt: Double) = horizonY - (alt * sy).toFloat()
            val above = Path(); val below = Path()
            var penAbove = false; var penBelow = false
            for (i in 0 until track2.size - 1) {
                val (t0, a0) = track2[i]; val (t1, a1) = track2[i + 1]
                val x0 = x(t0); val x1 = x(t1)
                if ((a0 >= 0.0) == (a1 >= 0.0)) {
                    val p = if (a0 >= 0.0) above else below
                    if (a0 >= 0.0) { if (!penAbove) { p.moveTo(x0, y(a0)); penAbove = true }; penBelow = false }
                    else { if (!penBelow) { p.moveTo(x0, y(a0)); penBelow = true }; penAbove = false }
                    p.lineTo(x1, y(a1))
                } else {
                    // crossing — split the segment exactly at the horizon
                    val f = (a0 / (a0 - a1)).toFloat()
                    val cxp = x0 + (x1 - x0) * f
                    if (a0 >= 0.0) {
                        if (!penAbove) above.moveTo(x0, y(a0))
                        above.lineTo(cxp, horizonY)
                        below.moveTo(cxp, horizonY); below.lineTo(x1, y(a1))
                        penAbove = false; penBelow = true
                    } else {
                        if (!penBelow) below.moveTo(x0, y(a0))
                        below.lineTo(cxp, horizonY)
                        above.moveTo(cxp, horizonY); above.lineTo(x1, y(a1))
                        penBelow = false; penAbove = true
                    }
                }
            }
            val aStyle = Stroke(width = 2.5f.dp.toPx())
            val bStyle = Stroke(width = 2f.dp.toPx())
            if (rv >= 1f) {
                drawPath(above, lineColor, style = aStyle)
                if (belowTail) drawPath(below, tailColor, style = bStyle)
            } else {
                val pm = androidx.compose.ui.graphics.PathMeasure()
                for ((p, c, st) in listOf(Triple(above, lineColor, aStyle),
                    Triple(below, tailColor, bStyle))) {
                    if (p === below && !belowTail) continue
                    // forceClosed must stay false — a closed measure appends
                    // a closing chord to the trimmed segment
                    pm.setPath(p, false)
                    val seg = Path()
                    pm.getSegment(0f, pm.length * rv, seg, true)
                    drawPath(seg, c, style = st)
                }
            }
            rise?.let { drawCircle(lineColor, 3f.dp.toPx(),
                Offset(x(it), horizonY)) }
            set?.let { drawCircle(lineColor, 3f.dp.toPx(),
                Offset(x(it), horizonY)) }
            val nowAlt = if (now in dayStart until dayEnd) altAt?.invoke(now) else null
            if (nowAlt != null && (nowAlt >= 0.0 || belowTail))
                nowDot(x(now), y(nowAlt))
            axisLabels()
            return@Canvas
        }

        // fallback — stitched half-sines when no ephemeris is available;
        // needs both events
        val rise2 = rise ?: return@Canvas
        val set2 = set ?: return@Canvas
        if (rise2 == set2) return@Canvas
        val aboveAmp = (horizonY - 10f) * 0.72f
        val belowAmp = (h - horizonY - labelStrip) * 0.30f
        fun ySpan(t: Long, a: Long, b: Long, above: Boolean): Float {
            val f = sin(PI * (t - a).toDouble() / (b - a)).toFloat()
            return if (above) horizonY - f * aboveAmp else horizonY + f * belowAmp
        }
        val spans = ArrayList<Triple<Long, Long, Boolean>>(3)
        if (rise2 < set2) {
            spans.add(Triple(dayStart, rise2, false))
            spans.add(Triple(rise2, set2, true))
            spans.add(Triple(set2, dayEnd, false))
        } else {
            spans.add(Triple(dayStart, set2, true))
            spans.add(Triple(set2, rise2, false))
            spans.add(Triple(rise2, dayEnd, true))
        }
        spans.removeAll { it.second - it.first < 60_000L }
        for ((a, b, above) in spans) {
            if (!above && !belowTail) continue
            val p = Path()
            var t = a
            var first = true
            while (t <= b) {
                val px = x(t); val py = ySpan(t, a, b, above)
                if (first) { p.moveTo(px, py); first = false } else p.lineTo(px, py)
                t += (b - a) / 48
            }
            val style = Stroke(width = (if (above) 2.5f else 2f).dp.toPx())
            val c = if (above) lineColor else tailColor
            if (rv >= 1f) drawPath(p, c, style = style)
            else {
                val pm = androidx.compose.ui.graphics.PathMeasure()
                pm.setPath(p, false)
                val seg = Path()
                pm.getSegment(0f, pm.length * rv, seg, true)
                drawPath(seg, c, style = style)
            }
        }
        drawCircle(lineColor, 3f.dp.toPx(), Offset(x(rise2), horizonY))
        drawCircle(lineColor, 3f.dp.toPx(), Offset(x(set2), horizonY))
        val span = spans.firstOrNull { now in it.first..it.second }
        if (span != null && (span.third || belowTail))
            nowDot(x(now), ySpan(now, span.first, span.second, span.third))
        axisLabels()
    }
}

@Composable
private fun LabeledTime(label: String, millis: Long?, timeFormat: String, offset: ZoneId) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
        Text(
            millis?.let { Format.time(it, offset, timeFormat) } ?: "—",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
    }
}
