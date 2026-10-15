package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Secondary data providers — every data point gets a fallback source, all
 * keyless public APIs (except the two optional user-key feeds) called
 * directly from the device. Adapters mirror the primary sources' models so
 * the rest of the app can't tell which side served.
 */

/** EMSC (European-Mediterranean Seismological Centre) — FDSN event service;
 *  same family as USGS so the parse is a small field-remap. Backup for the
 *  quake feed when USGS is down or thin. */
object Emsc {

    fun fetchList(http: OkHttpClient, json: Json, lat: Double, lon: Double,
        limit: Int = 6): List<Quake> {
        val start = Instant.ofEpochMilli(
            System.currentTimeMillis() - 7 * 86400_000L)
            .atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_LOCAL_DATE)
        return runCatching {
            val req = Request.Builder()
                .url("https://www.seismicportal.eu/fdsnws/event/1/query" +
                    "?format=json&limit=40&minmag=4&orderby=time" +
                    "&lat=$lat&lon=$lon&maxradiuskm=800&start=$start")
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                json.parseToJsonElement(resp.body!!.string())
                    .jsonObject["features"]?.jsonArray?.mapNotNull { feat ->
                        val f = feat.jsonObject
                        val p = f["properties"]?.jsonObject
                            ?: return@mapNotNull null
                        val c = f["geometry"]?.jsonObject
                            ?.get("coordinates")?.jsonArray
                        val mag = p["mag"]?.jsonPrimitive?.doubleOrNull
                            ?: return@mapNotNull null
                        val t = runCatching {
                            Instant.parse(
                                p["time"]!!.jsonPrimitive.content)
                                .toEpochMilli()
                        }.getOrDefault(0L)
                        Quake(
                            mag = mag,
                            place = p["flynn_region"]?.jsonPrimitive
                                ?.contentOrNull
                                ?: p["title"]?.jsonPrimitive?.contentOrNull
                                    ?: "",
                            timeMillis = t,
                            depthKm = p["depth"]?.jsonPrimitive?.doubleOrNull
                                ?: 0.0,
                            lat = c?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
                                ?: 0.0,
                            lon = c?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
                                ?: 0.0,
                            url = "https://www.seismicportal.eu/" +
                                "eventdetails.html?unid=" +
                                (f["id"]?.jsonPrimitive?.contentOrNull ?: ""),
                            magType = p["magtype"]?.jsonPrimitive
                                ?.contentOrNull ?: "",
                        )
                    }
            }?.sortedBy {
                NoaaCoOps.distanceKm(lat, lon, it.lat, it.lon)
            }?.take(limit) ?: emptyList()
        }.getOrDefault(emptyList())
    }
}

/** GFZ Potsdam — the official planetary Kp index (SWPC republishes the same
 *  index; this is the producer's own feed). Space-weather backup: Kp only,
 *  no flare log — the card degrades to its Kp core when SWPC is down. */
object GfzKp {

    fun toSpaceWeather(http: OkHttpClient, json: Json): SpaceWeather? {
        val today = LocalDate.now(ZoneOffset.UTC)
        val req = Request.Builder()
            .url("https://kp.gfz.de/app/json/" +
                "?start=${today.minusDays(2)}T00:00:00Z" +
                "&end=${today}T23:59:59Z&index=Kp")
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val o = json.parseToJsonElement(
                    resp.body?.string() ?: return@use null).jsonObject
                val kps = o["Kp"]?.jsonArray ?: return@use null
                val times = o["datetime"]?.jsonArray ?: return@use null
                val kp = kps.lastOrNull()?.jsonPrimitive?.doubleOrNull
                    ?: return@use null
                val obs = runCatching {
                    Instant.parse(
                        times.lastOrNull()!!.jsonPrimitive.content)
                        .toEpochMilli()
                }.getOrDefault(0L)
                // GFZ supplies Kp only — flare fields stay empty rather
                // than fabricating a log we don't have
                SpaceWeather(kp, Swpc.gScaleOf(kp), null, 0, kp, obs)
            }
        }.getOrNull()
    }
}

