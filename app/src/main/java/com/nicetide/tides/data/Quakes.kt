package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class Quake(
    val mag: Double,
    val place: String,
    val timeMillis: Long,
    val depthKm: Double,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    /** USGS event page — opened from the detail sheet's footer link. */
    val url: String = "",
    /** Magnitude type ("mww", "mb"…). */
    val magType: String = "",
    /** 1 when USGS issued a tsunami flag for this event. */
    val tsunami: Int = 0,
    /** Number of "Did You Feel It" reports. */
    val felt: Int? = null,
    /** USGS significance score (0–~3000). */
    val sig: Int = 0,
    /** PAGER impact level: "green", "yellow", "orange", "red", or "". */
    val alert: String = "",
    /** Max reported intensity (CDI, MMI scale 1–10). */
    val mmi: Double? = null,
)

/**
 * USGS event feed — free, keyless, global. Nearest M4+ within ~800 km of
 * the station over the last 7 days (ordered by distance — proximity matters
 * more than recency for a "should I care" tile); null means "quiet" (or the
 * request failed — callers can't distinguish, both render as a quiet card).
 */
object Usgs {

    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): Quake? =
        fetchList(http, json, lat, lon, limit = 1).firstOrNull()

    /**
     * Nearest M4+ events within ~800 km, last 7 days — distance-sorted.
     * USGS removed server-side `orderby=distance` (400s every request),
     * so we pull the recent window at a wider limit and sort client-side;
     * proximity still beats recency for the "should I care" tile, which
     * shows the first event — the detail sheet lists the rest as context.
     */
    fun fetchList(http: OkHttpClient, json: Json, lat: Double, lon: Double,
        limit: Int = 6): List<Quake> {
        val start = Instant.ofEpochMilli(System.currentTimeMillis() - 7 * 86400_000L)
            .atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_LOCAL_DATE)
        return runCatching {
            val req = Request.Builder()
                .url("https://earthquake.usgs.gov/fdsnws/event/1/query" +
                    "?format=geojson&latitude=$lat&longitude=$lon" +
                    "&maxradiuskm=800&minmagnitude=4&limit=40" +
                    "&orderby=time&starttime=$start")
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                json.parseToJsonElement(resp.body!!.string())
                    .jsonObject["features"]?.jsonArray?.mapNotNull { feat ->
                        val f = feat.jsonObject
                        val p = f["properties"]?.jsonObject
                            ?: return@mapNotNull null
                        val g = f["geometry"]?.jsonObject
                            ?.get("coordinates")?.jsonArray
                        Quake(
                            mag = p["mag"]?.jsonPrimitive?.doubleOrNull
                                ?: return@mapNotNull null,
                            place = p["place"]?.jsonPrimitive?.content
                                ?: "offshore",
                            timeMillis = p["time"]?.jsonPrimitive?.longOrNull
                                ?: 0L,
                            depthKm = g?.getOrNull(2)?.jsonPrimitive
                                ?.doubleOrNull ?: 0.0,
                            lon = g?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
                                ?: 0.0,
                            lat = g?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
                                ?: 0.0,
                            url = p["url"]?.jsonPrimitive?.contentOrNull ?: "",
                            magType = p["magType"]?.jsonPrimitive?.contentOrNull
                                ?: "",
                            tsunami = p["tsunami"]?.jsonPrimitive?.contentOrNull
                                ?.toIntOrNull() ?: 0,
                            felt = p["felt"]?.jsonPrimitive?.contentOrNull
                                ?.toIntOrNull(),
                            sig = p["sig"]?.jsonPrimitive?.contentOrNull
                                ?.toIntOrNull() ?: 0,
                            alert = p["alert"]?.jsonPrimitive?.contentOrNull ?: "",
                            mmi = p["mmi"]?.jsonPrimitive?.doubleOrNull
                                ?: p["cdi"]?.jsonPrimitive?.doubleOrNull,
                        )
                    } ?: emptyList()
            }
        }.getOrDefault(emptyList())
            // nearest first — the orderby param is "time" now, so the
            // proximity contract lives here instead of in the request
            .sortedBy { NoaaCoOps.distanceKm(lat, lon, it.lat, it.lon) }
            .take(limit)
    }
}
