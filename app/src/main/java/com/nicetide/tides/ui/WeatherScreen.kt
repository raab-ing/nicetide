package com.nicetide.tides.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.BubbleChart
import androidx.compose.material.icons.outlined.Castle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Cyclone
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DeviceThermostat
import androidx.compose.material.icons.outlined.DirectionsBoat
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.EmojiNature
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.InvertColors
import androidx.compose.material.icons.outlined.Kayaking
import androidx.compose.material.icons.outlined.Kitesurfing
import androidx.compose.material.icons.outlined.Landslide
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.OutdoorGrill
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Pool
import androidx.compose.material.icons.outlined.ScubaDiving
import androidx.compose.material.icons.outlined.SetMeal
import androidx.compose.material.icons.outlined.SportsVolleyball
import androidx.compose.material.icons.outlined.Surfing
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material.icons.outlined.Toys
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Water
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nicetide.tides.data.MapTiles
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.WeatherGridPoint
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.ui.theme.TideTokens
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** Every overlay layer the slippy map can draw — the filter panel's
 *  checklist, in display order. Ids match the `"x" in layers` checks in
 *  the map's draw block. */
private val MAP_LAYERS = listOf(
    "wind" to "Wind", "waves" to "Waves", "swell" to "Swell",
    "temp" to "Air temp", "sea" to "Sea temp", "cloud" to "Cloud",
    "uv" to "UV index", "aqi" to "Air quality", "feels" to "Feels like",
    "humid" to "Humidity", "vis" to "Visibility", "press" to "Pressure",
    "quake" to "Quakes", "radar" to "Radar",
)

/** Arrangeable module cards on this tab — ids match the LazyColumn items.
 *  The attribution footer stays pinned at the end. */
private val FORECAST_CARDS = listOf(
    "map", "advisories", "storms", "stats", "goscore",
    "hourly", "daily", "marine7")

private val CARD_TITLES = mapOf(
    "map" to "Map", "advisories" to "Advisories",
    "storms" to "Tropical systems", "stats" to "Conditions",
    "goscore" to "Go Score",
    "hourly" to "Hourly forecast", "daily" to "Next days",
    "marine7" to "Marine outlook")

/**
 * "Weather" tab — a custom slippy-map card (OSM tiles + drawn wind/wave
 * overlays + optional RainViewer radar), a current-conditions stat grid,
 * and a 24h forecast strip. All data is Open-Meteo — free, keyless, global.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WeatherScreen(
    data: TideData,
    units: String,
    windUnit: String = "auto",
    tempUnit: String = "auto",
    distUnit: String = "auto",
    pressureUnit: String = "auto",
    dateFormat: String = "us",
    timeFormat: String,
    offset: ZoneId,
    loadWeather: suspend (Double, Double) -> WeatherReport?,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    loadRadarPath: suspend () -> Pair<String, String>?,
    loadQuakes: suspend (Double, Double) -> List<com.nicetide.tides.data.Quake> =
        { _, _ -> emptyList() },
    loadStorms: suspend (Double, Double) -> List<com.nicetide.tides.data.Storm> =
        { _, _ -> emptyList() },
    loadStormTrack: suspend (com.nicetide.tides.data.Storm) ->
        List<com.nicetide.tides.data.Nhc.TrackPoint> = { emptyList() },
    modifier: Modifier = Modifier,
) {
    val report by produceState<WeatherReport?>(null, data.latitude, data.longitude) {
        val la = data.latitude; val lo = data.longitude
        if (la != null && lo != null) value = loadWeather(la, lo)
    }
    val quakes by produceState<List<com.nicetide.tides.data.Quake>>(
        emptyList(), data.latitude, data.longitude) {
        val la = data.latitude; val lo = data.longitude
        if (la != null && lo != null) value = loadQuakes(la, lo)
    }
    val quake = quakes.firstOrNull()
    val storms by produceState<List<com.nicetide.tides.data.Storm>>(
        emptyList(), data.latitude, data.longitude) {
        val la = data.latitude; val lo = data.longitude
        if (la != null && lo != null) value = loadStorms(la, lo)
    }

    // active overlay layers on the inline map — every layer id in
    // MAP_LAYERS is reachable from the filter button inside the map
    var inlineLayers by remember { mutableStateOf(setOf("wind", "waves")) }
    // fullscreen map: null = closed; otherwise the initial overlay set
    var fullLayers by remember { mutableStateOf<Set<String>?>(null) }
    // when set, the fullscreen map centers on this storm and draws its
    // NHC forecast track instead of the station
    var stormFocus by remember {
        mutableStateOf<com.nicetide.tides.data.Storm?>(null) }
    val stormTrack by produceState<List<com.nicetide.tides.data.Nhc.TrackPoint>>(
        emptyList(), stormFocus) {
        val s = stormFocus
        if (s != null) value = loadStormTrack(s)
    }
    // quake detail sheet — opened from the tile or a map marker tap
    var quakeDetail by remember {
        mutableStateOf<com.nicetide.tides.data.Quake?>(null) }
    quakeDetail?.let { q ->
        QuakeSheet(q, if (data.latitude != null && data.longitude != null)
            com.nicetide.tides.data.WeatherAlerts.earthKm(
                data.latitude!!, data.longitude!!, q.lat, q.lon) else null,
            units, distUnit, offset, timeFormat,
            others = quakes.filter { it.timeMillis != q.timeMillis },
            onSelectOther = { quakeDetail = it })
            { quakeDetail = null }
    }

    // ---- jiggle/edit mode (iOS-style arrange) ----
    val context = LocalContext.current
    val repo = remember { TideRepository.get(context) }
    val haptics = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    var editMode by remember { mutableStateOf(false) }
    BackHandler(editMode) { editMode = false }

    var cardOrder by remember {
        mutableStateOf(applyModuleOrder(FORECAST_CARDS, repo.forecastCardOrder)) }
    var cardsHidden by remember { mutableStateOf(repo.forecastCardsHidden) }
    val cardDrag = remember { CardDragState() }
    var listWinY by remember { mutableFloatStateOf(0f) }
    var listWinH by remember { mutableFloatStateOf(0f) }

    val cardPresent = mapOf(
        "map" to true,
        "advisories" to data.advisories.isNotEmpty(),
        "storms" to storms.isNotEmpty(),
        "stats" to true,
        "goscore" to true,
        "hourly" to true,
        "daily" to (report?.daily?.isNotEmpty() == true),
        "marine7" to (report?.marineDaily
            ?.any { it.swellHeightMaxM != null } == true),
    )
    val visibleCards = cardOrder.filter {
        cardPresent[it] == true && it !in cardsHidden }
    val hiddenCards = cardOrder.filter { it in cardsHidden }

    /** Scrolls the card list while a tile drag is held near a screen edge —
     *  finger position arrives in window pixels. */
    val edgeScroll: suspend (Float) -> Unit = edgeScroll@{ fingerWinY ->
        if (listWinH <= 0f) return@edgeScroll
        val top = listWinY + 110f
        val bot = listWinY + listWinH - 150f
        when {
            fingerWinY > bot -> listState.scroll { scrollBy(42f) }
            fingerWinY < top -> listState.scroll { scrollBy(-42f) }
        }
    }

    CardDragEdgeScroll(listState, cardDrag)

    Box(modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.align(Alignment.TopCenter)
            .widthIn(max = CONTENT_MAX_W).fillMaxWidth().fillMaxHeight()
            .onGloballyPositioned {
                listWinY = it.positionInWindow().y
                listWinH = it.size.height.toFloat()
            },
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
                    .then(if (!editMode) Modifier.pointerInput(key) {
                        detectTapGestures(onLongPress = {
                            haptics.performHapticFeedback(
                                HapticFeedbackType.LongPress)
                            editMode = true
                        })
                    } else Modifier)
                    .fillMaxWidth()
            ) {
                when (key) {
                    "map" -> Box(Modifier.cascade("wx_map", 0)) {
                        WeatherMapCard(
                            lat = data.latitude, lon = data.longitude,
                            report = report, tileLoader = tileLoader,
                            loadRadarPath = loadRadarPath,
                            layers = inlineLayers,
                            onLayersChange = { inlineLayers = it },
                            units = units, windUnit = windUnit,
                            tempUnit = tempUnit,
                            distUnit = distUnit, pressureUnit = pressureUnit,
                            timeFormat = timeFormat, offset = offset,
                            quakes = quakes,
                            onQuakeTap = { quakeDetail = it },
                            onExpand = { fullLayers = inlineLayers },
                        )
                    }
                    "advisories" -> Box(Modifier.cascade("wx_advisories", 2)) {
                        AdvisoryCard(data.advisories, offset, timeFormat)
                    }
                    "storms" -> Box(Modifier.cascade("wx_storms", 2)) {
                        StormCard(storms, data.latitude, data.longitude,
                            units, windUnit, distUnit, pressureUnit,
                            offset, timeFormat,
                            onLocate = { s ->
                                stormFocus = s
                                fullLayers = setOf("wind")
                            })
                    }
                    "stats" -> Box(Modifier.cascade("wx_stats", 3)) {
                        StatGrid(report, units, windUnit, tempUnit,
                            distUnit, pressureUnit,
                            quakes = quakes,
                            lat = data.latitude, lon = data.longitude,
                            offset = offset, timeFormat = timeFormat,
                            editing = editMode,
                            onEnterEdit = { editMode = true },
                            onEdgeScroll = edgeScroll,
                            onOpen = { layer -> fullLayers = setOf(layer) })
                    }
                    "goscore" -> Box(Modifier.cascade("wx_goscore", 3)) {
                        GoScoreCard(data, report, offset, timeFormat)
                    }
                    "hourly" -> Box(Modifier.cascade("wx_hourly", 4)) {
                        HourlyStrip(report, units, windUnit, timeFormat, offset)
                    }
                    "daily" -> report?.daily?.takeIf { it.isNotEmpty() }
                        ?.let { days ->
                            Box(Modifier.cascade("wx_daily", 4)) {
                                DailyOutlook(days, units, windUnit,
                                    tempUnit, dateFormat)
                            }
                        }
                    "marine7" -> report?.marineDaily
                        ?.takeIf { d -> d.any { it.swellHeightMaxM != null } }
                        ?.let { days ->
                            Box(Modifier.cascade("wx_marine7", 5)) {
                                MarineOutlook(days, units, dateFormat)
                            }
                        }
                }
                if (editMode) {
                    // The stats card opts out of the overlay — its own
                    // tiles are the arrangeable unit inside.
                    ModuleEditChrome(
                        moduleKey = key,
                        listState = listState,
                        order = cardOrder,
                        onOrderChange = { nl ->
                            cardOrder = nl
                            repo.forecastCardOrder = nl
                        },
                        onHide = {
                            val nh = cardsHidden + key
                            cardsHidden = nh
                            repo.forecastCardsHidden = nh
                        },
                        drag = cardDrag,
                        haptics = haptics,
                        overlay = key != "stats")
                }
            }
        }
        if (editMode && hiddenCards.isNotEmpty()) {
            item(key = "hidden") {
                HiddenModulesRow("Hidden modules",
                    hiddenCards.map { it to (CARD_TITLES[it] ?: it) },
                    onRestore = { k ->
                        val nh = cardsHidden - k
                        cardsHidden = nh
                        repo.forecastCardsHidden = nh
                    })
            }
        }
        item(key = "attrib") {
            Text(
                "Map © OpenStreetMap contributors · Data: Open-Meteo · " +
                    "Radar: RainViewer · Quakes: USGS · Storms: NHC",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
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

    val fl = fullLayers
    if (fl != null && data.latitude != null && data.longitude != null) {
        FullMapDialog(
            lat = data.latitude, lon = data.longitude,
            report = report, tileLoader = tileLoader,
            loadRadarPath = loadRadarPath,
            initialLayers = fl,
            units = units, windUnit = windUnit, tempUnit = tempUnit,
            timeFormat = timeFormat, offset = offset,
            quakes = quakes,
            onQuakeTap = { quakeDetail = it },
            focusStorm = stormFocus, stormTrack = stormTrack,
            onClose = { fullLayers = null; stormFocus = null },
        )
    }
}

// ------------------------------------------------------------------ map

@Composable
private fun WeatherMapCard(
    lat: Double?, lon: Double?,
    report: WeatherReport?,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    loadRadarPath: suspend () -> Pair<String, String>?,
    layers: Set<String>,
    onLayersChange: (Set<String>) -> Unit,
    units: String,
    windUnit: String = "auto",
    tempUnit: String = "auto",
    distUnit: String = "auto",
    pressureUnit: String = "auto",
    timeFormat: String = "24",
    offset: ZoneId = ZoneOffset.UTC,
    quakes: List<com.nicetide.tides.data.Quake> = emptyList(),
    onQuakeTap: (com.nicetide.tides.data.Quake) -> Unit = {},
    onExpand: () -> Unit = {},
) {
    if (lat == null || lon == null) return
    var extraH by remember { mutableFloatStateOf(0f) }
    // the map's own top edge in window coords — the grab handle's y is
    // clamped against this so it can never be pushed off the bottom of
    // the screen no matter how tall the map grows
    var mapWinY by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val screenHpx = with(density) {
        androidx.compose.ui.platform.LocalConfiguration.current
            .screenHeightDp.dp.toPx() }
    val reservePx = with(density) { 108.dp.toPx() }  // nav bar + breathing room

    // forecast transport — the same scrubber the fullscreen dialog has,
    // brought inline: play steps hourly, the slider seeks, × puts it away
    val hours = remember(report) {
        report?.hourly?.map { it.millis } ?: emptyList() }
    var transportOn by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var hourIdx by remember(hours) {
        mutableIntStateOf(
            hours.indices.minByOrNull {
                kotlin.math.abs(hours[it] - System.currentTimeMillis())
            } ?: 0)
    }
    val forecastFg = appForegrounded()
    LaunchedEffect(playing, transportOn, hours, forecastFg) {
        while (playing && transportOn && forecastFg && hours.isNotEmpty()) {
            kotlinx.coroutines.delay(900)
            hourIdx = (hourIdx + 1) % hours.size
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Box(Modifier.padding(10.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(230.dp + with(density) { extraH.toDp() })
                    .clip(RoundedCornerShape(14.dp))
                    .onGloballyPositioned { mapWinY = it.positionInWindow().y }
            ) {
                WeatherMap(
                    lat = lat, lon = lon, report = report,
                    tileLoader = tileLoader, loadRadarPath = loadRadarPath,
                    layers = layers, onLayersChange = onLayersChange,
                    timeMillis = if (transportOn) hours.getOrNull(hourIdx)
                        else null,
                    units = units, windUnit = windUnit, tempUnit = tempUnit,
                    distUnit = distUnit, pressureUnit = pressureUnit,
                    quakes = quakes, onQuakeTap = onQuakeTap,
                    controlsExtra = {
                        if (hours.size > 1) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface
                                    .copy(alpha = 0.9f),
                                shape = RoundedCornerShape(10.dp),
                                border = glassBorder()) {
                                IconButton(
                                    onClick = {
                                        if (transportOn) playing = !playing
                                        else { transportOn = true
                                            playing = true }
                                    },
                                    modifier = Modifier.size(48.dp)) {
                                    Icon(
                                        if (transportOn && playing)
                                            Icons.Outlined.Pause
                                        else Icons.Outlined.PlayArrow,
                                        contentDescription =
                                            if (transportOn)
                                                "Pause the forecast timeline"
                                            else "Play the forecast timeline",
                                        tint = if (transportOn)
                                            MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme
                                            .onSurface)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize())

                // expand affordance — the map is too useful to stay boxed.
                // TopStart, not TopEnd: the CenterEnd control column's top
                // reaches the top-right corner on this short card.
                Surface(
                    color = glassColor(),
                    shape = RoundedCornerShape(10.dp), border = glassBorder(),
                    modifier = Modifier
                        .align(Alignment.TopStart).padding(8.dp),
                ) {
                    IconButton(onClick = onExpand,
                        modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Fullscreen, "Expand map",
                            tint = MaterialTheme.colorScheme.onSurface)
                    }
                }

                // inline transport bar — sits above the grab handle
                if (transportOn && hours.size > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface
                            .copy(alpha = 0.92f),
                        shape = RoundedCornerShape(12.dp),
                        border = glassBorder(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, bottom = 30.dp),
                    ) {
                        Row(
                            Modifier.padding(start = 4.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = {
                                transportOn = false; playing = false },
                                modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.Close, "Hide the timeline",
                                    tint = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = 0.6f),
                                    modifier = Modifier.size(16.dp))
                            }
                            Text(
                                hours.getOrNull(hourIdx)?.let {
                                    Instant.ofEpochMilli(it).atZone(offset)
                                        .format(DateTimeFormatter.ofPattern(
                                            if (timeFormat == "24")
                                                "EEE HH:mm"
                                            else "EEE h:mm a", Locale.US))
                                } ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface)
                            Slider(
                                value = hourIdx.toFloat(),
                                onValueChange = {
                                    hourIdx = it.roundToInt()
                                        .coerceIn(0, hours.size - 1)
                                    playing = false
                                },
                                valueRange = 0f..(hours.size - 1).toFloat(),
                                modifier = Modifier.weight(1f)
                                    .padding(start = 4.dp).height(26.dp),
                            )
                        }
                    }
                }

                // floating grab handle — its y is clamped to the visible
                // window bottom, so growing the map past the screen edge
                // can't strand it: drag down grows, drag up shrinks
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset {
                            val hit = 30.dp.toPx()
                            val mapH = 230.dp.toPx() + extraH
                            val y = minOf(mapH - hit - 4.dp.toPx(),
                                screenHpx - mapWinY - reservePx - hit)
                                .coerceAtLeast(20.dp.toPx())
                            IntOffset(0, y.roundToInt())
                        }
                        .width(130.dp).height(30.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, drag ->
                                extraH = (extraH + drag)
                                    .coerceIn(0f, 720.dp.toPx())
                            }
                        }
                        .semantics {
                            contentDescription =
                                "Drag to make the map taller or shorter"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(44.dp).height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.55f))
                    )
                }
            }
        }
    }
}

