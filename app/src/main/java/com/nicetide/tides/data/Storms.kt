package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.ZoneOffset

/**
 * NOAA National Hurricane Center — `CurrentStorms.json`, free, keyless,
 * official. Lists every active tropical system in the Atlantic and Eastern
 * Pacific basins with classification, sustained wind (kt), central pressure,
 * position, movement, and the current advisory number/link.
 *
 * Coverage note: NHC owns the Atlantic (al*) and Northeast Pacific (ep*)
 * basins only — West Pacific storms are JMA/JTWC territory and are not in
 * this feed, so stations outside the Americas see only the same two basins.
 */
data class Storm(
    val id: String,
    val name: String,
    /** NHC classification code: TD, TS, HU, EX, PT, LO, DB, SD, SS. */
    val classification: String,
    /** Sustained wind, knots. */
    val windKt: Int,
    /** Central pressure, mb (0 = unknown). */
    val pressureMb: Int,
    val lat: Double, val lon: Double,
    /** Direction of movement, degrees true (null = stationary/unknown). */
    val moveDirDeg: Int?,
    /** Forward speed, mph (NHC advisories are in mph). */
    val moveSpeedMph: Int?,
    /** "ep"/"al" (NHC) or "wp"/"io"/"sh" (JTWC product prefix). */
    val basin: String,
    val advisoryNum: String,
    /** Advisory issuance time, epoch millis. */
    val updatedMillis: Long,
    /** Public advisory text URL — official report for provenance. */
    val advisoryUrl: String,
    /** Forecast advisory (TCM) text URL — carries the machine-readable
     *  FORECAST/OUTLOOK VALID positions used for the predicted track. */
    val forecastUrl: String = "",
    /** True when coastal watches/warnings are in effect for this storm. */
    val hasWatches: Boolean,
) {
    /** Saffir–Simpson category label for display. */
    val label: String
        get() = when (classification) {
            "HU" -> when {
                windKt >= 137 -> "Category 5 hurricane"
                windKt >= 113 -> "Category 4 hurricane"
                windKt >= 96 -> "Category 3 hurricane"
                windKt >= 83 -> "Category 2 hurricane"
                else -> "Category 1 hurricane"
            }
            "TS" -> "Tropical storm"
            "TD" -> "Tropical depression"
            "EX" -> "Post-tropical"
            "PT", "LO", "DB" -> "Remnant low"
            "SD" -> "Subtropical depression"
            "SS" -> "Subtropical storm"
            else -> "Tropical system"
        }

    /** Serious enough to elevate visually (Category 3+, or any storm with
     *  coastal watches/warnings in effect). */
    val isMajor: Boolean get() =
        classification == "HU" && windKt >= 96 || hasWatches
}

object Nhc {

    private const val URL = "https://www.nhc.noaa.gov/CurrentStorms.json"

