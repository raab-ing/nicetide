package com.nicetide.tides.data

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tan

/**
 * Web-Mercator slippy-map math + a small disk-cached tile loader. Tiles come
 * from OpenStreetMap (base) and RainViewer (radar overlay) — both free,
 * keyless; OSM policy wants a real User-Agent, which we send.
 */
object MapTiles {

    const val TILE = 256

    // fractional tile coords in Web-Mercator space at zoom z
    fun lonToX(lon: Double, z: Int): Double =
        (lon + 180.0) / 360.0 * (1 shl z)
    fun latToY(lat: Double, z: Int): Double {
        val r = lat * PI / 180.0
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl z)
    }
    fun xToLon(x: Double, z: Int): Double =
        x / (1 shl z) * 360.0 - 180.0
    fun yToLat(y: Double, z: Int): Double {
        val n = PI - 2.0 * PI * y / (1 shl z)
        return atan(0.5 * (exp(n) - exp(-n))) * 180.0 / PI
    }

    /** Tile index wrapped into [0, n) — the world repeats horizontally. */
    fun wrapTile(t: Int, n: Int): Int = ((t % n) + n) % n

    /**
     * Keep a viewport's center coordinate inside the world on the axis the
     * viewport doesn't span — scrolling past the Mercator edge shows the
     * sea underpaint as void. When the view is taller than the world
     * (zoomed far out) the center locks to the world midpoint instead.
     * [halfSpan] is the viewport's half-extent in tiles on this axis.
     */
    fun clampViewportCenter(c: Float, halfSpan: Float, world: Float): Float =
        if (halfSpan * 2f >= world) world / 2f
        else c.coerceIn(halfSpan, world - halfSpan)

    /**
     * Fetches a 256px tile, disk-cached under [cacheDir]/tiles/. Returns null
     * on any failure — the map renders missing tiles as empty sea.
     */
    fun load(http: OkHttpClient, cacheDir: File, url: String, key: String): ImageBitmap? {
        val f = File(File(cacheDir, "tiles"), "$key.png")
        try {
            if (f.exists() && f.length() > 0) {
                val bmp = BitmapFactory.decodeFile(f.absolutePath)
                if (bmp != null) return bmp.asImageBitmap()
            }
            val req = Request.Builder().url(url)
                .header("User-Agent", "NiceTide/1.0 (tide app; contact: dev)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
                f.parentFile?.let { pruneTiles(it) }
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        } catch (_: Exception) {
            return null
        }
    }

    // ~48 MB of tiles is plenty of map coverage; radar buckets rotate
    // every 10 min and would otherwise accumulate forever. Scanned at
    // most once per 10 min on tile *writes* — cache hits stay free.
    private const val TILE_CACHE_CAP = 48L * 1024 * 1024
    @Volatile private var lastTilePrune = 0L

    private fun pruneTiles(dir: File) {
        val now = System.currentTimeMillis()
        if (now - lastTilePrune < 10 * 60_000) return
        lastTilePrune = now
        runCatching {
            val files = dir.listFiles()?.sortedBy { it.lastModified() }
                ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= TILE_CACHE_CAP) break
                total -= f.length()
                runCatching { f.delete() }
            }
        }
    }

    fun osmUrl(z: Int, x: Int, y: Int) =
        "https://tile.openstreetmap.org/$z/$x/$y.png"

    /** OpenTopoMap — base-map fallback when the OSM CDN is unreachable. */
    fun topoUrl(z: Int, x: Int, y: Int) =
        "https://a.tile.opentopomap.org/$z/$x/$y.png"

    /**
     * NOAA NEXRAD WMS — CONUS composite base reflectivity, fallback radar
     * layer when RainViewer's index is unreachable. Returns a GetMap tile
     * in EPSG:3857 for the slippy [z]/[x]/[y] (US coverage only — outside
     * the bbox the layer is empty, which is honest).
     */
    fun nexradUrl(z: Int, x: Int, y: Int): String {
        val res = 156543.03392 / (1 shl z)
        val origin = 20037508.34
        val minX = -origin + x * 256 * res
        val maxX = -origin + (x + 1) * 256 * res
        val maxY = origin - y * 256 * res
        val minY = origin - (y + 1) * 256 * res
        return "https://opengeo.ncep.noaa.gov/geoserver/conus/" +
            "conus_bref_qcd/ows?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
            "&LAYERS=conus_bref_qcd&STYLES=&CRS=EPSG:3857&FORMAT=image/png" +
            "&TRANSPARENT=TRUE&WIDTH=256&HEIGHT=256" +
            "&BBOX=$minX,$minY,$maxX,$maxY"
    }

    /** Latest radar frame path from RainViewer's public index, or null. */
    fun rainviewerPath(http: OkHttpClient): Pair<String, String>? {
        val body = fetchText(http,
            "https://api.rainviewer.com/public/weather-maps.json")
            ?: return null
        val host = Regex("\"host\"\\s*:\\s*\"([^\"]+)\"").find(body)
            ?.groupValues?.get(1) ?: "https://tilecache.rainviewer.com"
        val path = Regex("\"path\"\\s*:\\s*\"([^\"]+)\"").find(body)
            ?.groupValues?.get(1) ?: return null
        return host to path
    }

    fun radarUrl(host: String, path: String, z: Int, x: Int, y: Int) =
        "$host$path/256/$z/$x/$y/4/1_1.png"
}