/**
 * Edge-to-edge map with overlay chips and a forecast time scrubber —
 * play steps through the hourly series, pause holds, the slider seeks.
 */
@Composable
private fun FullMapDialog(
    lat: Double, lon: Double,
    report: WeatherReport?,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    loadRadarPath: suspend () -> Pair<String, String>?,
    initialLayers: Set<String>,
    units: String, windUnit: String, tempUnit: String,
    distUnit: String = "auto", pressureUnit: String = "auto",
    timeFormat: String, offset: ZoneId,
    quakes: List<com.nicetide.tides.data.Quake> = emptyList(),
    onQuakeTap: (com.nicetide.tides.data.Quake) -> Unit = {},
    focusStorm: com.nicetide.tides.data.Storm? = null,
    stormTrack: List<com.nicetide.tides.data.Nhc.TrackPoint> = emptyList(),
    onClose: () -> Unit,
) {
    var layers by remember { mutableStateOf(initialLayers) }
    val hours = remember(report) { report?.hourly?.map { it.millis } ?: emptyList() }
    var hourIdx by remember(hours) {
        mutableIntStateOf(
            hours.indices.minByOrNull {
                kotlin.math.abs(hours[it] - System.currentTimeMillis())
            } ?: 0)
    }
    var playing by remember { mutableStateOf(false) }
    val historyFg = appForegrounded()
    LaunchedEffect(playing, hours, historyFg) {
        while (playing && historyFg && hours.isNotEmpty()) {
            kotlinx.coroutines.delay(900)
            hourIdx = (hourIdx + 1) % hours.size
        }
    }

    // quake-tile opens: fit the viewport to the week's epicenters (station
    // included so home stays visible) — (centerLat, centerLon, zoom)
    val quakeFit = remember(initialLayers, quakes) {
        if (initialLayers == setOf("quake") && quakes.isNotEmpty()) {
            val lats = quakes.map { it.lat } + lat
            val lons = quakes.map { it.lon } + lon
            val latSpan = ((lats.max() - lats.min()) * 1.3)
                .coerceAtLeast(0.4)
            val lonSpan = ((lons.max() - lons.min()) * 1.3)
                .coerceAtLeast(0.4)
            Triple((lats.min() + lats.max()) / 2,
                (lons.min() + lons.max()) / 2,
                when {
                    maxOf(latSpan, lonSpan) > 8.0 -> 6
                    maxOf(latSpan, lonSpan) > 4.0 -> 7
                    maxOf(latSpan, lonSpan) > 2.0 -> 8
                    else -> 9
                })
        } else null
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize()) {
            WeatherMap(
                lat = lat, lon = lon, report = report,
                tileLoader = tileLoader, loadRadarPath = loadRadarPath,
                layers = layers,
                onLayersChange = { layers = it },
                timeMillis = hours.getOrNull(hourIdx),
                units = units, windUnit = windUnit, tempUnit = tempUnit,
                distUnit = distUnit, pressureUnit = pressureUnit,
                quakes = quakes, onQuakeTap = onQuakeTap,
                focusLat = quakeFit?.first ?: focusStorm?.lat,
                focusLon = quakeFit?.second ?: focusStorm?.lon,
                initialZoom = quakeFit?.third ?: 9,
                focusStorm = focusStorm, stormTrack = stormTrack,
                modifier = Modifier.fillMaxSize())

            Surface(
                color = glassColor(),
                shape = RoundedCornerShape(10.dp), border = glassBorder(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 16.dp),
            ) {
                IconButton(onClick = onClose,
                    modifier = Modifier.width(40.dp).height(40.dp)) {
                    Icon(Icons.Outlined.Close, "Close map",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
            }

            // time transport — play/pause + seek across the forecast hours;
            // hidden when every active layer is time-free (quakes are
            // history, radar is the latest frame — nothing to scrub)
            if (hours.size > 1 &&
                layers.any { it != "quake" && it != "radar" }) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(16.dp), border = glassBorder(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                ) {
                    Column(Modifier.padding(start = 12.dp, end = 12.dp,
                        top = 6.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { playing = !playing },
                                modifier = Modifier.size(48.dp)) {
                                Icon(
                                    if (playing) Icons.Outlined.Pause
                                        else Icons.Outlined.PlayArrow,
                                    if (playing) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp))
                            }
                            val t = hours.getOrNull(hourIdx)
                            Text(
                                t?.let {
                                    Instant.ofEpochMilli(it).atZone(offset)
                                        .format(DateTimeFormatter.ofPattern(
                                            if (timeFormat == "24")
                                                "EEE HH:mm" else "EEE h:mm a",
                                            Locale.US))
                                } ?: "",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.weight(1f))
                            // scrubbed conditions at the station
                            report?.hourly?.minByOrNull {
                                kotlin.math.abs(it.millis - (t ?: 0))
                            }?.let { hh ->
                                Text(
                                    listOfNotNull(
                                        hh.windKmh?.let {
                                            Format.windSpeed(it, units, windUnit) },
                                        hh.waveHeightM?.let {
                                            if (units == "ft")
                                                "${(it * 3.28084).roundToInt()} ft"
                                            else "%.1f m".format(it) },
                                        hh.cloudCover?.let { "$it%" },
                                    ).joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = 0.7f))
                            }
                        }
                        Slider(
                            value = hourIdx.toFloat(),
                            onValueChange = {
                                hourIdx = it.roundToInt()
                                    .coerceIn(0, hours.size - 1)
                                playing = false
                            },
                            valueRange = 0f..(hours.size - 1).toFloat(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // quake-only view: no transport — just the week's count and
            // where the largest event hit, in a bottom glass pill
            if ("quake" in layers &&
                layers.all { it == "quake" || it == "radar" } &&
                quakes.isNotEmpty()) {
                val big = quakes.maxByOrNull { it.mag }!!
                // dark pill — same recipe as the Live map marker labels;
                // glassColor() washes out on light OSM tiles
                Surface(
                    color = Color(0xD9142038),
                    shape = RoundedCornerShape(18.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp,
                        Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                ) {
                    Text(
                        "${quakes.size} M4+ in the last 7 days · largest " +
                            "M${"%.1f".format(big.mag)} — ${big.place}",
                        maxLines = 2,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFF2F7FA),
                        modifier = Modifier.padding(horizontal = 14.dp,
                            vertical = 9.dp))
                }
            }
        }
    }
}

/**
 * Self-contained slippy map: OSM tiles + wind/wave overlays + optional
 * RainViewer radar + station pin + zoom buttons. Holds its own pan/zoom
 * state so the card and the fullscreen dialog each remember theirs.
 */
@Composable
private fun WeatherMap(
    lat: Double, lon: Double,
    report: WeatherReport?,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    loadRadarPath: suspend () -> Pair<String, String>?,
    /** active overlay layers — see MAP_LAYERS for every valid id */
    layers: Set<String>,
    /** non-null → the filter button + panel under the zoom controls edits
     *  this set via the callback */
    onLayersChange: ((Set<String>) -> Unit)? = null,
    /** forecast instant the overlays show; null = nearest to now */
    timeMillis: Long? = null,
    units: String,
    windUnit: String,
    tempUnit: String = "auto",
    distUnit: String = "auto",
    pressureUnit: String = "auto",
    quakes: List<com.nicetide.tides.data.Quake> = emptyList(),
    /** tap on a quake marker — the caller opens the detail sheet */
    onQuakeTap: (com.nicetide.tides.data.Quake) -> Unit = {},
    /** when set the map centers here instead of the station — used to
     *  locate a tropical system before drawing its forecast track */
    focusLat: Double? = null,
    focusLon: Double? = null,
    focusStorm: com.nicetide.tides.data.Storm? = null,
    stormTrack: List<com.nicetide.tides.data.Nhc.TrackPoint> = emptyList(),
    /** opening zoom level — the quake fit-over passes a smaller level so
     *  every recent epicenter lands inside the first frame */
    initialZoom: Int = 9,
    /** extra buttons appended under the zoom column (transport toggle) */
    controlsExtra: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val showRadar = "radar" in layers
    val showQuakes = "quake" in layers
    // quake marker hit areas in screen px — refilled on every draw, read by
    // the tap gesture
    val quakeHits = remember {
        mutableListOf<Triple<Float, Float, com.nicetide.tides.data.Quake>>() }

    var zInt by remember(initialZoom) { mutableIntStateOf(initialZoom) }
    // center in fractional tile coords at the current zInt — persists across
    // zooms; the zoom handlers scale it by 2 when changing levels. A storm
    // focus recenters the map on the system, not the station.
    var cx by remember(lat, lon, focusLat, focusLon) {
        mutableFloatStateOf(MapTiles.lonToX(focusLon ?: lon, zInt).toFloat()) }
    var cy by remember(lat, lon, focusLat, focusLon) {
        mutableFloatStateOf(MapTiles.latToY(focusLat ?: lat, zInt).toFloat()) }
    var scale by remember { mutableFloatStateOf(1f) }
    var canvasSize by remember { mutableStateOf(IntSize(0, 0)) }
    var filterOpen by remember { mutableStateOf(false) }

    fun zoomBy(dz: Int) {
        val nz = (zInt + dz).coerceIn(6, 12)
        if (nz == zInt) return
        val f = if (nz > zInt) 2f else 0.5f
        cx *= f; cy *= f; zInt = nz
        // re-clamp for the new zoom's viewport height
        val world = (1 shl zInt).toFloat()
        val ts = canvasSize.width / 3f * scale
        val vh = if (ts > 0f) canvasSize.height / ts else world
        cy = MapTiles.clampViewportCenter(cy, vh / 2f, world)
    }

    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    // when each tile landed — drives the per-tile fade-in so the map
    // materializes instead of popping
    val tileAge = remember { mutableStateMapOf<String, Long>() }
    var tileTick by remember { mutableIntStateOf(0) }
    val ambient = motionEnabled()
    // station-pin sonar ring — the tab's ambient cue, same recipe as the
    // Wonder Map pin; frozen with motion subtle/off
    val pinAmbient = ambientLoopsEnabled() && appForegrounded()
    val pinPulse by rememberInfiniteTransition(label = "pin").run {
        if (pinAmbient) animateFloat(0f, 1f,
            infiniteRepeatable(tween(2600), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(0f) }
    }
    // per-frame tick that runs only while some tile is mid-fade — zero cost
    // once everything has settled
    LaunchedEffect(tiles.size, ambient) {
        if (!ambient) return@LaunchedEffect
        while (tileAge.values.any {
            android.os.SystemClock.uptimeMillis() - it < TideMotion.MORPH + 60 }) {
            androidx.compose.runtime.withFrameNanos { }
            tileTick++
        }
    }
    var radarPath by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(showRadar) {
        if (showRadar && radarPath == null) radarPath = loadRadarPath()
    }

    // NEXRAD GetMap URLs don't embed a timestamp — key tiles by a 10-min
    // bucket or the disk cache would serve a permanently stale frame
    val radBucket = if (radarPath?.first == "nexrad")
        System.currentTimeMillis() / 600_000 else 0L

    val arrowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            // dark halo under every map label — white text is unreadable on
            // light OSM tiles without it
            setShadowLayer(6f, 0f, 0f, 0xB0000000.toInt())
        }
    }
    arrowPaint.textSize = with(density) { 12.sp.toPx() }
    arrowPaint.color = Color(0xFFEAF6FD).toArgb()

    // grid points at the displayed forecast hour — hourly-capable sources
    // carry `millis` per point; legacy current-only points pass through
    val gridNow = remember(report, timeMillis) {
        val g = report?.grid ?: return@remember emptyList<WeatherGridPoint>()
        val timed = g.filter { it.millis > 0 }
        if (timed.isEmpty()) g else {
            val target = timeMillis ?: System.currentTimeMillis()
            val hour = timed.map { it.millis }.distinct()
                .minByOrNull { kotlin.math.abs(it - target) }
                ?: return@remember emptyList()
            timed.filter { it.millis == hour }
        }
    }

    // track split into forecast/outlook legs once per storm change — the
    // draw block re-projects every pan frame but the partition never moves
    val trackFc = remember(stormTrack) { stormTrack.filter { !it.outlook } }
    val trackOc = remember(stormTrack) { stormTrack.filter { it.outlook } }
    val legPath = remember { Path() }

    Box(modifier) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .semantics {
                            contentDescription = "Forecast map" +
                                if (layers.isNotEmpty())
                                    " showing ${layers.size} data layers"
                                else ""
                        }
                        .pointerInput(zInt) {
                            // one detector owns pan AND pinch — a separate
                            // drag detector loses the slop race to transform
                            // and the map feels frozen
                            detectTransformGestures { _, pan, zoom, _ ->
                                // px-per-tile must match the draw loop
                                // (w/3 * scale) or pans overshoot the
                                // finger when scale != 1
                                val ts = size.width / 3f * scale
                                cx -= pan.x / ts
                                cy -= pan.y / ts
                                if (zoom != 1f) {
                                    scale = (scale * zoom).coerceIn(0.6f, 2.4f)
                                    // snap to the next tile level mid-gesture so
                                    // tiles refetch crisply instead of blurring
                                    while (scale > 1.4f && zInt < 12) {
                                        zInt += 1; cx *= 2f; cy *= 2f; scale /= 2f
                                    }
                                    while (scale < 0.7f && zInt > 6) {
                                        zInt -= 1; cx /= 2f; cy /= 2f; scale *= 2f
                                    }
                                    scale = scale.coerceIn(0.6f, 2.4f)
                                }
                                // keep the viewport inside the Mercator
                                // world — vertical voids read as blue bands
                                val world = (1 shl zInt).toFloat()
                                val vh = size.height / ts
                                cy = MapTiles.clampViewportCenter(
                                    cy, vh / 2f, world)
                            }
                        }
                        .pointerInput(showQuakes, quakes) {
                            detectTapGestures { tap ->
                                    if (!showQuakes) return@detectTapGestures
                                    val rPx = 22.dp.toPx()
                                    val hit = quakeHits.minByOrNull { (px, py, _) ->
                                        val dx = px - tap.x; val dy = py - tap.y
                                        dx * dx + dy * dy
                                    }
                                    if (hit != null) {
                                        val dx = hit.first - tap.x
                                        val dy = hit.second - tap.y
                                        if (dx * dx + dy * dy <= rPx * rPx)
                                            onQuakeTap(hit.third)
                                    }
                                }
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val ts = w / 3f * scale   // px per tile
                    val halfW = w / 2f / ts
                    val halfH = h / 2f / ts
                    val x0 = floor(cx - halfW).toInt()
                    val x1 = floor(cx + halfW).toInt()
                    val y0 = floor(cy - halfH).toInt()
                    val y1 = floor(cy + halfH).toInt()
                    val maxT = (1 shl zInt) - 1

                    // sea fallback under missing tiles
                    drawRect(Color(0xFF16324A))

                    for (tx in x0..x1) for (ty in y0..y1) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, maxT + 1)
                        val dl = (w / 2f + (tx - cx) * ts).roundToInt()
                        val dt = (h / 2f + (ty - cy) * ts).roundToInt()
                        val dw = (w / 2f + (tx + 1 - cx) * ts).roundToInt() - dl
                        val dh = (h / 2f + (ty + 1 - cy) * ts).roundToInt() - dt
                        val dstOff = IntOffset(dl, dt)
                        val dstSz = IntSize(dw, dh)
                        tiles["osm/$zInt/$txw/$ty"]?.let { bmp ->
                            // read the tick so mid-fade tiles keep redrawing;
                            // alpha climbs 0→1 over TideMotion.MORPH ms
                            @Suppress("UNUSED_EXPRESSION") tileTick
                            val age = tileAge["osm/$zInt/$txw/$ty"]
                                ?.let { android.os.SystemClock.uptimeMillis() - it }
                                ?: Long.MAX_VALUE
                            drawImage(bmp, dstOffset = dstOff, dstSize = dstSz,
                                alpha = (age / TideMotion.MORPH.toFloat()).coerceIn(0f, 1f))
                        }
                        if (showRadar) {
                            tiles["rad/$radBucket/$zInt/$txw/$ty"]?.let {
                                drawImage(it, dstOffset = dstOff, dstSize = dstSz, alpha = 0.5f)
                            }
                        }
                    }

                    // overlay layers at the grid points — each layer draws
                    // its own marks; value labels stack upward from the point
                    if (gridNow.isNotEmpty()) {
                        for (g in gridNow) {
                            val gx = w / 2f + ((MapTiles.lonToX(g.lon, zInt) - cx) * ts).toFloat()
                            val gy = h / 2f + ((MapTiles.latToY(g.lat, zInt) - cy) * ts).toFloat()
                            if (gx !in 0f..w || gy !in 0f..h) continue
                            if ("wind" in layers && g.windDirDeg != null) {
                                val r = with(density) { 16.dp.toPx() }
                                rotate(g.windDirDeg.toFloat() + 180f, pivot = Offset(gx, gy)) {
                                    val shaft = Path()
                                    shaft.moveTo(gx, gy + r)
                                    shaft.lineTo(gx, gy - r)
                                    shaft.moveTo(gx - r * 0.35f, gy - r * 0.55f)
                                    shaft.lineTo(gx, gy - r)
                                    shaft.lineTo(gx + r * 0.35f, gy - r * 0.55f)
                                    drawPath(shaft, Color(0xFFEAF6FD),
                                        style = Stroke(with(density) { 2.dp.toPx() }))
                                }
                                g.windKmh?.let { k ->
                                    // number-only speed in the resolved wind
                                    // unit — the suffix would clutter the cell.
                                    // Flips above the arrow near the card's
                                    // bottom edge so the label never clips.
                                    val wu = if (windUnit == "auto")
                                        (if (units == "ft") "mph" else "kmh") else windUnit
                                    val v = when (wu) {
                                        "mph" -> k * 0.621371
                                        "kn" -> k * 0.539957
                                        else -> k
                                    }
                                    arrowPaint.color = Color(0xFFEAF6FD).toArgb()
                                    val belowY = gy + r + with(density) { 12.dp.toPx() }
                                    val ty = if (belowY <= h - 2f) belowY
                                        else gy - r - with(density) { 4.dp.toPx() }
                                    drawContext.canvas.nativeCanvas.drawText(
                                        "${v.roundToInt()}", gx, ty, arrowPaint)
                                }
                            }
                            if ("cloud" in layers && g.cloudCover != null) {
                                drawCircle(Color.White.copy(
                                    alpha = 0.10f + g.cloudCover / 100f * 0.4f),
                                    with(density) { 13.dp.toPx() }, Offset(gx, gy))
                            }
                            // stacked value labels — above the point unless the
                            // top line would clip the card edge, then below
                            val stepPx = with(density) { 15.dp.toPx() }
                            val labels = buildList<Pair<String, Color>> {
                                if ("waves" in layers && g.waveHeightM != null) {
                                    add((if (units == "ft")
                                        "wv ${(g.waveHeightM * 3.28084).roundToInt()} ft"
                                    else "wv ${"%.1f".format(g.waveHeightM)} m")
                                        to Color(0xFFEAF6FD))
                                }
                                if ("swell" in layers && g.swellHeightM != null) {
                                    add((if (units == "ft")
                                        "sw ${(g.swellHeightM * 3.28084).roundToInt()} ft"
                                    else "sw ${"%.1f".format(g.swellHeightM)} m")
                                        to Color(0xFF9ADCF0))
                                }
                                if ("temp" in layers && g.tempC != null) {
                                    add(Format.temp(g.tempC, units, tempUnit)
                                        to tempTint(g.tempC))
                                }
                                if ("sea" in layers && g.seaTempC != null) {
                                    add("sea " + Format.temp(g.seaTempC, units, tempUnit)
                                        to Color(0xFF6FE3C1))
                                }
                                if ("cloud" in layers && g.cloudCover != null) {
                                    add("${g.cloudCover}%" to Color.White)
                                }
                                if ("uv" in layers && g.uvIndex != null) {
                                    add("uv ${g.uvIndex.roundToInt()}"
                                        to uvTint(g.uvIndex))
                                }
                                if ("feels" in layers && g.feelsLikeC != null) {
                                    add("feels " +
                                        Format.temp(g.feelsLikeC, units, tempUnit)
                                        to tempTint(g.feelsLikeC))
                                }
                                if ("humid" in layers && g.humidityPct != null) {
                                    add("${g.humidityPct}% rh"
                                        to Color(0xFF8EC8F0))
                                }
                                if ("vis" in layers && g.visibilityM != null) {
                                    add(Format.visibility(g.visibilityM,
                                        units, distUnit)
                                        to Color(0xFFC9D6E4))
                                }
                                if ("press" in layers && g.pressureMsl != null) {
                                    add(Format.pressure(g.pressureMsl,
                                        units, pressureUnit)
                                        to Color(0xFFD7C9F0))
                                }
                                if ("aqi" in layers && g.usAqi != null) {
                                    add("aqi ${g.usAqi.roundToInt()}"
                                        to aqiTint(g.usAqi))
                                }
                            }
                            val windR = with(density) { 16.dp.toPx() }
                            val windBelowY = gy + windR + with(density) { 12.dp.toPx() }
                            val hasWindSpeed = "wind" in layers &&
                                g.windDirDeg != null && g.windKmh != null
                            val windFlippedAbove = hasWindSpeed && windBelowY > h - 2f
                            // stacked value labels — above the point (and above a
                            // flipped wind-speed numeral near the bottom edge)
                            // unless the top line would clip the card edge, in
                            // which case they stack below the below-arrow wind
                            // numeral so numbers never overprint
                            val baseAboveOffset = with(density) { 22.dp.toPx() } +
                                (if (windFlippedAbove) stepPx else 0f)
                            val baseBelowOffset = with(density) { 26.dp.toPx() } +
                                (if (hasWindSpeed && !windFlippedAbove) stepPx else 0f)
                            val aboveTop = gy - baseAboveOffset -
                                (labels.size - 1) * stepPx
                            val ascending = aboveTop - stepPx >= 4f
                            labels.forEachIndexed { i, (text, color) ->
                                arrowPaint.color = color.toArgb()
                                drawContext.canvas.nativeCanvas.drawText(text, gx,
                                    if (ascending) gy - baseAboveOffset -
                                        i * stepPx
                                    else gy + baseBelowOffset +
                                        i * stepPx,
                                    arrowPaint)
                            }
                        }
                    }

                    // earthquake epicenters — ring sized by magnitude; the
                    // biggest recent event labels itself, the rest are dots.
                    // USGS last-7-days feed, positions are real.
                    quakeHits.clear()
                    if (showQuakes) {
                        for (q in quakes) {
                            val qx = w / 2f + ((MapTiles.lonToX(q.lon, zInt)
                                - cx) * ts).toFloat()
                            val qy = h / 2f + ((MapTiles.latToY(q.lat, zInt)
                                - cy) * ts).toFloat()
                            if (qx < -40 || qx > w + 40 ||
                                qy < -40 || qy > h + 40) continue
                            quakeHits += Triple(qx, qy, q)
                            val rr = with(density) {
                                (6f + q.mag.toFloat() * 1.6f).dp.toPx() }
                            val qc = if (q.tsunami == 1) Color(TideTokens.NOW)
                                else Color(0xFFF0734F)
                            drawCircle(qc.copy(alpha = 0.35f), rr, Offset(qx, qy))
                            drawCircle(Color.White.copy(alpha = 0.9f),
                                with(density) { 4.5.dp.toPx() }, Offset(qx, qy))
                            drawCircle(qc, with(density) { 3.5.dp.toPx() },
                                Offset(qx, qy))
                            arrowPaint.color = Color(0xFFEAF6FD).toArgb()
                            arrowPaint.textSize =
                                with(density) { 11.sp.toPx() }
                            drawContext.canvas.nativeCanvas.drawText(
                                "M${"%.1f".format(q.mag)}", qx,
                                qy - rr - with(density) { 4.dp.toPx() },
                                arrowPaint)
                        }
                    }

                    // forecast track — NHC TCM positions; FORECAST points
                    // solid, OUTLOOK (day 4-5) dimmer + dashed
                    val focus = focusStorm
                    if (focus != null) {
                        fun proj(px: Double, py: Double): Offset =
                            Offset(
                                w / 2f + ((MapTiles.lonToX(px, zInt)
                                    - cx) * ts).toFloat(),
                                h / 2f + ((MapTiles.latToY(py, zInt)
                                    - cy) * ts).toFloat())
                        val sc = if (focus.isMajor) Color(TideTokens.NOW)
                            else Color(TideTokens.SUN)
                        fun drawLeg(pts: List<Offset>, dashed: Boolean) {
                            if (pts.size < 2) return
                            legPath.rewind()
                            legPath.moveTo(pts[0].x, pts[0].y)
                            for (i in 1 until pts.size)
                                legPath.lineTo(pts[i].x, pts[i].y)
                            drawPath(legPath,
                                sc.copy(alpha = if (dashed) 0.45f else 0.85f),
                                style = Stroke(
                                    width = with(density) { 2.dp.toPx() },
                                    pathEffect = if (dashed)
                                        androidx.compose.ui.graphics.PathEffect
                                            .dashPathEffect(floatArrayOf(14f, 10f))
                                    else null))
                        }
                        // current position anchors the chain
                        val start = proj(focus.lon, focus.lat)
                        drawLeg(listOf(start) +
                            trackFc.map { proj(it.lon, it.lat) },
                            dashed = false)
                        if (trackFc.isNotEmpty() && trackOc.isNotEmpty())
                            drawLeg(listOf(
                                proj(trackFc.last().lon, trackFc.last().lat)) +
                                trackOc.map { proj(it.lon, it.lat) },
                                dashed = true)
                        else if (trackOc.isNotEmpty())
                            drawLeg(listOf(start) +
                                trackOc.map { proj(it.lon, it.lat) },
                                dashed = true)
                        arrowPaint.textSize = with(density) { 11.sp.toPx() }
                        for (p in stormTrack) {
                            val o = proj(p.lon, p.lat)
                            if (o.x !in -40f..w + 40 || o.y !in -40f..h + 40) continue
                            drawCircle(sc.copy(alpha = 0.3f),
                                with(density) { 8.dp.toPx() }, o)
                            drawCircle(Color.White.copy(alpha = 0.9f),
                                with(density) { 4.dp.toPx() }, o)
                            drawCircle(sc,
                                with(density) { 3.dp.toPx() }, o)
                            arrowPaint.color = Color(0xFFEAF6FD).toArgb()
                            drawContext.canvas.nativeCanvas.drawText(
                                "+${((p.validMillis - focus.updatedMillis)
                                    / 3600_000).coerceAtLeast(0)}h",
                                o.x, o.y - with(density) { 10.dp.toPx() },
                                arrowPaint)
                        }
                        // the storm itself — eye marker bigger than a grid dot
                        val eye = proj(focus.lon, focus.lat)
                        if (eye.x in 0f..w && eye.y in 0f..h) {
                            drawCircle(sc.copy(alpha = 0.25f),
                                with(density) { 15.dp.toPx() }, eye)
                            drawCircle(Color.White.copy(alpha = 0.9f),
                                with(density) { 10.5.dp.toPx() }, eye)
                            drawCircle(sc, with(density) { 8.dp.toPx() }, eye)
                            drawCircle(Color.White.copy(alpha = 0.9f),
                                with(density) { 2.5.dp.toPx() }, eye)
                            arrowPaint.color = Color(0xFFEAF6FD).toArgb()
                            arrowPaint.isFakeBoldText = true
                            drawContext.canvas.nativeCanvas.drawText(
                                focus.name.uppercase(Locale.US), eye.x,
                                eye.y - with(density) { 18.dp.toPx() },
                                arrowPaint)
                            arrowPaint.isFakeBoldText = false
                        }
                    }

                    // station pin — hidden while the map is storm-focused
                    val sx = w / 2f + ((MapTiles.lonToX(lon, zInt) - cx) * ts).toFloat()
                    val sy = h / 2f + ((MapTiles.latToY(lat, zInt) - cy) * ts).toFloat()
                    if (focus == null && sx in 0f..w && sy in 0f..h) {
                        if (pinPulse > 0f) {
                            val pr = with(density) {
                                (5 + 18 * pinPulse).dp.toPx() }
                            drawCircle(Color(TideTokens.NOW)
                                .copy(alpha = 0.30f * (1f - pinPulse)),
                                pr, Offset(sx, sy))
                        }
                        drawCircle(Color(TideTokens.NOW).copy(alpha = 0.3f),
                            with(density) { 10.dp.toPx() }, Offset(sx, sy))
                        drawCircle(Color(TideTokens.NOW),
                            with(density) { 4.5.dp.toPx() }, Offset(sx, sy))
                    }
                }

                // zoom buttons + the layer filter
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(color = glassColor(),
                        shape = RoundedCornerShape(10.dp), border = glassBorder()) {
                        IconButton(onClick = { zoomBy(1) },
                            modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Add, "Zoom in",
                                tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Surface(color = glassColor(),
                        shape = RoundedCornerShape(10.dp), border = glassBorder()) {
                        IconButton(onClick = { zoomBy(-1) },
                            modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Remove, "Zoom out",
                                tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    controlsExtra?.let { it() }
                    if (onLayersChange != null) {
                        Surface(
                            color = if (filterOpen)
                                MaterialTheme.colorScheme.primary
                                else glassColor(),
                            shape = RoundedCornerShape(10.dp),
                            border = glassBorder()) {
                            IconButton(onClick = { filterOpen = !filterOpen },
                                modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.FilterList,
                                    "Map layer filters",
                                    tint = if (filterOpen)
                                        MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                // legend — the overlays print bare numbers ("7") and tagged
                // heights ("wv 1 ft", "sw 2 ft"); one small pill says what
                // they mean. Hidden under the transport bar when it's up.
                val legendBits = buildList {
                    if ("wind" in layers) {
                        val wu = if (windUnit == "auto")
                            (if (units == "ft") "mph" else "kmh") else windUnit
                        add("↗ wind $wu")
                    }
                    if ("waves" in layers) add("wv = waves")
                    if ("swell" in layers) add("sw = swell")
                }
                if (legendBits.isNotEmpty()) {
                    Surface(
                        color = glassColor(), border = glassBorder(),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding(8.dp),
                    ) {
                        Text(legendBits.joinToString("  ·  "),
                            Modifier.padding(horizontal = 7.dp,
                                vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.8f))
                    }
                }

                // floating filter panel — all overlay layers in a compact
                // two-column grid, anchored beside the zoom column. Capped
                // + scrollable so every layer stays reachable when the map
                // is short (the inline card), harmless when it isn't.
                if (filterOpen && onLayersChange != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface
                            .copy(alpha = 0.96f),
                        shape = RoundedCornerShape(14.dp),
                        border = glassBorder(),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 52.dp)
                            .heightIn(max = 420.dp),
                    ) {
                        Column(Modifier.padding(8.dp)
                            .verticalScroll(rememberScrollState())) {
                            for (row in MAP_LAYERS.chunked(2)) {
                                Row(horizontalArrangement = Arrangement
                                    .spacedBy(6.dp),
                                    modifier = Modifier.padding(bottom = 6.dp)) {
                                    for ((id, label) in row) {
                                        val on = id in layers
                                        Surface(
                                            color = if (on)
                                                MaterialTheme.colorScheme.primary
                                                    .copy(alpha = 0.35f)
                                                else MaterialTheme.colorScheme
                                                    .surface.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(9.dp),
                                            border = glassBorder(),
                                            onClick = {
                                                onLayersChange(
                                                    if (on) layers - id
                                                    else layers + id)
                                            },
                                            modifier = Modifier.width(86.dp),
                                        ) {
                                            Text(label,
                                                Modifier.padding(
                                                    horizontal = 8.dp,
                                                    vertical = 7.dp),
                                                style = MaterialTheme.typography
                                                    .labelMedium,
                                                maxLines = 1,
                                                color = MaterialTheme.colorScheme
                                                    .onSurface)
                                        }
                                    }
                                    if (row.size == 1)
                                        Spacer(Modifier.width(86.dp))
                                }
                            }
                        }
                    }
                }
            }

            // fetch the tiles this viewport needs — same bounds the draw
            // loop derives from the real canvas. The old code guessed a
            // ~1.45:1 card, so the fullscreen dialog and the expanded card
            // never fetched their top/bottom rows and the sea underpaint
            // bled through as blue edges.
            LaunchedEffect(zInt, canvasSize,
                (cx * 4).roundToInt(), (cy * 4).roundToInt(), showRadar) {
                if (canvasSize.width <= 0 || canvasSize.height <= 0)
                    return@LaunchedEffect
                val ts = canvasSize.width / 3f * scale
                val viewW = canvasSize.width / ts
                val viewH = canvasSize.height / ts
                val x0 = floor(cx - viewW / 2).toInt() - 1
                val x1 = floor(cx + viewW / 2).toInt() + 1
                val y0 = floor(cy - viewH / 2).toInt() - 1
                val y1 = floor(cy + viewH / 2).toInt() + 1
                val maxT = (1 shl zInt) - 1
                val nT = maxT + 1
                for (tx in x0..x1) for (ty in y0..y1) {
                    if (ty < 0 || ty > maxT) continue
                    val txw = MapTiles.wrapTile(tx, nT)   // world wraps horizontally
                    val k = "osm/$zInt/$txw/$ty"
                    if (!tiles.containsKey(k)) {
                        launch {
                            tileLoader(MapTiles.osmUrl(zInt, txw, ty), "${zInt}_${txw}_$ty")
                                ?.let {
                                    tiles[k] = it
                                    tileAge[k] = android.os.SystemClock.uptimeMillis()
                                }
                        }
                    }
                    if (showRadar) {
                        val rk = "rad/$radBucket/$zInt/$txw/$ty"
                        val path = radarPath
                        if (path != null && !tiles.containsKey(rk)) {
                            val url = if (path.first == "nexrad")
                                MapTiles.nexradUrl(zInt, txw, ty)
                            else MapTiles.radarUrl(path.first, path.second,
                                zInt, txw, ty)
                            launch {
                                tileLoader(url, "rad_${radBucket}_${zInt}_${txw}_$ty")
                                    ?.let { tiles[rk] = it }
                            }
                        }
                    }
                }
                // bound the decoded-tile cache — endless panning would grow it
                // without limit (~256KB per bitmap). Viewport+2 rings at the
                // current zoom stays; evicted tiles reload from disk cache.
                if (tiles.size > 400) {
                    val keep = HashSet<String>()
                    for (tx in (x0 - 2)..(x1 + 2)) for (ty in (y0 - 2)..(y1 + 2)) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, nT)
                        keep += "osm/$zInt/$txw/$ty"
                        keep += "rad/$radBucket/$zInt/$txw/$ty"
                    }
                    (tiles.keys - keep).forEach {
                        tiles.remove(it); tileAge.remove(it) }
                }
            }
}

// ------------------------------------------------------------------ stats

/** Bento stat tile — uppercase icon label, big value, one supporting line.
 *  The Apple-Weather pattern: reads as an instrument panel, not a list. */
@Composable
private fun StatTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    sub: String?,
    modifier: Modifier = Modifier,
    iconRotation: Float = 0f,
    /** Tiles that deep-link to a map layer get a small map affordance in the
     *  header row instead of repeating "Tap for map" as body copy. */
    opensMap: Boolean = false,
) {
    Surface(
        color = glassColor(), border = glassBorder(),
        shape = RoundedCornerShape(18.dp), modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp).rotate(iconRotation))
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                if (opensMap) {
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Outlined.Map, "Opens the map",
                        tint = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.5f),
                        modifier = Modifier.size(12.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
            // the sub line's space is reserved even when empty — the grid is
            // an instrument panel, every tile holds the same dimensions
            Spacer(Modifier.height(2.dp))
            Text(sub ?: "", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                maxLines = 1)
        }
    }
}

