package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * NOAA Space Weather Prediction Center — the operational geomagnetic
 * and solar-activity feeds, free and keyless like every SWPC product.
 *
 * Kp is the planetary geomagnetic index (0–9); NOAA's G-scale folds it
 * into storm classes (Kp 5 → G1 … Kp 9 → G5). A G5 is the
 * Carrington-class storm the user referenced. The X-ray flare log is
 * GOES-measured flare peaks for the past week — M- and X-class events
 * are the ones that can disturb HF radio, GNSS, and the grid.
 */
data class SpaceWeather(
    /** Latest observed planetary Kp (0–9). */
    val kp: Double,
    /** G-scale label derived from Kp — "Quiet"…"G5 extreme". */
    val gScale: String,
    /** Largest flare class seen in the last 7 days — "M6.4", "X1.1", or
     *  null when nothing reached C-class. */
    val biggestFlare: String?,
    /** M- and X-class flare count over the last 7 days. */
    val mxFlareCount: Int,
    /** Highest predicted Kp in the NOAA 3-day outlook. */
    val forecastMaxKp: Double,
    /** Epoch millis the Kp observation was tagged. */
    val observedMillis: Long,
) {
    /** Aurora reach hint — Kp ≥5 pushes the oval to mid-latitudes; only
     *  meaningful above ~45° magnetic latitude, which roughly matches
     *  |lat| ≥ 45 in the northern tier of the US and southern Canada. */
    fun auroraHint(lat: Double?): String? {
        if (lat == null || lat < 45) return null
        return when {
            kp >= 7 -> "Strong storm — aurora likely visible tonight"
            kp >= 5 -> "Aurora possible at your latitude tonight"
            forecastMaxKp >= 5 -> "Aurora possible within the next few days"
            else -> null
        }
    }

    /** The Carrington reference the user asked about — surface the
     *  benchmark when a strong storm is actually in progress. */
    val carringtonNote: String? get() = when {
        kp >= 8 -> "Extreme storm — the 1859 Carrington Event class"
        kp >= 7 -> "Severe storm — approaching Carrington Event territory"
        else -> null
    }
}

object Swpc {

    private const val KP_URL =
        "https://services.swpc.noaa.gov/products/noaa-planetary-k-index.json"
    private const val KP_FC_URL =
        "https://services.swpc.noaa.gov/products/" +
            "noaa-planetary-k-index-forecast.json"
    private const val FLARE_URL =
        "https://services.swpc.noaa.gov/json/goes/primary/" +
            "xray-flares-7-day.json"

    private fun get(http: OkHttpClient, json: Json, url: String): String? =
        runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) null else r.body?.string()
            }
        }.getOrNull()

    internal fun gScaleOf(kp: Double): String = when {
        kp >= 9 -> "G5 extreme"
        kp >= 8 -> "G4 severe"
        kp >= 7 -> "G3 strong"
        kp >= 6 -> "G2 moderate"
        kp >= 5 -> "G1 minor"
        kp >= 4 -> "Unsettled"
        else -> "Quiet"
    }

    /** Current space-weather snapshot; null only when every feed fails —
     *  quiet space weather still returns a populated object. */
    fun fetch(http: OkHttpClient, json: Json): SpaceWeather? {
        // 1) observed Kp — last row of the 3-hour series
        val kpBody = get(http, json, KP_URL) ?: return null
        val (kp, observed) = parseKp(kpBody, json) ?: return null

        // 2) 3-day forecast — peak predicted Kp
        val fcMax = get(http, json, KP_FC_URL)?.let { body ->
            runCatching {
                json.parseToJsonElement(body).jsonArray
                    .mapNotNull {
                        it.jsonObject["kp"]?.jsonPrimitive?.doubleOrNull }
                    .maxOrNull()
            }.getOrNull()
        } ?: kp

        // 3) 7-day GOES X-ray flare log — biggest class + M/X count
        val (biggest, mxCount) = get(http, json, FLARE_URL)
            ?.let { parseFlares(it, json) } ?: (null to 0)
        return SpaceWeather(kp, gScaleOf(kp), biggest, mxCount, fcMax,
            observed)
    }

    /** Latest Kp row → (kp, observedMillis); null when unparseable. */
    internal fun parseKp(body: String, json: Json): Pair<Double, Long>? =
        runCatching {
            val rows = json.parseToJsonElement(body).jsonArray
            val last = rows.lastOrNull()?.jsonObject ?: return null
            val kp = last["Kp"]?.jsonPrimitive?.doubleOrNull ?: return null
            val observed = runCatching {
                java.time.Instant.parse(
                    last["time_tag"]!!.jsonPrimitive.content + "Z")
            }.getOrNull()?.toEpochMilli() ?: 0L
            kp to observed
        }.getOrNull()

    /** Flare log → (biggestClass, mOrXCount). Entries without a max_time
     *  are ongoing events; their max_class is the running peak. */
    internal fun parseFlares(body: String, json: Json): Pair<String?, Int> {
        var biggest: String? = null
        var mx = 0
        runCatching {
            val arr = json.parseToJsonElement(body).jsonArray
            for (el in arr) {
                val cls = el.jsonObject["max_class"]?.jsonPrimitive
                    ?.contentOrNull ?: continue
                if (cls.firstOrNull() in listOf('M', 'X')) mx++
                if (biggest == null ||
                    flareRank(cls) > flareRank(biggest!!)) biggest = cls
            }
        }
        return biggest to mx
    }

    /** Sortable rank for "C2.2"/"M6.4"/"X10" — letter band dominates,
     *  magnitude breaks ties. */
    internal fun flareRank(cls: String): Double {
        val band = when (cls.firstOrNull()) {
            'X' -> 3.0; 'M' -> 2.0; 'C' -> 1.0; 'B' -> 0.5; else -> 0.0
        }
        return band * 100 + (cls.drop(1).toDoubleOrNull() ?: 0.0)
    }
}