/** NDBC — NOAA's buoy network: measured wind/wave/swell/water-temp from
 *  ~1,900 stations (heaviest off US + territorial coasts). Observed backup
 *  for the CO-OPS temp enrichment; a buoy's WVHT/DPD is also the closest
 *  thing to "measured swell" anywhere public. */
object Ndbc {

    data class Obs(
        val stationId: String,
        val windKmh: Double?, val gustKmh: Double?,
        /** Significant wave height, meters (buoy-measured). */
        val waveM: Double?,
        /** Dominant wave period, seconds. */
        val domPeriodS: Double?,
        val waveDirDeg: Double?,
        val presHpa: Double?, val airC: Double?, val waterC: Double?,
        val atMillis: Long,
    )

    /** Nearest buoy's latest realtime2 row within ~150 km, or null. */
    fun fetchObs(http: OkHttpClient, json: Json, cacheDir: File,
        lat: Double, lon: Double,
    ): Obs? = runCatching {
        val id = nearestStation(http, json, cacheDir, lat, lon)
            ?: return@runCatching null
        val req = Request.Builder()
            .url("https://www.ndbc.noaa.gov/data/realtime2/$id.txt")
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            parseRealtime(id, resp.body?.string() ?: return@runCatching null)
        }
    }.getOrNull()

    /** station_table.txt — pipe-delimited index, disk-cached 30 days. */
    private fun nearestStation(http: OkHttpClient, json: Json,
        cacheDir: File, lat: Double, lon: Double,
    ): String? {
        val file = File(cacheDir, "ndbc_stations.txt")
        val body = runCatching {
            if (file.exists() &&
                System.currentTimeMillis() - file.lastModified() <
                    30L * 24 * 3600_000) file.readText() else null
        }.getOrNull() ?: run {
            val req = Request.Builder()
                .url("https://www.ndbc.noaa.gov/data/stations/" +
                    "station_table.txt")
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            runCatching {
                http.newCall(req).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null }
            }.getOrNull()?.also { runCatching { file.writeText(it) } }
        } ?: return null
        var best: String? = null
        var bestKm = Double.MAX_VALUE
        val loc = Regex("""(\d+(?:\.\d+)?)\s*([NS])\s+(\d+(?:\.\d+)?)\s*([EW])""")
        for (line in body.lineSequence()) {
            if (line.startsWith("#") || line.isBlank()) continue
            val id = line.substringBefore('|').trim()
            if (id.isEmpty()) continue
            val m = loc.find(line) ?: continue
            val slat = m.groupValues[1].toDouble() *
                (if (m.groupValues[2] == "S") -1 else 1)
            val slon = m.groupValues[3].toDouble() *
                (if (m.groupValues[4] == "W") -1 else 1)
            val km = NoaaCoOps.distanceKm(lat, lon, slat, slon)
            if (km < bestKm) { bestKm = km; best = id }
        }
        return best?.takeIf { bestKm <= 150.0 }
    }

    /** realtime2 text — column names in the first comment row, "MM" for
     *  missing sensors; first data row is the newest. */
    internal fun parseRealtime(id: String, body: String): Obs? {
        val lines = body.lines().filter { it.isNotBlank() }
        val header = lines.firstOrNull { it.startsWith("#YY") }
            ?.removePrefix("#")?.split(Regex("\\s+"))
            ?: return null
        val idx = header.withIndex().associate { (i, n) -> n to i }
        val row = lines.firstOrNull { !it.startsWith("#") }
            ?.split(Regex("\\s+")) ?: return null
        fun num(col: String): Double? = idx[col]?.let { i ->
            row.getOrNull(i)?.takeIf { it != "MM" }?.toDoubleOrNull() }
        val y2 = row.getOrNull(0)?.toIntOrNull() ?: return null
        val t = runCatching {
            LocalDateTime.of(
                // the YY column is 2-digit on older feeds, 4-digit on the
                // current realtime2 files — normalize so "26" can never
                // become year 26 AD
                if (y2 < 100) 2000 + y2 else y2,
                row[1].toInt(), row[2].toInt(),
                row[3].toInt(), row[4].toInt())
                .toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(0L)
        return Obs(
            stationId = id,
            windKmh = num("WSPD")?.let { it * 3.6 },
            gustKmh = num("GST")?.let { it * 3.6 },
            waveM = num("WVHT"),
            domPeriodS = num("DPD"),
            waveDirDeg = num("MWD"),
            presHpa = num("PRES"),
            airC = num("ATMP"), waterC = num("WTMP"),
            atMillis = t,
        )
    }
}