/** Active alerts at this location — each row opens an in-app detail sheet
 *  rendering the agency's bulletin; the sheet footer still links out to the
 *  official report for provenance. Rows with no captured detail (rare — old
 *  cache entries) fall back to opening the report directly. */
@Composable
private fun AdvisoryCard(advisories: List<com.nicetide.tides.data.Advisory>,
    offset: ZoneId, timeFormat: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var detail by remember {
        mutableStateOf<com.nicetide.tides.data.Advisory?>(null) }
    detail?.let { AdvisorySheet(it, offset, timeFormat) { detail = null } }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            advisories.forEach { a ->
                val color = a.tint
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = a.hasDetail() || a.url.isNotBlank(),
                            role = androidx.compose.ui.semantics.Role.Button) {
                            if (a.hasDetail()) detail = a
                            else runCatching {
                                context.startActivity(android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(a.url)))
                            }
                        }
                        .semantics {
                            contentDescription =
                                "${a.event} — tap for details"
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Warning, contentDescription = null,
                        tint = color, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.event,
                            style = MaterialTheme.typography.titleSmall,
                            color = color)
                        Text(
                            listOfNotNull(
                                a.source.ifBlank { null },
                                if (a.hasDetail() || a.url.isNotBlank())
                                    "Tap for details" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.55f),
                        )
                    }
                    if (a.hasDetail() || a.url.isNotBlank()) Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null,
                        tint = color.copy(alpha = 0.8f),
                        modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/**
 * Active tropical systems near this station's basin — NHC's official feed.
 * Each row opens an in-app sheet; the card exists only while storms are
 * active (a quiet ocean adds no row, per progressive disclosure).
 */
