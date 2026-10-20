package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nicetide.tides.data.MapTiles
import com.nicetide.tides.data.NoaaCoOps
import androidx.compose.foundation.clickable
import kotlin.math.floor
import kotlinx.coroutines.launch

/**
 * Station Atlas — every NOAA CO-OPS prediction station (~3,500) as dots on
 * a pannable OSM map. Tap a dot for its details; "Save place" turns it
 * into a TideLocation whose stored coords resolve through the normal
 * CO-OPS/Slackwater fetch path (slug "noaa-<id>" skips the web scrape).
 */
@Composable
fun AtlasScreen(
    stations: List<NoaaCoOps.Station>?,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    startLat: Double,
    startLon: Double,
    /** Current location — shows distance on the preview card. */
    homeLat: Double? = null,
    homeLon: Double? = null,
    distUnit: String = "auto",
    onSave: (NoaaCoOps.Station) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface) {
            var zInt by remember { mutableIntStateOf(4) }
            var cx by remember {
                mutableFloatStateOf(MapTiles.lonToX(startLon, zInt).toFloat()) }
            var cy by remember {
                mutableFloatStateOf(MapTiles.latToY(startLat, zInt).toFloat()) }
            val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
            var tileTick by remember { mutableIntStateOf(0) }
            var canvasSize by remember { mutableStateOf(IntSize(0, 0)) }
            val scope = rememberCoroutineScope()
            var selected by remember { mutableStateOf<NoaaCoOps.Station?>(null) }
            // (screenX, screenY, station) — refilled every draw, read by tap
            val hits = remember {
                mutableListOf<Triple<Float, Float, NoaaCoOps.Station>>() }
            val density = LocalDensity.current

            fun zoomBy(dz: Int) {
                val nz = (zInt + dz).coerceIn(3, 12)
                if (nz == zInt) return
                val f = if (nz > zInt) 2f else 0.5f
                cx *= f; cy *= f; zInt = nz
                // re-clamp for the new zoom's viewport height
                val world = (1 shl zInt).toFloat()
                cy = MapTiles.clampViewportCenter(
                    cy, canvasSize.height / MapTiles.TILE.toFloat() / 2f, world)
            }

            Box(Modifier.fillMaxSize()) {
                val dotR = with(density) { 4.dp.toPx() }
                val selR = with(density) { 7.dp.toPx() }
                val hitR = with(density) { 22.dp.toPx() }
                val dot = MaterialTheme.colorScheme.primary
                val sel = MaterialTheme.colorScheme.tertiary
                val selList = stations
                Canvas(
                    Modifier.fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(zInt) {
                            detectDragGestures { _, drag ->
                                val ts = MapTiles.TILE.toFloat()
                                cx -= drag.x / ts
                                cy -= drag.y / ts
                                // keep the viewport inside the Mercator world
                                val world = (1 shl zInt).toFloat()
                                cy = MapTiles.clampViewportCenter(
                                    cy, size.height / ts / 2f, world)
                            }
                        }
                        .pointerInput(selList, zInt) {
                            detectTapGestures { off ->
                                var best: NoaaCoOps.Station? = null
                                var bestD = hitR * hitR
                                for ((hx, hy, s) in hits) {
                                    val dx = hx - off.x; val dy = hy - off.y
                                    val d = dx * dx + dy * dy
                                    if (d < bestD) { bestD = d; best = s }
                                }
                                if (best != null) {
                                    selected = best
                                    // recenter on the pick so the card and
                                    // dot read together
                                    cx = MapTiles.lonToX(best!!.lon, zInt)
                                        .toFloat()
                                    cy = MapTiles.latToY(best.lat, zInt)
                                        .toFloat()
                                } else selected = null
                            }
                        }
                ) {
                    @Suppress("UNUSED_EXPRESSION") tileTick
                    val w = size.width; val h = size.height
                    val ts = MapTiles.TILE.toFloat()
                    val t0x = floor(cx - w / 2 / ts).toInt()
                    val t0y = floor(cy - h / 2 / ts).toInt()
                    val t1x = floor(cx + w / 2 / ts).toInt()
                    val t1y = floor(cy + h / 2 / ts).toInt()
                    val maxT = (1 shl zInt) - 1
                    for (tx in t0x..t1x) for (ty in t0y..t1y) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, maxT + 1)
                        tiles["$zInt/$txw/$ty"]?.let { bmp ->
                            val px = (tx - cx) * ts + w / 2
                            val py = (ty - cy) * ts + h / 2
                            drawImage(bmp,
                                dstOffset = IntOffset(px.toInt(), py.toInt()),
                                dstSize = IntSize(ts.toInt(), ts.toInt()))
                        }
                    }
                    // station dots — culled to the viewport, no clustering
                    // needed at phone size (NOAA stations hug coastlines)
                    hits.clear()
                    selList?.forEach { s ->
                        val px = (MapTiles.lonToX(s.lon, zInt).toFloat()
                            - cx) * ts + w / 2
                        val py = (MapTiles.latToY(s.lat, zInt).toFloat()
                            - cy) * ts + h / 2
                        if (px < -selR || px > w + selR ||
                            py < -selR || py > h + selR) return@forEach
                        val isSel = s === selected
                        val isRef = s.type == "R"
                        // NOAA classes: R = primary/reference harmonic
                        // stations (solid), S = subordinate offsets (hollow)
                        when {
                            isSel -> {
                                drawCircle(sel, selR, Offset(px, py))
                                drawCircle(Color.White, selR, Offset(px, py),
                                    style = Stroke(with(density) {
                                        2.dp.toPx() }))
                            }
                            isRef -> drawCircle(dot, dotR, Offset(px, py),
                                alpha = 0.85f)
                            else -> drawCircle(dot, dotR * 0.7f,
                                Offset(px, py), alpha = 0.75f,
                                style = Stroke(with(density) {
                                    1.3f.dp.toPx() }))
                        }
                        hits += Triple(px, py, s)
                    }
                }

                // tile fetches for the current viewport — same bounds the
                // draw loop derives from the real canvas (the old fixed ±3
                // window over-fetched on phones and under-fetched on tablets)
                LaunchedEffect(zInt, canvasSize, tileTick,
                    (cx * 8).toInt(), (cy * 8).toInt()) {
                    if (canvasSize.width <= 0 || canvasSize.height <= 0)
                        return@LaunchedEffect
                    val ts = MapTiles.TILE.toFloat()
                    val t0x = floor(cx - canvasSize.width / 2f / ts - 1).toInt()
                    val t0y = floor(cy - canvasSize.height / 2f / ts - 1).toInt()
                    val t1x = floor(cx + canvasSize.width / 2f / ts + 1).toInt()
                    val t1y = floor(cy + canvasSize.height / 2f / ts + 1).toInt()
                    val maxT = (1 shl zInt) - 1
                    val nT = maxT + 1
                    for (tx in t0x..t1x) for (ty in t0y..t1y) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, nT)
                        val k = "$zInt/$txw/$ty"
                        if (!tiles.containsKey(k)) {
                            launch {
                                tileLoader(MapTiles.osmUrl(zInt, txw, ty),
                                    "atlas_${zInt}_${txw}_$ty")
                                    ?.let { tiles[k] = it; tileTick++ }
                            }
                        }
                    }
                    if (tiles.size > 400) {
                        val keep = HashSet<String>()
                        for (tx in (t0x - 2)..(t1x + 2))
                            for (ty in (t0y - 2)..(t1y + 2)) {
                                if (ty < 0 || ty > maxT) continue
                                keep += "$zInt/${MapTiles.wrapTile(tx, nT)}/$ty"
                            }
                        (tiles.keys - keep).forEach { tiles.remove(it) }
                    }
                }

                // zoom controls + close
                Column(
                    Modifier.align(Alignment.TopEnd).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MapButton("+", "Zoom in") { zoomBy(1) }
                    MapButton("−", "Zoom out") { zoomBy(-1) }
                    MapButton("×", "Close map") { onDismiss() }
                }

                // "Nearest to you" — the 3 closest stations to the current
                // location with distance + class; tapping centers the pick
                val nearest = remember(selList, homeLat, homeLon) {
                    if (selList == null || homeLat == null ||
                        homeLon == null) emptyList()
                    else selList.map {
                        it to NoaaCoOps.distanceKm(
                            it.lat, it.lon, homeLat, homeLon)
                    }.sortedBy { it.second }.take(3)
                }
                if (nearest.isNotEmpty()) {
                    Column(
                        Modifier.align(Alignment.TopStart).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        nearest.forEach { (s, km) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface
                                    .copy(alpha = 0.85f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable {
                                    selected = s
                                    cx = MapTiles.lonToX(s.lon, zInt)
                                        .toFloat()
                                    cy = MapTiles.latToY(s.lat, zInt)
                                        .toFloat()
                                },
                            ) {
                                Text(
                                    "${s.name.substringBefore(",")} · " +
                                        (if (distUnit == "km")
                                            "%.0f km".format(km)
                                        else "%.0f mi".format(
                                            km * 0.621371)) + " · " +
                                        (if (s.type == "R") "primary"
                                         else "subordinate"),
                                    style = MaterialTheme.typography
                                        .labelSmall,
                                    modifier = Modifier.padding(
                                        horizontal = 10.dp,
                                        vertical = 6.dp))
                            }
                        }
                    }
                }

                if (stations == null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface
                            .copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.Center).padding(24.dp),
                    ) {
                        Text("Loading station index…",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(
                                horizontal = 20.dp, vertical = 12.dp))
                    }
                } else if (stations.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface
                            .copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.Center).padding(24.dp),
                    ) {
                        Text("Station index unavailable — check connection",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(
                                horizontal = 20.dp, vertical = 12.dp))
                    }
                }

                // preview card for the tapped station
                selected?.let { s ->
                    val dist = if (homeLat != null && homeLon != null)
                        NoaaCoOps.distanceKm(s.lat, s.lon, homeLat, homeLon)
                    else null
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                            .align(Alignment.BottomCenter).padding(16.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold)
                                Text(
                                    listOfNotNull(
                                        s.state?.takeIf { it.isNotBlank() },
                                        "NOAA #${s.id}",
                                        if (s.type == "R") "primary"
                                        else "subordinate",
                                        dist?.let {
                                            val u = if (distUnit == "km")
                                                "%.0f km".format(it)
                                            else "%.0f mi".format(it * 0.621371)
                                            "$u away"
                                        },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            Button(onClick = { onSave(s) }) {
                                Icon(Icons.Outlined.Add, null,
                                    Modifier.size(18.dp))
                                Text("  Save place")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapButton(label: String, desc: String, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(10.dp),
        shadowElevation = 2.dp,
        onClick = onClick,
        modifier = Modifier.size(48.dp)
            .semantics { contentDescription = desc },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