/** JTWC — Joint Typhoon Warning Center (US Navy): W Pacific, N Indian, S
 *  hemisphere systems — the basins NHC doesn't issue for. Also a genuine
 *  coverage expansion, not just redundancy. Positions come from the
 *  machine-readable warning products linked off the RSS feed. */
object Jtwc {

    private const val BASE = "https://www.metoc.navy.mil/jtwc"
    private const val S3 = "https://s3.amazonaws.com/www.metoc.navy.mil/jtwc"

    fun fetch(http: OkHttpClient, json: Json): List<Storm> = runCatching {
        val req = Request.Builder().url("$BASE/rss/jtwc.rss")
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        val rss = http.newCall(req).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null } ?: return emptyList()
        // product links like products/wp2826web.txt — one per active storm
        val ids = Regex("""products/([a-z]{2}\d+)web\.txt""")
            .findAll(rss).map { it.groupValues[1] }.toSet()
        ids.mapNotNull { id -> parseWarning(http, id) }
    }.getOrDefault(emptyList())

    private fun parseWarning(http: OkHttpClient, id: String): Storm? =
        runCatching {
            val url = "$BASE/products/${id}web.txt"
            val req = Request.Builder().url(url)
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            val txt = http.newCall(req).execute().use { r ->
                if (r.isSuccessful) r.body?.string() else null }
                ?: return@runCatching null
            // SUBJ/TROPICAL STORM 28W (TWENTYEIGHT) WARNING NR 013//
            val subj = Regex(
                """SUBJ/(TROPICAL \w+|\w+ TYPHOON|SUPER TYPHOON)[^/]*?""" +
                    """(\w+) \((\w+)\) WARNING NR (\d+)""")
                .find(txt) ?: return@runCatching null
            val kind = subj.groupValues[1]
            val cls = when {
                "DEPRESSION" in kind -> "TD"
                "STORM" in kind && "SUB" !in kind -> "TS"
                else -> "HU"
            }
            val name = subj.groupValues[3].lowercase()
                .replaceFirstChar { it.uppercase() }
            val pos = Regex(
                """NEAR\s+(\d+\.\d+)([NS])\s+(\d+\.\d+)([EW])""").find(txt)
                ?: return@runCatching null
            val lat = pos.groupValues[1].toDouble() *
                (if (pos.groupValues[2] == "S") -1 else 1)
            val lon = pos.groupValues[3].toDouble() *
                (if (pos.groupValues[4] == "W") -1 else 1)
            val wind = Regex("""MAX SUSTAINED WINDS -\s*(\d+) KT""")
                .find(txt)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val mv = Regex(
                """MOVEMENT PAST SIX HOURS -\s*(\d+) DEGREES AT\s*(\d+)""")
                .find(txt)
            Storm(
                id = id, name = name,
                classification = cls, windKt = wind, pressureMb = 0,
                lat = lat, lon = lon,
                moveDirDeg = mv?.groupValues?.get(1)?.toIntOrNull(),
                moveSpeedMph = mv?.groupValues?.get(2)?.toIntOrNull()
                    ?.let { (it * 1.15078).toInt() },
                basin = id.take(2),
                advisoryNum = subj.groupValues[4],
                updatedMillis = System.currentTimeMillis(),
                advisoryUrl = url,
                hasWatches = false,
            )
        }.getOrNull()
}