@Composable
private fun StormCard(
    storms: List<com.nicetide.tides.data.Storm>,
    lat: Double?, lon: Double?,
    units: String, windUnit: String,
    distUnit: String = "auto", pressureUnit: String = "auto",
    offset: ZoneId, timeFormat: String,
    onLocate: (com.nicetide.tides.data.Storm) -> Unit = {},
) {
    var detail by remember {
        mutableStateOf<com.nicetide.tides.data.Storm?>(null) }
    detail?.let { s ->
        StormSheet(s, if (lat != null && lon != null)
            com.nicetide.tides.data.WeatherAlerts.earthKm(
                lat, lon, s.lat, s.lon) else null,
            units, windUnit, distUnit, pressureUnit, offset, timeFormat,
            onLocate = { detail = null; onLocate(s) }) { detail = null }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("TROPICAL SYSTEMS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 2.dp))
            storms.forEach { s ->
                val tint = if (s.isMajor) Color(TideTokens.NOW)
                    else Color(TideTokens.SUN)
                val dist = if (lat != null && lon != null)
                    com.nicetide.tides.data.WeatherAlerts.earthKm(
                        lat, lon, s.lat, s.lon) else null
                val bearing = if (lat != null && lon != null)
                    com.nicetide.tides.data.Nhc.bearingDeg(
                        lat, lon, s.lat, s.lon) else null
                val ago = if (s.updatedMillis > 0) {
                    val h = (System.currentTimeMillis() - s.updatedMillis) / 3_600_000L
                    when {
                        h < 1 -> "<1h ago"
                        h < 48 -> "${h}h ago"
                        else -> "${h / 24}d ago"
                    }
                } else null
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button) {
                            detail = s
                        }
                        .semantics {
                            contentDescription =
                                "${s.label} ${s.name} — tap for details"
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Cyclone, contentDescription = null,
                        tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${s.name} · ${s.label}",
                            style = MaterialTheme.typography.titleSmall,
                            color = tint)
                        Text(
                            buildList {
                                if (s.windKt > 0) add("${s.windKt} kt")
                                if (s.pressureMb > 0) add(Format.pressure(
                                    s.pressureMb.toDouble(), units, pressureUnit))
                                if (s.moveDirDeg != null) {
                                    val move = compass(s.moveDirDeg.toDouble()) +
                                        (s.moveSpeedMph?.let {
                                            " at ${Format.windSpeed(
                                                it * 1.60934, units, windUnit)}"
                                        } ?: "")
                                    add("moving $move")
                                }
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.6f),
                        )
                        Text(
                            buildList {
                                if (dist != null && bearing != null)
                                    add("${Format.distance(dist, units, distUnit)} " +
                                        "${compass(bearing)} of station")
                                if (s.advisoryNum.isNotBlank())
                                    add("Advisory #${s.advisoryNum}")
                                ago?.let { add("NHC · $it") }
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.45f),
                        )
                    }
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null,
                        tint = tint.copy(alpha = 0.8f),
                        modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}