    /** All active storms, or empty on quiet/error (callers can't distinguish —
     *  both render "no active systems"). */
    fun fetch(http: OkHttpClient, json: Json): List<Storm> =
        runCatching {
            val req = Request.Builder().url(URL)
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(
                    resp.body?.string() ?: return emptyList()).jsonObject
                root["activeStorms"]?.jsonArray?.mapNotNull { el ->
                    val s = el.jsonObject
                    val adv = s["publicAdvisory"]?.jsonObject
                    Storm(
                        id = s["id"]?.jsonPrimitive?.contentOrNull
                            ?: return@mapNotNull null,
                        name = s["name"]?.jsonPrimitive?.contentOrNull
                            ?: "Unnamed",
                        classification = s["classification"]?.jsonPrimitive
                            ?.contentOrNull ?: "TS",
                        windKt = s["intensity"]?.jsonPrimitive?.contentOrNull
                            ?.toIntOrNull() ?: 0,
                        pressureMb = s["pressure"]?.jsonPrimitive?.contentOrNull
                            ?.toIntOrNull() ?: 0,
                        lat = s["latitudeNumeric"]?.jsonPrimitive?.doubleOrNull
                            ?: return@mapNotNull null,
                        lon = s["longitudeNumeric"]?.jsonPrimitive?.doubleOrNull
                            ?: return@mapNotNull null,
                        moveDirDeg = s["movementDir"]?.jsonPrimitive?.intOrNull,
                        moveSpeedMph = s["movementSpeed"]?.jsonPrimitive?.intOrNull,
                        basin = s["id"]!!.jsonPrimitive.content.take(2),
                        advisoryNum = adv?.get("advNum")?.jsonPrimitive
                            ?.contentOrNull ?: "",
                        updatedMillis = runCatching {
                            Instant.parse(s["lastUpdate"]!!.jsonPrimitive.content)
                                .toEpochMilli() }.getOrDefault(0L),
                        advisoryUrl = adv?.get("url")?.jsonPrimitive
                            ?.contentOrNull ?: "",
                        forecastUrl = s["forecastAdvisory"]?.jsonObject
                            ?.get("url")?.jsonPrimitive?.contentOrNull ?: "",
                        hasWatches = s["windWatchesWarnings"] != null &&
                            s["windWatchesWarnings"]!!
                                .let { it !is kotlinx.serialization.json.JsonNull },
                    )
                } ?: emptyList()
            }
        }.getOrDefault(emptyList())

    /**
     * Basin the station belongs to for relevance: the Gulf of California and
     * everything west of the Tehuantepec land bridge is East Pacific; the
     * Gulf of Mexico/Caribbean/Atlantic seaboard is Atlantic. Other coasts
     * (Indian, WPac, Southern Ocean) aren't in the NHC feed at all.
     */
    fun basinFor(lon: Double): String? = when {
        lon in -180.0..-92.0 -> "ep"
        lon in -92.0..40.0 -> "al"
        // JTWC basins — WPac east of ~100°E, Indian 40–100°E
        lon in 100.0..180.0 -> "wp"
        lon in 40.0..100.0 -> "io"
        else -> null
    }

    /** Initial great-circle bearing station→storm, degrees true. */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLon = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(Math.toRadians(lat2))
        val x = kotlin.math.cos(Math.toRadians(lat1)) *
            kotlin.math.sin(Math.toRadians(lat2)) -
            kotlin.math.sin(Math.toRadians(lat1)) *
            kotlin.math.cos(Math.toRadians(lat2)) * kotlin.math.cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * Storms worth showing for a station. Own-basin systems count within
     * ~3,500 km (a Cape Verde hurricane is still ~6,500 km from Miami and
     * gets dropped — basin awareness isn't a blank cheque). Cross-basin
     * storms count within ~1,500 km — near enough that the basin boundary
     * doesn't matter (the lon-only [basinFor] split mislabels Gulf-coast
     * stations west of -92 as "ep", and proximity is what rescues their
     * Gulf storms). Sorted nearest-first, capped at 4.
     */
    fun relevant(lat: Double, lon: Double, storms: List<Storm>): List<Storm> {
        // every southern-hemisphere system is a JTWC "sh" product — the
        // lon-only basinFor would strand a NZ/Fiji/S.Indian station in a
        // basin that never contains its storms
        val basin = if (lat < 0) "sh" else basinFor(lon)
        return storms
            .map { it to WeatherAlerts.earthKm(lat, lon, it.lat, it.lon) }
            // ~930 mi flat, ~1240 mi for a same-basin storm — beyond that
            // a system is context, not threat (a Baja system isn't SF news)
            .filter { (s, d) -> d < 1500 ||
                (basin != null && s.basin == basin && d < 2000) }
            .sortedBy { it.second }
            .map { it.first }
            .take(4)
    }

    // ---------------- Forecast track (TCM advisory) ----------------

    /** One predicted center position from the forecast advisory. */
    data class TrackPoint(
        val validMillis: Long,
        val lat: Double, val lon: Double,
        val windKt: Int,
        /** FORECAST = inside the 72 h guidance window; OUTLOOK = days 4–5
         *  where NHC itself warns of ~100–125 nm mean track error. */
        val outlook: Boolean,
    )

    /** "FORECAST VALID 14/1200Z 20.3N 107.8W" / "OUTLOOK VALID 17/1200Z …" */
    private val VALID_RE = Regex(
        "(FORECAST|OUTLOOK) VALID (\\d{2})/(\\d{4})Z\\s+" +
            "([\\d.]+)([NS])\\s*([\\d.]+)([EW])")
    private val WIND_RE = Regex("MAX WIND\\s+(\\d+)\\s*KT")

    /**
     * Parse a TCM forecast advisory body into ordered track points. The
     * advisory is plain text with `VALID dd/hhmmZ` timestamps carrying only
     * a day-of-month — the issuance month is the anchor, rolling forward
     * when the valid day wraps into the next month.
     */
    fun parseTrack(text: String, issuedMillis: Long): List<TrackPoint> {
        val issued = java.time.Instant.ofEpochMilli(issuedMillis)
            .atZone(ZoneOffset.UTC)
        var ym = java.time.YearMonth.of(issued.year, issued.monthValue)
        val pts = mutableListOf<TrackPoint>()
        var lastWind = 0
        val lines = text.lines()
        for (i in lines.indices) {
            val m = VALID_RE.find(lines[i].trim()) ?: continue
            val (kind, dd, hhmm, latN, ns, lonN, ew) = m.destructured
            val day = dd.toInt()
            // forecast validity is never before issuance, so a valid
            // day-of-month lower than the issue day is next month — this
            // can hit on the very first point (Oct 30 advisory → Nov 1)
            if (day < issued.dayOfMonth &&
                ym == java.time.YearMonth.of(issued.year, issued.monthValue))
                ym = ym.plusMonths(1)
            val wind = (0 until 3).firstNotNullOfOrNull { j ->
                lines.getOrNull(i + 1 + j)?.let { WIND_RE.find(it) }
            }?.groupValues?.get(1)?.toIntOrNull() ?: lastWind
            lastWind = wind
            val hh = hhmm.take(2).toInt()
            val mm = hhmm.drop(2).toInt()
            val t = runCatching {
                java.time.LocalDateTime.of(ym.year, ym.monthValue,
                    day.coerceAtMost(ym.lengthOfMonth()), hh, mm)
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull() ?: continue
            val lat = latN.toDouble() * (if (ns == "S") -1 else 1)
            val lon = lonN.toDouble() * (if (ew == "W") -1 else 1)
            pts += TrackPoint(t, lat, lon, wind, kind == "OUTLOOK")
        }
        return pts
    }

    /** Fetch + parse the storm's forecast advisory — null when the storm
     *  has no TCM link or the fetch/parse fails. */
    fun fetchTrack(http: OkHttpClient, storm: Storm): List<TrackPoint>? =
        runCatching {
            if (storm.forecastUrl.isBlank()) return null
            val req = Request.Builder().url(storm.forecastUrl)
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            val html = http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                r.body?.string() ?: return null
            }
            val text = html.replace(Regex("<[^>]+>"), "\n")
                .replace("&nbsp;", " ")
            parseTrack(text, storm.updatedMillis).takeIf { it.isNotEmpty() }
        }.getOrNull()
}