/** Nominatim — OSM's own geocoder; backup for Open-Meteo geocoding when a
 *  place search finds nothing (or the geocoder is down). */
object Nominatim {

    fun geocode(http: OkHttpClient, json: Json, query: String): TideLocation? {
        val req = Request.Builder()
            .url("https://nominatim.openstreetmap.org/search?format=json" +
                "&limit=1&addressdetails=1&q=" +
                java.net.URLEncoder.encode(query, "UTF-8"))
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val r = json.parseToJsonElement(resp.body!!.string())
                    .jsonArray.firstOrNull()?.jsonObject ?: return@use null
                val lat = r["lat"]?.jsonPrimitive?.contentOrNull
                    ?.toDoubleOrNull() ?: return@use null
                val lon = r["lon"]?.jsonPrimitive?.contentOrNull
                    ?.toDoubleOrNull() ?: return@use null
                val display = r["display_name"]?.jsonPrimitive
                    ?.contentOrNull ?: return@use null
                val addr = r["address"]?.jsonObject
                val country = addr?.get("country")?.jsonPrimitive
                    ?.contentOrNull ?: ""
                val name = display.substringBefore(",")
                val slug = "geo-" + display.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-").trim('-') +
                    "-${(lat * 100).toInt()}x${(lon * 100).toInt()}"
                TideLocation(slug, name, country,
                    latitude = lat, longitude = lon, noTides = true)
            }
        }.getOrNull()
    }
}

/** WAQI — World Air Quality Index (aqicn.org): the global AQI backup.
 *  Optional user token (free at aqicn.org/data-platform/token) — skipped
 *  entirely when blank, like the UKHO/WU keys. */
object Waqi {

    fun fetchAqi(http: OkHttpClient, json: Json,
        lat: Double, lon: Double, key: String,
    ): Double? = runCatching {
        val req = Request.Builder()
            .url("https://api.waqi.info/feed/geo:$lat;$lon/?token=$key")
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val o = json.parseToJsonElement(
                resp.body?.string() ?: return@runCatching null).jsonObject
            o["data"]?.jsonObject?.get("aqi")?.jsonPrimitive
                ?.contentOrNull?.toDoubleOrNull()
        }
    }.getOrNull()
}

/** Stormglass — worldwide modeled tide extremes API (key-based, free tier
 *  ~10 req/day — the daily cadence a tide table needs). Global backup in
 *  the provider chain, attempted only when the user has pasted a key. */
object Stormglass {

    fun fetchExtremes(http: OkHttpClient, json: Json,
        lat: Double, lon: Double, key: String,
    ): List<TideEvent>? = runCatching {
        val now = Instant.now()
        val req = Request.Builder()
            .url("https://api.stormglass.io/v2/tide/extremes/point" +
                "?lat=$lat&lng=$lon" +
                "&start=${now.minusSeconds(24 * 3600)}" +
                "&end=${now.plusSeconds(13L * 24 * 3600)}")
            .header("Authorization", key)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            json.parseToJsonElement(
                resp.body?.string() ?: return@runCatching null)
                .jsonObject["data"]?.jsonArray?.mapNotNull { el ->
                    val o = el.jsonObject
                    val type = when (
                        o["type"]?.jsonPrimitive?.contentOrNull) {
                        "high" -> TideType.HIGH
                        "low" -> TideType.LOW
                        else -> return@mapNotNull null
                    }
                    val h = o["height"]?.jsonPrimitive?.doubleOrNull
                        ?: return@mapNotNull null
                    val t = runCatching {
                        Instant.parse(o["time"]!!.jsonPrimitive.content)
                            .toEpochMilli()
                    }.getOrNull() ?: return@mapNotNull null
                    TideEvent(type, t, h)
                }?.sortedBy { it.epochMillis }
        }
    }.getOrNull()?.takeIf { it.size >= 2 }
}