/**
 * 8-day outlook — compact rows so a glance answers "is this week worth
 * planning around": day, hi/lo, rain odds, peak wind. Open-Meteo daily
 * block; dates are GMT strings, shifted into station-local for the label.
 */
@Composable
private fun DailyOutlook(
    days: List<com.nicetide.tides.data.DailyWeather>,
    units: String, windUnit: String, tempUnit: String, dateFormat: String,
) {
    val shown = days.take(7)
    val weekLo = shown.mapNotNull { it.loC }.minOrNull()
    val weekHi = shown.mapNotNull { it.hiC }.maxOrNull()
    val weekSpan = if (weekLo != null && weekHi != null)
        (weekHi - weekLo).coerceAtLeast(1.0) else null
    val barTrack = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val barFill = MaterialTheme.colorScheme.primary
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("NEXT DAYS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 6.dp))
            shown.forEachIndexed { i, d ->
                val date = runCatching { LocalDate.parse(d.date) }
                    .getOrNull() ?: return@forEachIndexed
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (i) {
                            0 -> "Today"
                            1 -> "Tomorrow"
                            else -> Format.dayDate(date, dateFormat)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (i == 0) FontWeight.SemiBold
                            else FontWeight.Normal,
                        modifier = Modifier.width(96.dp))
                    d.precipProbPct?.takeIf { it >= 15 }?.let { pp ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.width(46.dp),
                        ) {
                            Icon(
                                Icons.Outlined.WaterDrop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(11.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text("$pp%",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                                    .copy(alpha = 0.9f))
                        }
                    } ?: Spacer(Modifier.width(46.dp))
                    Text(
                        d.loC?.let { Format.temp(it, units, tempUnit) } ?: "—",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        modifier = Modifier.width(34.dp),
                    )
                    if (weekSpan != null && weekLo != null && d.loC != null && d.hiC != null) {
                        val f0 = ((d.loC - weekLo) / weekSpan).toFloat().coerceIn(0f, 1f)
                        val f1 = ((d.hiC - weekLo) / weekSpan).toFloat().coerceIn(0f, 1f)
                        Canvas(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                                .height(5.dp),
                        ) {
                            val r = androidx.compose.ui.geometry.CornerRadius(
                                size.height / 2f, size.height / 2f)
                            drawRoundRect(barTrack, cornerRadius = r)
                            val startX = f0 * size.width
                            val barW = ((f1 - f0) * size.width).coerceAtLeast(size.height)
                            drawRoundRect(
                                barFill,
                                topLeft = Offset(startX.coerceAtMost(size.width - barW), 0f),
                                size = androidx.compose.ui.geometry.Size(barW, size.height),
                                cornerRadius = r,
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Text(
                        d.hiC?.let { Format.temp(it, units, tempUnit) } ?: "—",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.width(36.dp),
                    )
                    d.windMaxKmh?.let { w ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.width(66.dp),
                        ) {
                            Icon(Icons.Outlined.North, contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.4f),
                                modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(speedLabel(w, units, windUnit),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.65f))
                        }
                    }
                }
                if (i < shown.size - 1) HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.07f))
            }
        }
    }
}

