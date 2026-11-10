package com.nicetide.tides.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Landslide
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.MapTiles
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.Wunderground
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideSpace
import com.nicetide.tides.ui.theme.TideTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * "Wonder Map" — Weather Underground personal weather stations around the
 * current tide location. Markers are colored by measured temperature; a tap
 * opens a detail card with wind, pressure, rain, a 24 h sparkline, and
 * station age. Data: api.weather.com PWS endpoints (keyless via the
 * wunderground.com web-app key, overridable in Settings).
 */
@Composable
fun WonderMapScreen(
    data: TideData,
    units: String,
    windUnit: String = "auto",
    tempUnit: String = "auto",
    distUnit: String = "auto",
    pressureUnit: String = "auto",
    /** which obs field the markers show — "temp" | "wind" | "gust" | "humidity" */
    metric: String = "temp",
    onMetric: (String) -> Unit = {},
    timeFormat: String,
    offset: java.time.ZoneId,
    loadStations: suspend (Double, Double) -> List<Wunderground.PwsStation>,
    loadObs: suspend (String) -> Wunderground.PwsObs?,
    loadHistory: suspend (String) -> List<Wunderground.PwsObs>,
    /** (stationId, yyyyMMdd) → daily summary + that day's hourly rows */
    loadDayHistory: suspend (String, String) ->
        Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>> =
        { _, _ -> null to emptyList() },
    /** (stationId, startYmd, endYmd) → per-day aggregates for the range */
    loadDailyRange: suspend (String, String, String) ->
        List<Wunderground.PwsDay> = { _, _, _ -> emptyList() },
    tileLoader: suspend (String, String) -> ImageBitmap?,
    /** Open-Meteo conditions — the strip only reads AQI/PM2.5 (the repo
     *  caches the report Forecast already fetched, so this is cheap) */
    loadWeather: suspend (Double, Double) ->
        com.nicetide.tides.data.WeatherReport? = { _, _ -> null },
    loadRadarPath: suspend () -> Pair<String, String>? = { null },
    /** USGS last-7-days feed — recent quakes belong here, not on a
     *  forecast tab: they're events, not predictions */
    loadQuakes: suspend (Double, Double) ->
        List<com.nicetide.tides.data.Quake> = { _, _ -> emptyList() },
) {
    val lat = data.latitude
    val lon = data.longitude
    if (lat == null || lon == null) {
        WonderEmpty("No coordinates for this station — pick a mapped location")
        return
    }
    val density = LocalDensity.current

    // ---- data: stations, then each station's current obs in parallel ----
    val stations by produceState<List<Wunderground.PwsStation>?>(null, lat, lon) {
        value = loadStations(lat, lon)
    }
    // live-observation strip data — repo-cached report for AQI, USGS for
    // the week's quakes
    val report by produceState<com.nicetide.tides.data.WeatherReport?>(
        null, lat, lon) {
        value = loadWeather(lat, lon)
    }
    val quakes by produceState<List<com.nicetide.tides.data.Quake>>(
        emptyList(), lat, lon) {
        value = loadQuakes(lat, lon)
    }
    var quakeMap by remember { mutableStateOf(false) }
    var quakeDetail by remember {
        mutableStateOf<com.nicetide.tides.data.Quake?>(null) }
    val obsMap = remember { mutableStateMapOf<String, Wunderground.PwsObs>() }
    // arrival clock per station so fresh markers fade in instead of popping
    val obsArrived = remember { mutableStateMapOf<String, Long>() }
    var obsLoaded by remember { mutableStateOf(false) }
    var obsTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(stations) {
        val list = stations ?: return@LaunchedEffect
        obsLoaded = false
        coroutineScope {
            list.map { st ->
                async(Dispatchers.IO) {
                    loadObs(st.id)?.let {
                        obsMap[st.id] = it
                        obsArrived[st.id] =
                            android.os.SystemClock.uptimeMillis()
                    }
                }
            }.awaitAll()
        }
        obsLoaded = true
    }
    // keep ticking while any marker is still inside its ~420ms fade-in —
    // the loop exits as soon as the youngest arrival ages out
    LaunchedEffect(obsMap.size) {
        while (obsArrived.values.any {
            android.os.SystemClock.uptimeMillis() - it < 480 }) {
            androidx.compose.runtime.withFrameNanos { }
            obsTick++
        }
    }

    // per-station (value, label) for the displayed metric — computed once
    // per obs/metric change so the draw loop stays allocation-free. WU
    // flags every station + reading with qcStatus (1 = passing) and a
    // lone sensor reporting -33° next to nine stations at 27° is junk,
    // not weather — the median check drops those outliers.
    val metricFields = remember(obsMap.size, stations, metric, units,
        windUnit, tempUnit) {
        val qcOk = (stations ?: emptyList())
            .filter { it.qcStatus == -1 || it.qcStatus == 1 }
            .mapTo(mutableSetOf()) { it.id }
        val temps = obsMap.values.mapNotNull { o ->
            o.tempC?.takeIf { it in -45.0..55.0 && o.stationId in qcOk }
        }.sorted()
        val median = temps.takeIf { it.size >= 4 }?.let { it[it.size / 2] }
        obsMap.mapValues { (id, o) ->
            if (id !in qcOk || (o.qcStatus != -1 && o.qcStatus != 1)) null
            else pwsMetricField(o, metric, units, windUnit, tempUnit, median)
        }
    }

    // dead markers — stations with no usable reading draw as gray dots,
    // which reads as noise; the colored (temp-bearing) ones are the map.
    // The filter button under the zoom controls brings the dead ones back.
    // Everything shows until obs finish so the map isn't empty while the
    // network round-trips.
    var showEmpty by remember { mutableStateOf(false) }
    val visibleStations = remember(stations, obsMap.size, obsLoaded,
        showEmpty, metricFields) {
        val list = stations ?: emptyList()
        if (!obsLoaded || showEmpty) list
        else list.filter { metricFields[it.id] != null }
    }

    var zInt by remember { mutableIntStateOf(11) }
    var cx by remember(lat, lon) {
        mutableFloatStateOf(MapTiles.lonToX(lon, zInt).toFloat())
    }
    var cy by remember(lat, lon) {
        mutableFloatStateOf(MapTiles.latToY(lat, zInt).toFloat())
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var canvasSize by remember { mutableStateOf(IntSize(0, 0)) }
    var selectedId by remember { mutableStateOf<String?>(null) }

    fun zoomBy(dz: Int) {
        val nz = (zInt + dz).coerceIn(7, 15)
        if (nz == zInt) return
        val f = if (nz > zInt) 2f else 0.5f
        cx *= f; cy *= f; zInt = nz
        // re-clamp for the new zoom's viewport height
        val world = (1 shl zInt).toFloat()
        val ts = canvasSize.width / 3f * scale
        val vh = if (ts > 0f) canvasSize.height / ts else world
        cy = MapTiles.clampViewportCenter(cy, vh / 2f, world)
    }

    // one-time framing: stations + the tide pin usually sit in a tight
    // cluster — fit the viewport to them instead of showing a mostly-empty
    // default zoom
    var didFit by remember { mutableStateOf(false) }
    LaunchedEffect(stations) {
        val list = stations
        if (didFit || list.isNullOrEmpty()) return@LaunchedEffect
        didFit = true
        // outlier-safe framing: center on the tide pin and size the zoom
        // from the 85th-percentile station distance — a lone sensor far
        // from town can't drag the camera off the cluster
        val dists = list.map {
            kotlin.math.hypot(it.lat - lat, it.lon - lon)
        }.sorted()
        // median distance — a mountain sensor 30km out can't pull the
        // camera off the town cluster; a compact cluster still zooms in
        val radius = dists[dists.size / 2].coerceAtLeast(0.015)
        var z = 15
        while (z > 11) {
            val degWide = 3.2 * 360.0 / (1 shl z)
            if (radius * 2 <= degWide * 0.7) break
            z--
        }
        zInt = z; scale = 1f
        cx = MapTiles.lonToX(lon, z).toFloat()
        cy = MapTiles.latToY(lat, z).toFloat()
    }

    val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
    val tileAge = remember { mutableStateMapOf<String, Long>() }
    var tileTick by remember { mutableIntStateOf(0) }
    val ambient = motionEnabled()
    // station-pin sonar ring — ambient loops only (full motion + visible)
    val pinAmbient = ambientLoopsEnabled() && appForegrounded()
    val pinPulse by rememberInfiniteTransition(label = "pin").run {
        if (pinAmbient) animateFloat(0f, 1f,
            infiniteRepeatable(tween(2600), RepeatMode.Restart), label = "p")
        else remember { mutableStateOf(0f) }
    }
    LaunchedEffect(tiles.size, ambient) {
        if (!ambient) return@LaunchedEffect
        while (tileAge.values.any {
            android.os.SystemClock.uptimeMillis() - it < TideMotion.MORPH + 60 }) {
            androidx.compose.runtime.withFrameNanos { }
            tileTick++
        }
    }
    // fetch the tiles this viewport needs — the same tile-space bounds the
    // draw loop computes from the real canvas size. The old code guessed a
    // 4:3 window, so a tall map never fetched its top/bottom rows and the
    // sea underpaint bled through as blue edges.
    LaunchedEffect(zInt, canvasSize, (cx * 4).roundToInt(), (cy * 4).roundToInt()) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@LaunchedEffect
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
        }
        // bound the decoded-tile cache — endless panning would otherwise grow
        // it without limit (~256KB per bitmap). Viewport+2 rings stays;
        // evicted tiles reload from the disk cache on demand.
        if (tiles.size > 400) {
            val keep = HashSet<String>()
            for (tx in (x0 - 2)..(x1 + 2)) for (ty in (y0 - 2)..(y1 + 2)) {
                if (ty < 0 || ty > maxT) continue
                keep += "osm/$zInt/${MapTiles.wrapTile(tx, nT)}/$ty"
            }
            (tiles.keys - keep).forEach { tiles.remove(it); tileAge.remove(it) }
        }
    }

    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    // label placement order — the selected station always wins, then
    // nearest-to-viewport-center first so clustered labels declutter to
    // the stations you're actually looking at
    val drawOrder = remember(visibleStations, selectedId, cx, cy) {
        visibleStations.sortedWith(
            compareByDescending<Wunderground.PwsStation> {
                it.id == selectedId }.thenBy {
                val dx = MapTiles.lonToX(it.lon, zInt) - cx
                val dy = MapTiles.latToY(it.lat, zInt) - cy
                dx * dx + dy * dy })
    }
    val placedPills = remember { ArrayList<Rect>() }

    Column(Modifier.fillMaxSize()
        .padding(horizontal = TideSpace.ScreenEdge, vertical = 8.dp)) {
        // header line
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Live stations",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
            }
            Text(
                when (val s = stations) {
                    null -> "Finding neighborhood stations…"
                    else -> {
                        val live = if (obsLoaded)
                            visibleStations.size else s.size
                        if (obsLoaded && !showEmpty && live < s.size)
                            "$live live of ${s.size} stations near " +
                                data.locationName.substringBefore(",")
                        else "${s.size} personal stations near " +
                            data.locationName.substringBefore(",")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // metric picker — switches every marker's value + color ramp
            Row(Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, lbl) in listOf("temp" to "Temp", "wind" to "Wind",
                    "gust" to "Gusts", "humidity" to "Humidity")) {
                    LayerChip(lbl, metric == id) { onMetric(id) }
                }
            }
        }

        // live observations — things you can only measure, never forecast:
        // air quality right now and the week's earthquakes. The quake cell
        // deep-links to the epicenter map + USGS detail sheet
        val aqiNow = report?.usAqi
        val quakeNow = quakes.firstOrNull()
        if (aqiNow != null || quakes.isNotEmpty()) {
            Surface(
                color = glassColor(),
                shape = RoundedCornerShape(TideRadius.Pill),
                border = glassBorder(),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (aqiNow != null) {
                        Row(Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Air, null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "${aqiNow.roundToInt()} · " +
                                        aqiBand(aqiNow),
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme
                                        .onSurface)
                                Text(
                                    listOfNotNull("Air quality",
                                        report?.pm25UgM3?.let {
                                            "PM2.5 ${it.roundToInt()} µg/m³"
                                        }).joinToString(" · "),
                                    style = MaterialTheme.typography
                                        .labelSmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurface.copy(alpha = 0.6f))
                            }
                        }
                    }
                    if (quakes.isNotEmpty() && quakeNow != null) {
                        val h = (System.currentTimeMillis() -
                            quakeNow.timeMillis) / 3_600_000L
                        Row(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { quakeMap = true },
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Landslide, null,
                                tint = Color(0xFFF0734F),
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "M%.1f · %s".format(quakeNow.mag,
                                        when {
                                            h < 1 -> "<1h ago"
                                            h < 48 -> "${h}h ago"
                                            else -> "${h / 24}d ago"
                                        }),
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme
                                        .onSurface)
                                Text(
                                    quakeNow.place,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography
                                        .labelSmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurface.copy(alpha = 0.6f))
                            }
                        }
                    }
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp)),
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .semantics {
                        contentDescription = "Live weather station map, " +
                            "${visibleStations.size} stations shown"
                    }
                    .pointerInput(zInt) {
                            // one detector owns pan AND pinch — a separate
                            // drag detector loses the slop race to transform
                            // and the map feels frozen
                            detectTransformGestures { _, pan, zoom, _ ->
                                // same px-per-tile as the draw loop —
                                // dividing by scale instead makes pan
                                // overshoot the finger when zoomed in
                                val ts = size.width / 3f * scale
                                cx -= pan.x / ts
                                cy -= pan.y / ts
                                if (zoom != 1f) {
                                    scale = (scale * zoom).coerceIn(0.6f, 2.4f)
                                    while (scale > 1.4f && zInt < 15) {
                                        zInt += 1; cx *= 2f; cy *= 2f; scale /= 2f
                                    }
                                    while (scale < 0.7f && zInt > 7) {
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
                    .pointerInput(stations, obsMap.size, showEmpty) {
                        detectTapGestures { tap ->
                            val ts = size.width / 3f * scale
                            val hit = visibleStations.minByOrNull { st ->
                                val gx = size.width / 2f +
                                    ((MapTiles.lonToX(st.lon, zInt) - cx) * ts).toFloat()
                                val gy = size.height / 2f +
                                    ((MapTiles.latToY(st.lat, zInt) - cy) * ts).toFloat()
                                val dx = gx - tap.x; val dy = gy - tap.y
                                dx * dx + dy * dy
                            }
                            val rPx = 26.dp.toPx()
                            if (hit != null) {
                                val gx = size.width / 2f +
                                    ((MapTiles.lonToX(hit.lon, zInt) - cx) * ts).toFloat()
                                val gy = size.height / 2f +
                                    ((MapTiles.latToY(hit.lat, zInt) - cy) * ts).toFloat()
                                val dx = gx - tap.x; val dy = gy - tap.y
                                selectedId =
                                    if (dx * dx + dy * dy <= rPx * rPx) hit.id else null
                            } else selectedId = null
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val ts = w / 3f * scale
                val halfW = w / 2f / ts
                val halfH = h / 2f / ts
                val x0 = floor(cx - halfW).toInt()
                val x1 = floor(cx + halfW).toInt()
                val y0 = floor(cy - halfH).toInt()
                val y1 = floor(cy + halfH).toInt()
                val maxT = (1 shl zInt) - 1

                drawRect(Color(0xFF16324A))

                for (tx in x0..x1) for (ty in y0..y1) {
                    if (ty < 0 || ty > maxT) continue
                    val txw = MapTiles.wrapTile(tx, maxT + 1)
                    val dl = (w / 2f + (tx - cx) * ts).roundToInt()
                    val dt = (h / 2f + (ty - cy) * ts).roundToInt()
                    val dw = (w / 2f + (tx + 1 - cx) * ts).roundToInt() - dl
                    val dh = (h / 2f + (ty + 1 - cy) * ts).roundToInt() - dt
                    tiles["osm/$zInt/$txw/$ty"]?.let { bmp ->
                        @Suppress("UNUSED_EXPRESSION") tileTick
                        val age = tileAge["osm/$zInt/$txw/$ty"]
                            ?.let { android.os.SystemClock.uptimeMillis() - it }
                            ?: Long.MAX_VALUE
                        drawImage(bmp, dstOffset = IntOffset(dl, dt),
                            dstSize = IntSize(dw, dh),
                            alpha = (age / TideMotion.MORPH.toFloat())
                                .coerceIn(0f, 1f))
                    }
                }

                // PWS markers — metric-colored dot + white ring, value in a
                // dark glass pill floating above the dot. Pills declutter
                // (nearest-to-center wins) instead of overprinting; stale
                // stations dim, fresh ones fade in.
                @Suppress("UNUSED_EXPRESSION") obsTick
                val nowMs = System.currentTimeMillis()
                placedPills.clear()
                val pillFill = Color(0xC2142038)
                val pillShadow = Color(0x38000000)
                for (st in drawOrder) {
                    val gx = w / 2f +
                        ((MapTiles.lonToX(st.lon, zInt) - cx) * ts).toFloat()
                    val gy = h / 2f +
                        ((MapTiles.latToY(st.lat, zInt) - cy) * ts).toFloat()
                    if (gx < -40 || gx > w + 40 || gy < -40 || gy > h + 40) continue
                    val obs = obsMap[st.id]
                    val sel = st.id == selectedId
                    val field = metricFields[st.id]
                    val stale = obs != null &&
                        nowMs - obs.epochMillis > 7_200_000L
                    val fade = obsArrived[st.id]?.let {
                        ((android.os.SystemClock.uptimeMillis() - it) / 420f)
                            .coerceIn(0f, 1f) } ?: 1f
                    val mA = fade * (if (stale) 0.55f else 1f)
                    val base = field?.let { pwsMetricColor(metric, it.first) }
                        ?: Color(0xFF8EA6BC)
                    val rOuter = with(density) { (if (sel) 17 else 13).dp.toPx() }
                    val rInner = with(density) { (if (sel) 13 else 10).dp.toPx() }
                    drawCircle(Color.White.copy(alpha = 0.95f * mA), rOuter,
                        Offset(gx, gy))
                    drawCircle(base.copy(alpha = mA), rInner, Offset(gx, gy))
                    field?.let { (_, txt) ->
                        labelPaint.textSize = with(density) { 11.sp.toPx() }
                        labelPaint.color = Color(0xFFF2F7FA).toArgb()
                        val padX = with(density) { 7.dp.toPx() }
                        val pillH = with(density) { 18.dp.toPx() }
                        val halfPill = labelPaint.measureText(txt) / 2f + padX
                        val pcx = gx.coerceIn(halfPill + 2f, w - halfPill - 2f)
                        val pcy = gy - rOuter -
                            with(density) { 6.dp.toPx() } - pillH / 2f
                        val rect = Rect(pcx - halfPill, pcy - pillH / 2f,
                            pcx + halfPill, pcy + pillH / 2f)
                        if (!sel && placedPills.any { it.overlaps(rect) })
                            return@let
                        placedPills += rect
                        drawRoundRect(pillShadow,
                            topLeft = Offset(rect.left,
                                rect.top + 1.5f * density.density),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(pillH / 2f))
                        drawRoundRect(pillFill.copy(alpha = pillFill.alpha * mA),
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(pillH / 2f))
                        if (sel) drawRoundRect(accent.copy(alpha = mA),
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = CornerRadius(pillH / 2f),
                            style = Stroke(with(density) { 1.dp.toPx() }))
                        val fm = labelPaint.fontMetrics
                        labelPaint.alpha = (255 * mA).toInt()
                        drawContext.canvas.nativeCanvas.drawText(
                            txt, pcx, pcy - (fm.ascent + fm.descent) / 2f,
                            labelPaint)
                    }
                }

                // station pin — the tide location itself
                val sx = w / 2f + ((MapTiles.lonToX(lon, zInt) - cx) * ts).toFloat()
                val sy = h / 2f + ((MapTiles.latToY(lat, zInt) - cy) * ts).toFloat()
                if (sx in 0f..w && sy in 0f..h) {
                    // one slow sonar ring breathing out of the pin — the
                    // map's ambient cue, frozen with motion subtle/off
                    if (pinPulse > 0f) {
                        val pr = with(density) {
                            (5 + 18 * pinPulse).dp.toPx() }
                        drawCircle(Color(TideTokens.NOW)
                            .copy(alpha = 0.30f * (1f - pinPulse)),
                            pr, Offset(sx, sy))
                    }
                    drawCircle(Color(TideTokens.NOW).copy(alpha = 0.28f),
                        with(density) { 12.dp.toPx() }, Offset(sx, sy))
                    drawCircle(Color(TideTokens.NOW),
                        with(density) { 5.dp.toPx() }, Offset(sx, sy))
                }
            }

            // zoom buttons
            Column(
                Modifier.align(Alignment.CenterEnd).padding(10.dp),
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
                Surface(
                    color = if (!showEmpty) MaterialTheme.colorScheme.primary
                        else glassColor(),
                    shape = RoundedCornerShape(10.dp), border = glassBorder()) {
                    IconButton(onClick = { showEmpty = !showEmpty },
                        modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.FilterList,
                            if (showEmpty)
                                "Hide stations with no current data"
                            else "Show all stations, even offline ones",
                            tint = if (!showEmpty)
                                MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            if (stations != null && stations!!.isEmpty()) {
                Surface(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp), border = glassBorder(),
                ) {
                    Text(
                        "No Weather Underground stations nearby",
                        Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // attribution — OSM terms require it on the map itself; sits
            // bottom-right under the detail card when one is open
            Surface(
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text("Weather Underground · Map © OSM",
                    Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = 0.85f))
            }

            // detail card for the tapped station
            val sel = selectedId
            if (sel != null) {
                val st = stations?.firstOrNull { it.id == sel }
                val obs = obsMap[sel]
                StationCard(
                    st, obs, units, windUnit, tempUnit, distUnit, pressureUnit,
                    timeFormat, offset,
                    loadHistory = loadHistory,
                    loadDayHistory = loadDayHistory,
                    loadDailyRange = loadDailyRange,
                    onClose = { selectedId = null },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp)
                        .fillMaxWidth(),
                )
            }
        }
    }

    // quake epicenter map — fits the week's events; marker taps open the
    // USGS detail sheet below
    if (quakeMap && quakes.isNotEmpty()) {
        FullMapDialog(
            lat = lat, lon = lon,
            report = report, tileLoader = tileLoader,
            loadRadarPath = loadRadarPath,
            initialLayers = setOf("quake"),
            units = units, windUnit = windUnit, tempUnit = tempUnit,
            distUnit = distUnit, pressureUnit = pressureUnit,
            timeFormat = timeFormat, offset = offset,
            quakes = quakes,
            onQuakeTap = { quakeDetail = it },
            onClose = { quakeMap = false },
        )
    }
    quakeDetail?.let { q ->
        QuakeSheet(q,
            com.nicetide.tides.data.WeatherAlerts.earthKm(
                lat, lon, q.lat, q.lon),
            units, distUnit, offset, timeFormat,
            others = quakes.filter { it.timeMillis != q.timeMillis },
            onSelectOther = { quakeDetail = it })
            { quakeDetail = null }
    }
}

@Composable
private fun WonderEmpty(msg: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(msg, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(32.dp))
    }
}

/** Bottom-anchored station detail — wind rose, metrics grid, 24 h
 *  sparkline, and a Wunderground-style history browser (day/hourly rows,
 *  week/month daily aggregates, per-month year rollup). */
@Composable
private fun StationCard(
    st: Wunderground.PwsStation?,
    obs: Wunderground.PwsObs?,
    units: String,
    windUnit: String,
    tempUnit: String,
    distUnit: String,
    pressureUnit: String,
    timeFormat: String,
    offset: java.time.ZoneId,
    loadHistory: suspend (String) -> List<Wunderground.PwsObs>,
    loadDayHistory: suspend (String, String) ->
        Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>> =
        { _, _ -> null to emptyList() },
    loadDailyRange: suspend (String, String, String) ->
        List<Wunderground.PwsDay> = { _, _, _ -> emptyList() },
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val history by produceState<List<Wunderground.PwsObs>?>(
        null, st?.id) {
        value = st?.let { runCatching { loadHistory(it.id) }.getOrNull() }
    }
    // history browser state — null mode shows the live Now view
    var histMode by remember { mutableStateOf<String?>(null) }
    var dayOffset by remember { mutableIntStateOf(0) }
    val today = java.time.LocalDate.now(offset)
    var yearShown by remember { mutableIntStateOf(today.year) }
    val ymd = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")

    val selDate = today.minusDays(dayOffset.toLong())
    val dayHist by produceState<
        Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>>?>(
        null, st?.id, histMode, dayOffset) {
        // clear first — a new date must never show the old day's rows
        // under a fresh header
        if (st != null && histMode == "day") value = null
        if (st != null && histMode == "day") {
            value = runCatching {
                loadDayHistory(st.id, selDate.format(ymd)) }.getOrNull()
        }
    }
    val rangeHist by produceState<List<Wunderground.PwsDay>?>(
        null, st?.id, histMode, yearShown) {
        if (st == null || histMode == null || histMode == "day")
            return@produceState
        value = null
        val (s, e) = when (histMode) {
            "week" -> today.minusDays(6) to today
            "month" -> today.minusDays(30) to today
            else -> java.time.LocalDate.of(yearShown, 1, 1) to
                java.time.LocalDate.of(yearShown, 12, 31)
                .let { if (it.isAfter(today)) today else it }
        }
        value = runCatching {
            loadDailyRange(st.id, s.format(ymd), e.format(ymd)) }.getOrNull()
    }

    Surface(
        modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(18.dp),
        border = glassBorder(),
        tonalElevation = 4.dp,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
                .heightIn(max = if (histMode == null) 340.dp else 560.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        st?.neighborhood ?: st?.id ?: "Station",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val meta = listOfNotNull(
                        st?.id,
                        st?.distanceKm?.let {
                            Format.distance(it, units, distUnit) + " away" },
                        obs?.epochMillis?.takeIf { it > 0 }?.let {
                            Format.relTime(it) })
                        .joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {
                    histMode = if (histMode == null) "day" else null
                }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.History,
                        if (histMode == null) "Show station history"
                            else "Show current observation",
                        tint = if (histMode != null)
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "Close",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (histMode != null) {
                // period chips + the browsable history tables
                Row(Modifier.padding(top = 2.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((id, lbl) in listOf("day" to "Day", "week" to "Week",
                        "month" to "Month", "year" to "Year")) {
                        LayerChip(lbl, histMode == id) {
                            histMode = id
                            dayOffset = 0
                        }
                    }
                }
                PwsHistory(histMode!!, selDate, yearShown, dayHist, rangeHist,
                    units, windUnit, tempUnit, distUnit, pressureUnit,
                    timeFormat, offset,
                    onDayStep = { dayOffset = (dayOffset + it).coerceAtLeast(0) },
                    onYearStep = { yearShown += it },
                    onJumpYear = {
                        dayOffset = java.time.temporal.ChronoUnit.DAYS
                            .between(today.minusYears(1), today).toInt()
                    })
            } else if (obs == null) {
                Text(
                    "Loading observation…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp))
            } else {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        obs.tempC?.let { Format.temp(it, units, tempUnit) } ?: "—",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(14.dp))
                    obs.windDirDeg?.let { dir ->
                        Icon(Icons.Outlined.North, "wind from ${dir.toInt()}°",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                                .graphicsLayer {
                                    rotationZ = dir.toFloat() + 180f })
                    }
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(obs.windKmh?.let {
                            Format.windSpeed(it, units, windUnit) +
                                (obs.windDirDeg?.let {
                                    " " + Format.compass16(it) } ?: "")
                        } ?: "—",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(obs.gustKmh?.let {
                            "gusts ${Format.windSpeed(it, units, windUnit)}" } ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(10.dp))
                val rows = listOfNotNull(
                    obs.humidity?.let { "Humidity" to "$it%" },
                    obs.dewptC?.let {
                        "Dew point" to Format.temp(it, units, tempUnit) },
                    obs.pressureHpa?.let {
                        "Pressure" to Format.pressure(it, units, pressureUnit) },
                    obs.precipTodayMm?.let {
                        "Rain today" to Format.precip(it, units) },
                    obs.uv?.let { "UV" to "%.0f".format(it) },
                    obs.solarWm2?.let { "Solar" to "%.0f W/m²".format(it) },
                )
                rows.chunked(3).forEach { chunk ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        for ((k, v) in chunk) {
                            Column(Modifier.weight(1f)) {
                                Text(k, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant)
                                Text(v, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium)
                            }
                        }
                        repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                val hist = history?.filter { it.tempC != null }
                if (!hist.isNullOrEmpty() && hist.size > 3) {
                    Spacer(Modifier.height(8.dp))
                    TempSparkline(hist, units, tempUnit,
                        Modifier.fillMaxWidth().height(64.dp))
                    Text("Past 24 h",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/** Tiny temperature sparkline over the station's last ~24 h of samples. */
@Composable
private fun TempSparkline(
    obs: List<Wunderground.PwsObs>,
    units: String, tempUnit: String,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val vals = obs.mapNotNull { it.tempC }
        if (vals.size < 2) return@Canvas
        val min = vals.min(); val max = vals.max()
        val span = (max - min).coerceAtLeast(0.5)
        val w = size.width; val h = size.height
        val pts = obs.mapNotNull { o ->
            o.tempC?.let { c ->
                Offset(
                    (o.epochMillis - obs.first().epochMillis).toFloat() /
                        (obs.last().epochMillis - obs.first().epochMillis)
                            .coerceAtLeast(1).toFloat() * w,
                    h - ((c - min) / span).toFloat() * h * 0.9f - h * 0.05f)
            }
        }
        val p = Path().apply {
            pts.forEachIndexed { i, pt ->
                if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
            }
        }
        val fillP = Path().apply {
            addPath(p); lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(fillP, fill.copy(alpha = 0.18f))
        drawPath(p, accent, style = Stroke(2.dp.toPx()))
    }
}

/**
 * Wunderground-style history browser — Day shows a day's hourly rows plus
 * the official hi/lo summary; Week/Month show daily aggregates; Year rolls
 * the year up per month with a pager for year-over-year comparison.
 */
@Composable
private fun PwsHistory(
    mode: String,
    selDate: java.time.LocalDate,
    yearShown: Int,
    dayHist: Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>>?,
    rangeHist: List<Wunderground.PwsDay>?,
    units: String, windUnit: String, tempUnit: String,
    distUnit: String, pressureUnit: String,
    timeFormat: String, offset: java.time.ZoneId,
    onDayStep: (Int) -> Unit,
    onYearStep: (Int) -> Unit,
    onJumpYear: () -> Unit,
) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val today = java.time.LocalDate.now(offset)
    val dateFmt = java.time.format.DateTimeFormatter.ofPattern(
        "EEE, MMM d yyyy", java.util.Locale.US)

    fun fmtT(c: Double?) = c?.let { Format.temp(it, units, tempUnit) } ?: "—"
    fun fmtW(kmh: Double?) =
        kmh?.let { Format.windSpeed(it, units, windUnit) } ?: "—"
    fun fmtRain(mm: Double?) = mm?.let { Format.precip(it, units) } ?: "—"
    fun hiLo(lo: Double?, hi: Double?, f: (Double) -> String): String =
        if (lo == null && hi == null) "—"
        else "${lo?.let(f) ?: "—"} / ${hi?.let(f) ?: "—"}"

    when (mode) {
        // ---------------------------------------------------------- day
        "day" -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onDayStep(1) },
                    modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ChevronLeft, "Previous day",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                Text(selDate.format(dateFmt) +
                    if (selDate == today) " (today)" else "",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f))
                Surface(
                    color = glassColor(), border = glassBorder(),
                    shape = RoundedCornerShape(TideRadius.Pill),
                    onClick = onJumpYear,
                ) {
                    Text("−1 yr", Modifier.padding(horizontal = 8.dp,
                        vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = dim)
                }
                IconButton(onClick = { onDayStep(-1) },
                    enabled = selDate.isBefore(today),
                    modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ChevronRight, "Next day",
                        tint = if (selDate.isBefore(today))
                            MaterialTheme.colorScheme.onSurface
                        else dim.copy(alpha = 0.4f))
                }
            }
            val (summary, hourly) = dayHist ?: (null to null)
            if (dayHist == null) {
                Text("Loading that day…", style = MaterialTheme.typography.bodySmall,
                    color = dim, modifier = Modifier.padding(vertical = 12.dp))
            } else if (summary == null && hourly.isNullOrEmpty()) {
                Text("No records for this day — the station may have been " +
                    "offline or newer than the date",
                    style = MaterialTheme.typography.bodySmall,
                    color = dim, modifier = Modifier.padding(vertical = 12.dp))
            } else {
                // official daily summary; fall back to deriving hi/lo from
                // the hourly aggregate rows when the day row is absent
                val s = summary ?: hourly?.let { rows ->
                    Wunderground.PwsDay(
                        epochMillis = rows.lastOrNull()?.epochMillis ?: 0,
                        dateLocal = selDate.toString(),
                        tempHighC = rows.mapNotNull { it.tempHighC }.maxOrNull(),
                        tempLowC = rows.mapNotNull { it.tempLowC }.minOrNull(),
                        humidityHigh = rows.mapNotNull { it.humidityHigh }
                            .maxOrNull(),
                        humidityLow = rows.mapNotNull { it.humidityLow }
                            .minOrNull(),
                        windHighKmh = rows.mapNotNull { it.windHighKmh }
                            .maxOrNull(),
                        gustHighKmh = rows.mapNotNull { it.gustHighKmh }
                            .maxOrNull(),
                        dewptHighC = rows.mapNotNull { it.dewptHighC }
                            .maxOrNull(),
                        dewptLowC = rows.mapNotNull { it.dewptLowC }
                            .minOrNull(),
                        pressureMaxHpa = rows.mapNotNull { it.pressureMaxHpa }
                            .maxOrNull(),
                        pressureMinHpa = rows.mapNotNull { it.pressureMinHpa }
                            .minOrNull(),
                        precipTotalMm = rows.mapNotNull { it.precipTotalMm }
                            .sum().takeIf { rows.any { r -> r.precipTotalMm != null } },
                        solarHighWm2 = rows.mapNotNull { it.solarHighWm2 }
                            .maxOrNull(),
                        uvHigh = rows.mapNotNull { it.uvHigh }.maxOrNull(),
                    )
                }
                if (s != null) {
                    val cells = listOf(
                        "Temp" to hiLo(s.tempLowC, s.tempHighC) { fmtT(it) },
                        "Humidity" to hiLo(s.humidityLow?.toDouble(),
                            s.humidityHigh?.toDouble()) { "${it.toInt()}%" },
                        "Wind" to
                            (if (s.windAvgKmh == null && s.windHighKmh == null) "—"
                            else "avg ${fmtW(s.windAvgKmh)} · high ${fmtW(s.windHighKmh)}"),
                        "Gust" to fmtW(s.gustHighKmh),
                        "Dew pt" to hiLo(s.dewptLowC, s.dewptHighC) { fmtT(it) },
                        "Pressure" to hiLo(s.pressureMinHpa, s.pressureMaxHpa) {
                            Format.pressure(it, units, pressureUnit) },
                        "Solar peak" to
                            (s.solarHighWm2?.let { "%.0f W/m²".format(it) } ?: "—"),
                        "UV max" to (s.uvHigh?.let { "%.0f".format(it) } ?: "—"),
                        "Rain" to fmtRain(s.precipTotalMm),
                    )
                    Spacer(Modifier.height(6.dp))
                    cells.chunked(3).forEach { chunk ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            for ((k, v) in chunk) {
                                Column(Modifier.weight(1f)) {
                                    Text(k, style = MaterialTheme.typography
                                        .labelSmall, color = dim)
                                    Text(v, style = MaterialTheme.typography
                                        .bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1)
                                }
                            }
                            repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (!hourly.isNullOrEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("HOURLY", style = MaterialTheme.typography.labelSmall,
                        color = dim)
                    for (h in hourly) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                h.hourLocal?.let {
                                    java.time.LocalTime.of(it % 24, 0).format(
                                        java.time.format.DateTimeFormatter
                                            .ofPattern(if (timeFormat == "24")
                                                "HH:mm" else "h a",
                                                java.util.Locale.US))
                                        .lowercase(java.util.Locale.US)
                                } ?: "—",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(52.dp))
                            Text(fmtT(h.tempAvgC),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(46.dp))
                            Text(fmtW(h.windAvgKmh),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f))
                            Text(fmtRain(h.precipTotalMm),
                                style = MaterialTheme.typography.labelMedium,
                                color = dim)
                        }
                    }
                }
            }
        }
        // ------------------------------------------------- week / month
        "week", "month" -> {
            Text(if (mode == "week") "Last 7 days" else "Last 31 days",
                style = MaterialTheme.typography.labelSmall, color = dim)
            val rows = rangeHist
            when {
                rows == null -> Text("Loading history…",
                    style = MaterialTheme.typography.bodySmall, color = dim,
                    modifier = Modifier.padding(vertical = 12.dp))
                rows.isEmpty() -> Text(
                    "No records — the station may not have history for " +
                        "this period",
                    style = MaterialTheme.typography.bodySmall, color = dim,
                    modifier = Modifier.padding(vertical = 12.dp))
                else -> {
                    // period extremes — honest roll-up of the daily rows
                    Text(
                        buildList {
                            rows.mapNotNull { it.tempHighC }.maxOrNull()?.let {
                                add("high ${fmtT(it)}") }
                            rows.mapNotNull { it.tempLowC }.minOrNull()?.let {
                                add("low ${fmtT(it)}") }
                            rows.mapNotNull { it.precipTotalMm }.sum()
                                .takeIf { rows.any { r -> r.precipTotalMm != null } }
                                ?.let { add("rain ${fmtRain(it)}") }
                            add("${rows.size} day" +
                                (if (rows.size == 1) "" else "s") + " recorded")
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = dim, modifier = Modifier.padding(vertical = 6.dp))
                    for (d in rows) {
                        val date = runCatching {
                            java.time.LocalDate.parse(d.dateLocal) }.getOrNull()
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Column(Modifier.width(96.dp)) {
                                Text(
                                    date?.format(java.time.format
                                        .DateTimeFormatter.ofPattern(
                                            "EEE MMM d", java.util.Locale.US))
                                        ?: d.dateLocal,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (date == today)
                                        FontWeight.Bold else FontWeight.Normal)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(hiLo(d.tempLowC, d.tempHighC) { fmtT(it) },
                                    style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "wind ${fmtW(d.windHighKmh)} · " +
                                        "gust ${fmtW(d.gustHighKmh)} · " +
                                        "rain ${fmtRain(d.precipTotalMm)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dim)
                            }
                        }
                    }
                }
            }
        }
        // ------------------------------------------------------------ year
        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onYearStep(-1) },
                    modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ChevronLeft, "Previous year",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                Text("$yearShown", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { onYearStep(1) },
                    enabled = yearShown < today.year,
                    modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ChevronRight, "Next year",
                        tint = if (yearShown < today.year)
                            MaterialTheme.colorScheme.onSurface
                        else dim.copy(alpha = 0.4f))
                }
            }
            val rows = rangeHist
            when {
                rows == null -> Text("Loading the year — a dozen station " +
                    "calls, a few seconds…",
                    style = MaterialTheme.typography.bodySmall, color = dim,
                    modifier = Modifier.padding(vertical = 12.dp))
                rows.isEmpty() -> Text("No records for $yearShown",
                    style = MaterialTheme.typography.bodySmall, color = dim,
                    modifier = Modifier.padding(vertical = 12.dp))
                else -> {
                    val byMonth = rows.groupBy {
                        it.dateLocal.substringBeforeLast('-')
                            .substringAfterLast('-').toIntOrNull() ?: 0 }
                        .toSortedMap()
                    Text("${rows.size} days recorded",
                        style = MaterialTheme.typography.labelSmall, color = dim,
                        modifier = Modifier.padding(vertical = 4.dp))
                    for ((m, days) in byMonth) {
                        val name = java.time.Month.of(m).name.lowercase()
                            .replaceFirstChar { it.titlecase() }
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Column(Modifier.width(96.dp)) {
                                Text(name,
                                    style = MaterialTheme.typography.labelLarge)
                                Text("${days.size}d",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dim)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    hiLo(days.mapNotNull { it.tempLowC }
                                        .minOrNull(),
                                        days.mapNotNull { it.tempHighC }
                                            .maxOrNull()) { fmtT(it) },
                                    style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "gust ${fmtW(days.mapNotNull {
                                        it.gustHighKmh }.maxOrNull())} · rain " +
                                        fmtRain(days.mapNotNull {
                                            it.precipTotalMm }.sum()
                                                .takeIf { days.any {
                                                    r -> r.precipTotalMm != null }}),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dim)
                            }
                        }
                    }
                }
            }
        }
    }
}



