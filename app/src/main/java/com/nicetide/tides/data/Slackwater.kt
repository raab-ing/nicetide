package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Slackwater / openwaters.io — free, keyless tide-prediction API serving
 * published harmonic constituents (NOAA, TICON etc.) for ~20k stations
 * worldwide. This is the secondary tide source when tide-forecast.com is
 * unreachable: it returns the nearest station's high/low extremes plus the
 * station's own timezone and datum.
 *
 * Verified live for Puerto Peñasco: resolves station noaa/TWC0389 and returns
 * MLLW extremes with full constituent metadata. Public-domain licensed data.
 */
object Slackwater {

    private const val BASE = "https://api.openwaters.io/tides"

    data class Result(
        val events: List<TideEvent>,
        val stationName: String,
        val stationLat: Double,
        val stationLon: Double,
        val stationTzId: String?,
        /** Distance from the queried point to the matched station, km. */
        val distanceKm: Double?,
    )

    /** High/low extremes nearest to [lat],[lon] covering [startMillis,endMillis]. */
    fun fetchExtremes(
        http: OkHttpClient, json: Json,
        lat: Double, lon: Double,
        startMillis: Long, endMillis: Long,
    ): Result? = runCatching {
        val fmt = DateTimeFormatter.ISO_INSTANT
        val url = "$BASE/extremes?latitude=$lat&longitude=$lon" +
            "&start=${fmt.format(Instant.ofEpochMilli(startMillis))}" +
            "&end=${fmt.format(Instant.ofEpochMilli(endMillis))}&units=meters"
        fetchJsonObject(http, json, url)
            ?.let { parseExtremes(it, lat, lon) }
    }.getOrNull()

    /** Pure parser — separated for unit tests. */
    internal fun parseExtremes(
        root: kotlinx.serialization.json.JsonObject,
        lat: Double, lon: Double,
    ): Result? {
        val st = root["station"]?.jsonObject
        val events = root["extremes"]?.jsonArray?.mapNotNull { el ->
            val o = el.jsonObject
            val t = runCatching {
                Instant.parse(o["time"]!!.jsonPrimitive.content).toEpochMilli()
            }.getOrNull() ?: return@mapNotNull null
            val level = o["level"]?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val high = o["high"]?.jsonPrimitive?.booleanOrNull ?: false
            TideEvent(if (high) TideType.HIGH else TideType.LOW, t, level)
        }.orEmpty()
        if (events.size < 4) return null
        val km = root["distance"]?.jsonPrimitive?.doubleOrNull
        // the API always answers with *a* nearest station — for points its
        // catalog doesn't cover that can be hundreds of km away in a wholly
        // different regime (Incheon resolves Tsushima, Japan at ~400 km).
        // Beyond the same ~200 km bound NOAA uses, "nearest" is misleading
        // rather than helpful, so callers treat it as no coverage.
        if (km != null && km > 200.0) return null

        return Result(
            events = events.sortedBy { it.epochMillis },
            stationName = st?.get("name")?.jsonPrimitive?.contentOrNull
                ?: "Nearest station",
            stationLat = st?.get("latitude")?.jsonPrimitive?.doubleOrNull ?: lat,
            stationLon = st?.get("longitude")?.jsonPrimitive?.doubleOrNull ?: lon,
            stationTzId = st?.get("timezone")?.jsonPrimitive?.contentOrNull,
            distanceKm = km,
        )
    }

    /**
     * Assemble a [TideData] from a [Result]. The API gives no sun/moon table,
     * so sunrise/sunset are synthesized with the same NOAA equations Solunar
     * uses (self-validated ±2 min); moon times stay null and render "—".
     */
    fun toTideData(
        r: Result, slug: String, locName: String,
        queryLat: Double, queryLon: Double,
        weather: List<WeatherPeriod> = emptyList(),
    ): TideData {
        // zone from the station's own tzId when it's valid — grouping by the
        // real ZoneId keeps DST-transition days on the right date
        val zone = runCatching { r.stationTzId?.let { ZoneId.of(it) } }
            .getOrNull() ?: ZoneOffset.UTC
        return extremesToTideData(
            r.events, zone, slug, locName, queryLat, queryLon,
            source = "Slackwater", weather = weather,
        ).copy(tzId = r.stationTzId)
    }
}