/** A condition tile — keyed so jiggle/edit mode can reorder and hide it. */
private class StatSpec(
    val key: String, val title: String,
    val content: @Composable (Modifier) -> Unit)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StatGrid(report: WeatherReport?, units: String,
    windUnit: String, tempUnit: String,
    distUnit: String = "auto", pressureUnit: String = "auto",
    quakes: List<com.nicetide.tides.data.Quake> = emptyList(),
    lat: Double? = null, lon: Double? = null,
    offset: ZoneId = ZoneOffset.UTC, timeFormat: String = "12",
    editing: Boolean = false,
    onEnterEdit: () -> Unit = {},
    onEdgeScroll: suspend (Float) -> Unit = {},
    onOpen: (String) -> Unit = {},
) {
    if (report == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            WaterlineLoader()
        }
        return
    }
    val context = LocalContext.current
    val repo = remember { TideRepository.get(context) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    var statOrder by remember { mutableStateOf(repo.forecastStatOrder) }
    var statsHidden by remember { mutableStateOf(repo.forecastStatsHidden) }

    fun tap(layer: String) =
        if (editing) Modifier
        else Modifier.combinedClickable(
            role = androidx.compose.ui.semantics.Role.Button,
            onClick = { onOpen(layer) },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onEnterEdit()
            })

    val tiles = buildList<StatSpec> {
        report.airTempC?.let { t ->
            add(StatSpec("air", "Air") { StatTile(Icons.Outlined.Thermostat, "AIR",
                Format.temp(t, units, tempUnit), null, it.then(tap("temp")),
                opensMap = true) })
        }
        report.waterTempC?.let { t ->
            add(StatSpec("sea", "Sea") { StatTile(Icons.Outlined.Water, "SEA",
                Format.temp(t, units, tempUnit), null, it.then(tap("sea")),
                opensMap = true) })
        }
        report.windKmh?.let { w ->
            add(StatSpec("wind", "Wind") { StatTile(Icons.Outlined.North, "WIND",
                windLabel(w, report.windDirDeg, units, windUnit),
                report.gustKmh?.let {
                    "Gusts ${speedLabel(it, units, windUnit)}" },
                it.then(tap("wind")),
                iconRotation = report.windDirDeg?.toFloat()?.plus(180f) ?: 0f,
                opensMap = true) })
        }
        report.waveHeightM?.let { w ->
            add(StatSpec("waves", "Waves") { StatTile(Icons.Outlined.Waves, "WAVES",
                waveLabel(w, report.waveDirDeg, units),
                report.wavePeriodS?.let { "${it.roundToInt()} s period" },
                it.then(tap("waves")), opensMap = true) })
        }
        report.swellHeightM?.let { s ->
            add(StatSpec("swell", "Swell") { StatTile(Icons.Outlined.Waves, "SWELL",
                waveLabel(s, report.swellDirDeg, units),
                report.swellPeriodS?.let { "${it.roundToInt()} s period" },
                it.then(tap("swell")), opensMap = true) })
        }
        // wind-sea chop vs groundswell split — matters to surfers and boats
        report.windWaveHeightM?.let { ww ->
            if (ww > 0.05) add(StatSpec("windwaves", "Wind waves") {
                StatTile(Icons.Outlined.Air, "WIND WAVES",
                waveLabel(ww, report.windWaveDirDeg, units),
                report.windWavePeriodS?.let { "${it.roundToInt()} s period" },
                it.then(tap("waves")), opensMap = true) })
        }
        report.cloudCover?.let { c ->
            add(StatSpec("cloud", "Cloud") { StatTile(Icons.Outlined.Cloud,
                "CLOUD", "$c%", null, it.then(tap("cloud")), opensMap = true) })
        }
        report.precipMm?.let { p -> if (p > 0)
            add(StatSpec("rain", "Rain") { StatTile(Icons.Outlined.WaterDrop,
                "RAIN", Format.precip(p, units), null, it.then(tap("radar")),
                opensMap = true) })
        }
        // every tile deep-links to its own map layer — the map icon in the
        // header row is the affordance
        report.uvIndex?.let { uv ->
            add(StatSpec("uv", "UV index") { StatTile(Icons.Outlined.LightMode,
                "UV INDEX", uv.roundToInt().toString(), uvBand(uv),
                it.then(tap("uv")), opensMap = true) })
        }
        report.usAqi?.let { a ->
            add(StatSpec("aqi", "Air quality") { StatTile(Icons.Outlined.Air,
                "AIR QUALITY",
                a.roundToInt().toString(),
                listOfNotNull(aqiBand(a),
                    report.pm25UgM3?.let { "PM2.5 ${it.roundToInt()} µg/m³" })
                    .joinToString(" · "), it.then(tap("aqi")), opensMap = true) })
        }
        report.feelsLikeC?.let { f ->
            add(StatSpec("feelslike", "Feels like") {
                StatTile(Icons.Outlined.DeviceThermostat, "FEELS LIKE",
                Format.temp(f, units, tempUnit), "Apparent temp",
                it.then(tap("feels")), opensMap = true) })
        }
        report.humidityPct?.let { hu ->
            add(StatSpec("humidity", "Humidity") {
                StatTile(Icons.Outlined.InvertColors, "HUMIDITY", "$hu%",
                report.dewPointC?.let {
                    "Dew point ${Format.temp(it, units, tempUnit)}" },
                it.then(tap("humid")), opensMap = true) })
        }
        report.visibilityM?.let { v ->
            add(StatSpec("visibility", "Visibility") {
                StatTile(Icons.Outlined.Visibility, "VISIBILITY",
                Format.visibility(v, units, distUnit), visibilityBand(v),
                it.then(tap("vis")), opensMap = true) })
        }
        report.pressureMsl?.let { p ->
            add(StatSpec("pressure", "Pressure") {
                StatTile(Icons.Outlined.Speed, "PRESSURE",
                Format.pressure(p, units, pressureUnit), "Sea level",
                it.then(tap("press")), opensMap = true) })
        }
        report.precipProbPct?.let { pp -> if (pp >= 10)
            add(StatSpec("precip", "Precip chance") {
                StatTile(Icons.Outlined.Umbrella, "PRECIP", "$pp%",
                "Chance in coming hours", it.then(tap("radar")),
                opensMap = true) })
        }
        // nearest recent quake — always shown so "quiet" is information,
        // not a missing tile; the map shows every event's epicenter and a
        // marker tap opens the detail sheet (which lists the week's set)
        add(StatSpec("quake", "Earthquakes") { mod ->
            val quake = quakes.firstOrNull()
            val dist = quake?.takeIf { lat != null && lon != null }?.let {
                com.nicetide.tides.data.WeatherAlerts.earthKm(
                    lat!!, lon!!, it.lat, it.lon)
            }
            val ago = quake?.let {
                val h = (System.currentTimeMillis() - it.timeMillis) / 3_600_000L
                when {
                    h < 1 -> "<1h ago"
                    h < 48 -> "${h}h ago"
                    else -> "${h / 24}d ago"
                }
            }
            StatTile(
                Icons.Outlined.Landslide, "EARTHQUAKE",
                quake?.let { "M%.1f".format(it.mag) } ?: "Quiet",
                listOfNotNull(
                    quake?.place,
                    dist?.let { Format.distance(it, units, distUnit) + " away" },
                    ago,
                    if (quake == null)
                        "No M4+ · ${Format.distance(800.0, units, distUnit)} · 7d"
                    else null,
                ).joinToString(" · "),
                mod.then(tap("quake")),
                opensMap = true)
        })
    }

    val byKey = tiles.associateBy { it.key }
    val ordered = applyModuleOrder(tiles.map { it.key }, statOrder)
    val visibleKeys = ordered.filter { it !in statsHidden }
    val hiddenKeys = ordered.filter { it in statsHidden }
    val visNow = rememberUpdatedState(visibleKeys)
    val ambient = motionEnabled()
    var tileHPx by remember { mutableFloatStateOf(0f) }
    val gapPx = with(density) { 10.dp.toPx() }

    if (!editing) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (rowKeys in visibleKeys.chunked(2)) {
                // a lone last tile takes the whole row — a half-width
                // tile beside dead space reads as an accident
                if (rowKeys.size == 1) {
                    byKey[rowKeys[0]]?.content?.invoke(
                        Modifier.fillMaxWidth().onSizeChanged {
                            if (it.height > tileHPx)
                                tileHPx = it.height.toFloat()
                        })
                    continue
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (k in rowKeys) Box(Modifier.weight(1f)) {
                        byKey[k]?.content?.invoke(
                            Modifier.fillMaxWidth().onSizeChanged {
                                if (it.height > tileHPx)
                                    tileHPx = it.height.toFloat()
                            })
                    }
                }
            }
        }
        return
    }

    // ---- edit mode: absolute-positioned slots so every tile animates to
    // its new seat on reorder; the dragged tile tracks the finger ----
    var gridW by remember { mutableFloatStateOf(0f) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragStartSlot by remember { mutableStateOf(Offset.Zero) }
    var dragAccum by remember { mutableStateOf(Offset.Zero) }
    val anims = remember {
        mutableMapOf<String, Animatable<Offset, AnimationVector2D>>() }
    val tileWinY = remember { mutableStateMapOf<String, Float>() }

    val cellW = (gridW - gapPx) / 2f
    val pitchX = cellW + gapPx
    val pitchY = tileHPx + gapPx

    Column {
        if (tileHPx > 0f) {
            val rows = (visibleKeys.size + 1) / 2
            Box(Modifier.fillMaxWidth()
                .height(with(density) {
                    (rows * pitchY - gapPx).coerceAtLeast(0f).toDp() })
                .onSizeChanged { gridW = it.width.toFloat() }) {
                visibleKeys.forEachIndexed { i, key ->
                    val spec = byKey[key] ?: return@forEachIndexed
                    val s = Offset((i % 2) * pitchX, (i / 2) * pitchY)
                    val anim = anims.getOrPut(key) {
                        Animatable(s, Offset.VectorConverter) }
                    LaunchedEffect(s, dragKey == key, ambient) {
                        if (dragKey != key) {
                            if (ambient) anim.animateTo(s,
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium))
                            else anim.snapTo(s)
                        }
                    }
                    Box(
                        Modifier
                            .zIndex(if (dragKey == key) 1f else 0f)
                            .graphicsLayer {
                                translationX = anim.value.x
                                translationY = anim.value.y
                                if (dragKey == key) {
                                    scaleX = 1.04f; scaleY = 1.04f
                                }
                            }
                            .jiggle(true, key.hashCode())
                            .size(with(density) { cellW.toDp() },
                                  with(density) { tileHPx.toDp() })
                            .onGloballyPositioned {
                                tileWinY[key] = it.positionInWindow().y }
                            .pointerInput(key) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragKey = key
                                        val vi = visNow.value.indexOf(key)
                                        dragStartSlot = Offset(
                                            (vi % 2) * pitchX,
                                            (vi / 2) * pitchY)
                                        dragAccum = Offset.Zero
                                        haptics.performHapticFeedback(
                                            HapticFeedbackType.LongPress)
                                    },
                                    onDrag = { change, d ->
                                        if (dragKey != key)
                                            return@detectDragGesturesAfterLongPress
                                        change.consume()
                                        dragAccum += d
                                        scope.launch {
                                            anim.snapTo(
                                                dragStartSlot + dragAccum) }
                                        val cx = dragStartSlot.x +
                                            dragAccum.x + cellW / 2f
                                        val cy = dragStartSlot.y +
                                            dragAccum.y + tileHPx / 2f
                                        val col = (cx / pitchX)
                                            .roundToInt().coerceIn(0, 1)
                                        val rowI = (cy / pitchY)
                                            .roundToInt().coerceAtLeast(0)
                                        val vis = visNow.value
                                        val j = (rowI * 2 + col)
                                            .coerceIn(0, vis.size - 1)
                                        val cur = vis.indexOf(key)
                                        if (cur >= 0 && j != cur) {
                                            // hidden tiles keep their slot in
                                            // the stored order — insert the
                                            // moved key ahead of the tile
                                            // that now follows it
                                            val full = statOrder
                                                .toMutableList()
                                            full.remove(key)
                                            val anchor = vis.toMutableList()
                                                .apply { remove(key) }
                                                .getOrNull(j)
                                            val pos = anchor?.let {
                                                full.indexOf(it)
                                                    .coerceAtLeast(0) }
                                                ?: full.size
                                            full.add(pos, key)
                                            statOrder = full
                                            repo.forecastStatOrder = full
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType
                                                    .TextHandleMove)
                                        }
                                        scope.launch {
                                            onEdgeScroll(
                                                (tileWinY[key] ?: 0f) +
                                                    change.position.y) }
                                    },
                                    onDragEnd = { dragKey = null },
                                    onDragCancel = { dragKey = null })
                            }
                    ) {
                        spec.content(Modifier.fillMaxSize())
                        ModuleMinusBadge(
                            onRemove = {
                                val nh = statsHidden + key
                                statsHidden = nh
                                repo.forecastStatsHidden = nh
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.LongPress)
                            },
                            modifier = Modifier.align(Alignment.TopStart)
                                .offset((-5).dp, (-5).dp))
                    }
                }
            }
        }
        HiddenModulesRow("Hidden tiles",
            hiddenKeys.map { it to (byKey[it]?.title ?: it) },
            onRestore = { k ->
                val nh = statsHidden - k
                statsHidden = nh
                repo.forecastStatsHidden = nh
            })
    }
}