/** (numeric value, display label) for the Live map's active metric — or
 *  null when the station's reading for it is missing or implausible.
 *  Clamps only decide whether a marker shows a value; the detail card
 *  still displays the raw observation. */
private fun pwsMetricField(
    o: Wunderground.PwsObs, metric: String,
    units: String, windUnit: String, tempUnit: String,
    tempMedian: Double? = null,
): Pair<Double, String>? = when (metric) {
    "wind" -> o.windKmh?.takeIf { it in 0.0..150.0 }
        ?.let { it to Format.windSpeed(it, units, windUnit) }
    "gust" -> o.gustKmh?.takeIf { it in 0.0..200.0 }
        ?.let { it to Format.windSpeed(it, units, windUnit) }
    "humidity" -> o.humidity?.takeIf { it in 0..100 }
        ?.let { it.toDouble() to "$it%" }
    else -> o.tempC?.takeIf {
        it in -45.0..55.0 &&
            (tempMedian == null || abs(it - tempMedian) <= 30.0)
    }?.let { it to Format.temp(it, units, tempUnit) }
}

/** Marker fill for the active metric — temperature keeps its blue→red
 *  ramp; wind/gust ramp sky→violet as speed climbs; humidity runs
 *  dry-sand → saturated blue. */
private fun pwsMetricColor(metric: String, v: Double): Color = when (metric) {
    "wind" -> when {
        v < 10 -> Color(0xFF7FC8F8)
        v < 22 -> Color(0xFF5E9CF5)
        v < 40 -> Color(0xFF3E6FE0)
        else -> Color(0xFF7B4FE0)
    }
    "gust" -> when {
        v < 18 -> Color(0xFF7FC8F8)
        v < 30 -> Color(0xFF5E9CF5)
        v < 48 -> Color(0xFF3E6FE0)
        else -> Color(0xFF7B4FE0)
    }
    "humidity" -> when {
        v < 30 -> Color(0xFFE8C76A)
        v < 50 -> Color(0xFF8FD0A8)
        v < 70 -> Color(0xFF43C6DB)
        else -> Color(0xFF3E8FE0)
    }
    else -> when {
        v <= 0 -> Color(0xFF5E9CF5)
        v <= 10 -> Color(0xFF43C6DB)
        v <= 18 -> Color(0xFF4CC38A)
        v <= 26 -> Color(0xFFF5B84C)
        v <= 33 -> Color(0xFFF0734F)
        else -> Color(0xFFE5484D)
    }
}