private fun speedLabel(kmh: Double, units: String, windUnit: String) =
    Format.windSpeed(kmh, units, windUnit)

private fun windLabel(kmh: Double, dir: Double?, units: String, windUnit: String): String {
    val s = speedLabel(kmh, units, windUnit)
    return if (dir == null) s else "$s ${compass(dir)}"
}

private fun waveLabel(m: Double, dir: Double?, units: String): String {
    val s = if (units == "ft") "${(m * 3.28084).roundToInt()} ft" else "%.1f m".format(m)
    return if (dir == null) s else "$s ${compass(dir)}"
}

private fun compass(deg: Double): String = Format.compass16(deg)

/** EPA exposure bands. */
private fun uvBand(uv: Double) = when {
    uv < 3 -> "Low"
    uv < 6 -> "Moderate"
    uv < 8 -> "High"
    uv < 11 -> "Very high"
    else -> "Extreme"
}

/** US AQI health bands (0–500 scale). */
private fun aqiBand(aqi: Double) = when {
    aqi <= 50 -> "Good"
    aqi <= 100 -> "Moderate"
    aqi <= 150 -> "Sensitive groups"
    aqi <= 200 -> "Unhealthy"
    aqi <= 300 -> "Very unhealthy"
    else -> "Hazardous"
}

private fun visibilityBand(m: Double) = when {
    m >= 20_000 -> "Crystal clear"
    m >= 10_000 -> "Clear"
    m >= 4_000 -> "Hazy"
    else -> "Poor"
}

/** Temperature ramp for map labels — same cool→warm ramp as the Wonder Map. */
private fun tempTint(c: Double): Color = when {
    c <= 0 -> Color(0xFF5E9CF5)
    c <= 10 -> Color(0xFF43C6DB)
    c <= 18 -> Color(0xFF4CC38A)
    c <= 26 -> Color(0xFFF5B84C)
    c <= 33 -> Color(0xFFF0734F)
    else -> Color(0xFFE5484D)
}

/** UV index bands → label tint (green/yellow/orange/red/violet). */
private fun uvTint(uv: Double): Color = when {
    uv < 3 -> Color(0xFF4CC38A)
    uv < 6 -> Color(0xFFF5B84C)
    uv < 8 -> Color(0xFFF0734F)
    uv < 11 -> Color(0xFFE5484D)
    else -> Color(0xFFB48AE0)
}

/** EPA AQI bands → label tint. */
private fun aqiTint(aqi: Double): Color = when {
    aqi <= 50 -> Color(0xFF4CC38A)
    aqi <= 100 -> Color(0xFFF5D84C)
    aqi <= 150 -> Color(0xFFF0734F)
    aqi <= 200 -> Color(0xFFE5484D)
    aqi <= 300 -> Color(0xFFB48AE0)
    else -> Color(0xFF8B4A5A)
}

// ------------------------------------------------------------------ hourly

/** Per-activity pictogram for the Go Score cells — a fixed map so every
 *  published activity id resolves to a real Material glyph. */
private fun goScoreIcon(key: String) = when (key) {
    "surf" -> Icons.Outlined.Surfing
    "swim" -> Icons.Outlined.Pool
    "snorkel" -> Icons.Outlined.ScubaDiving
    "kitesurf" -> Icons.Outlined.Kitesurfing
    "paddle" -> Icons.Outlined.Kayaking
    "boating" -> Icons.Outlined.DirectionsBoat
    "fishing" -> Icons.Outlined.SetMeal
    "tidepool" -> Icons.Outlined.BubbleChart
    "beachcomb" -> Icons.Outlined.TravelExplore
    "fossil" -> Icons.Outlined.Terrain
    "birds" -> Icons.Outlined.EmojiNature
    "photo" -> Icons.Outlined.PhotoCamera
    "run" -> Icons.Outlined.DirectionsRun
    "games" -> Icons.Outlined.SportsVolleyball
    "kitefly" -> Icons.Outlined.Toys
    "sand" -> Icons.Outlined.Castle
    "sunbathe" -> Icons.Outlined.BeachAccess
    "picnic" -> Icons.Outlined.OutdoorGrill
    "cleanup" -> Icons.Outlined.DeleteSweep
    "bonfire" -> Icons.Outlined.LocalFireDepartment
    "stargaze" -> Icons.Outlined.NightsStay
    else -> Icons.Outlined.DirectionsWalk     // "walk" + any future id
}

/** Go Score — per-activity 0–100 verdict with the top reason; grayed and
 *  flagged when part of the input (tides/marine) isn't available. */
@Composable
private fun GoScoreCard(
    data: TideData,
    report: com.nicetide.tides.data.WeatherReport?,
    offset: ZoneId,
    timeFormat: String,
) {
    val now = System.currentTimeMillis()
    val groups = com.nicetide.tides.data.GoScoreEngine.ACTIVITY_GROUPS
    val pager = androidx.compose.foundation.pager.rememberPagerState { groups.size }
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("GO SCORE",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 6.dp))
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager, modifier = Modifier.fillMaxWidth()) { page ->
                val (group, acts) = groups[page]
                Column {
                    Text(group.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.4f),
                        modifier = Modifier.padding(bottom = 6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        acts.forEach { (key, label) ->
                            val s = com.nicetide.tides.data.GoScoreEngine.score(
                                key, data, now, offset, report = report,
                                timeLabel = {
                                    Format.time(it, offset, timeFormat)
                                })
                            Column(
                                Modifier.weight(1f).padding(end = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val verdict = when {
                                    s.partial && s.score == 0 ->
                                        MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = 0.35f)
                                    s.score >= 70 -> MaterialTheme.colorScheme.primary
                                    s.score >= 45 -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.error
                                }
                                // the glyph rides the verdict colour so the
                                // badge reads as one unit; the label text
                                // already names it for screen readers
                                Icon(
                                    goScoreIcon(key),
                                    contentDescription = null,
                                    tint = verdict,
                                    modifier = Modifier.size(19.dp)
                                        .padding(bottom = 2.dp),
                                )
                                Text(label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = 0.55f),
                                    maxLines = 1)
                                Text(
                                    if (s.partial && s.score == 0) "—"
                                    else "${s.score}",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = verdict,
                                )
                                Text(
                                    if (s.partial)
                                        (s.reasons.firstOrNull() ?: "") + " ·" else
                                        s.reasons.firstOrNull() ?: "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = 0.45f),
                                    maxLines = 2,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.height(30.dp),
                                )
                            }
                        }
                        // last page may be short — keep cells left-aligned
                        repeat(4 - acts.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(groups.size) { i ->
                    val on = pager.currentPage == i
                    Box(
                        Modifier
                            .padding(horizontal = 2.5.dp)
                            .size(if (on) 5.dp else 4.dp)
                            .background(
                                MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (on) 0.7f else 0.25f),
                                CircleShape))
                }
            }
        }
    }
}

/** 8-day marine outlook — swell height bars with period/direction per day;
 *  absent where the marine model has no coverage (inland spots). */
@Composable
private fun MarineOutlook(
    days: List<com.nicetide.tides.data.MarineDay>,
    units: String, dateFormat: String,
) {
    val maxSwell = days.mapNotNull { it.swellHeightMaxM }.maxOrNull() ?: 1.0
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("MARINE OUTLOOK",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(bottom = 6.dp))
            days.take(8).forEachIndexed { i, d ->
                val date = runCatching { LocalDate.parse(d.date) }
                    .getOrNull() ?: return@forEachIndexed
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (i) {
                            0 -> "Today"
                            1 -> "Tomorrow"
                            else -> Format.dayDate(date, dateFormat)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(92.dp))
                    val frac = ((d.swellHeightMaxM ?: 0.0) /
                        maxSwell.coerceAtLeast(0.1)).toFloat().coerceIn(0f, 1f)
                    Box(Modifier.weight(1f).height(8.dp)
                        .background(
                            MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.10f),
                            RoundedCornerShape(4.dp))) {
                        Box(Modifier.fillMaxHeight()
                            .fillMaxWidth(frac)
                            .background(MaterialTheme.colorScheme.primary,
                                RoundedCornerShape(4.dp)))
                    }
                    Text(
                        buildString {
                            d.swellHeightMaxM?.let {
                                append(Format.heightWithUnit(it, units)) }
                            d.swellPeriodMaxS?.takeIf { it > 0 }?.let {
                                append(" · ${it.toInt()}s") }
                            d.swellDirDeg?.let {
                                append(" ${Format.compass16(it)}") }
                        }.ifBlank { "—" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.8f),
                        modifier = Modifier.padding(start = 10.dp)
                            .width(118.dp))
                }
            }
        }
    }
}

@Composable
private fun HourlyStrip(
    report: WeatherReport?, units: String, windUnit: String,
    timeFormat: String, offset: ZoneId,
) {
    val hours = report?.hourly?.filter { it.millis > System.currentTimeMillis() - 3600_000 }
        ?.take(16) ?: return
    val fmt = if (timeFormat == "24") DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h a", Locale.US)
    val sub = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(hours.size) { i ->
            val hr = hours[i]
            val isNow = i == 0
            Surface(
                color = if (isNow) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    else glassColor(),
                border = if (isNow)
                    androidx.compose.foundation.BorderStroke(1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    else glassBorder(),
                shape = RoundedCornerShape(10.dp)) {
                Column(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (isNow) "Now"
                        else Instant.ofEpochMilli(hr.millis).atZone(offset).format(fmt),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isNow) MaterialTheme.colorScheme.primary else dim,
                        fontWeight = if (isNow) FontWeight.SemiBold else FontWeight.Normal)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hr.windDirDeg != null) {
                            Icon(Icons.Outlined.ArrowUpward, null,
                                tint = sub,
                                modifier = Modifier.width(13.dp).height(13.dp)
                                    .rotate(hr.windDirDeg.toFloat() + 180f))
                        }
                        Text(hr.windKmh?.let {
                            speedLabel(it, units, windUnit) +
                                (hr.windDirDeg?.let {
                                    " " + Format.compass16(it) } ?: "")
                        } ?: "—",
                            style = MaterialTheme.typography.labelMedium, color = sub)
                    }
                    Text(hr.waveHeightM?.let {
                        "Waves " + (if (units == "ft")
                            "${(it * 3.28084).roundToInt()} ft"
                        else "%.1f m".format(it))
                    } ?: "—", style = MaterialTheme.typography.labelSmall, color = dim)
                }
            }
        }
    }
}
