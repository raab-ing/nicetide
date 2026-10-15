package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.OffsetDateTime
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Government/disaster alert sources — all free and keyless, chained by
 * coverage:
 *
 *  - NWS `api.weather.gov` — US territory only; non-US returns empty.
 *  - MET Norway `metalerts` — Nordics + Meteoalarm-participating Europe.
 *  - GDACS (UN/EU JRC) — worldwide disaster-level alerts (tropical cyclones,
 *    floods, volcanoes, major quakes). Orange/Red within ~800 km only; this
 *    is what covers countries like Mexico whose national services publish no
 *    public machine-readable advisory feed.
 */
object WeatherAlerts {

    private const val UA = "NiceTide/1.0 (tide app)"

    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): List<Advisory> {
        val out = mutableListOf<Advisory>()
        runCatching { out += nws(http, json, lat, lon) }
        runCatching { out += metNo(http, json, lat, lon) }
        runCatching { out += gdacs(http, lat, lon) }
        return out.distinctBy { it.event + it.source }.take(4)
    }

    // ---------------- NWS (US) ----------------

    private fun nws(http: OkHttpClient, json: Json, lat: Double, lon: Double): List<Advisory> {
        val req = Request.Builder()
            .url("https://api.weather.gov/alerts/active?point=$lat,$lon")
            .header("User-Agent", UA)
            .header("Accept", "application/geo+json")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            return root["features"]?.jsonArray?.mapNotNull { f ->
                val p = f.jsonObject["properties"]?.jsonObject ?: return@mapNotNull null
                val event = p["event"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val id = p["id"]?.jsonPrimitive?.contentOrNull ?: ""
                Advisory(
                    event = event,
                    severity = p["severity"]?.jsonPrimitive?.contentOrNull ?: "",
                    url = nwsUrl(p, id),
                    source = "NWS",
                    headline = p["headline"]?.jsonPrimitive?.contentOrNull ?: "",
                    description = p["description"]?.jsonPrimitive?.contentOrNull
                        ?: "",
                    instruction = p["instruction"]?.jsonPrimitive?.contentOrNull
                        ?: "",
                    areaDesc = p["areaDesc"]?.jsonPrimitive?.contentOrNull ?: "",
                    senderName = p["senderName"]?.jsonPrimitive?.contentOrNull
                        ?: "",
                    onsetMillis = isoMillis(
                        p["onset"]?.jsonPrimitive?.contentOrNull),
                    expiresMillis = isoMillis(
                        p["expires"]?.jsonPrimitive?.contentOrNull),
                    certainty = p["certainty"]?.jsonPrimitive?.contentOrNull
                        ?: "",
                    urgency = p["urgency"]?.jsonPrimitive?.contentOrNull ?: "",
                )
            }?.take(4) ?: emptyList()
        }
    }

    /**
     * Best public URL for an NWS alert: the formatted text-product page built
     * from the AWIPS identifier ("CFWSGX" → product CFW, office SGX); falls
     * back to the CAP record, then the API URL itself.
     */
    private fun nwsUrl(p: kotlinx.serialization.json.JsonObject, id: String): String {
        val awips = p["parameters"]?.jsonObject
            ?.get("AWIPSidentifier")?.jsonArray?.firstOrNull()
            ?.jsonPrimitive?.contentOrNull
        if (awips != null && awips.length == 6) {
            val product = awips.substring(0, 3)
            val office = awips.substring(3, 6)
            return "https://forecast.weather.gov/product.php" +
                "?site=$office&issuedby=$office&product=$product" +
                "&format=CI&version=1&glossary=0"
        }
        val capId = id.removePrefix("https://api.weather.gov/alerts/")
        if (capId.startsWith("urn:oid:"))
            return "https://alerts.weather.gov/cap/wwacapget.php?x=$capId"
        return id
    }

    // ---------------- MET Norway (Europe) ----------------

    private fun metNo(http: OkHttpClient, json: Json, lat: Double, lon: Double): List<Advisory> {
        val req = Request.Builder()
            .url("https://api.met.no/weatherapi/metalerts/2.0/current.json" +
                "?lang=en&lat=$lat&lon=$lon")
            .header("User-Agent", UA)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            return root["features"]?.jsonArray?.mapNotNull { f ->
                val p = f.jsonObject["properties"]?.jsonObject ?: return@mapNotNull null
                val event = p["eventAwarenessName"]?.jsonPrimitive?.contentOrNull
                    ?: p["title"]?.jsonPrimitive?.contentOrNull
                    ?: p["event"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val url = p["web"]?.jsonPrimitive?.contentOrNull
                    ?: p["resources"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("uri")?.jsonPrimitive?.contentOrNull
                    ?: ""
                Advisory(
                    event = event.replaceFirstChar { it.titlecase() },
                    severity = p["severity"]?.jsonPrimitive?.contentOrNull ?: "",
                    url = url,
                    source = "MET",
                    headline = p["title"]?.jsonPrimitive?.contentOrNull ?: "",
                    description = listOfNotNull(
                        p["description"]?.jsonPrimitive?.contentOrNull,
                        p["consequences"]?.jsonPrimitive?.contentOrNull,
                    ).joinToString("\n\n"),
                    instruction = p["instruction"]?.jsonPrimitive?.contentOrNull
                        ?: "",
                    areaDesc = p["area"]?.jsonPrimitive?.contentOrNull ?: "",
                )
            }?.take(3) ?: emptyList()
        }
    }

    // ---------------- GDACS (global disasters) ----------------

    private val EVENT_NAMES = mapOf(
        "TC" to "Tropical cyclone", "FL" to "Flood", "VO" to "Volcano",
        "WF" to "Wildfire", "EQ" to "Major earthquake", "DR" to "Drought",
        "TS" to "Tsunami",
    )

    private fun gdacs(http: OkHttpClient, lat: Double, lon: Double): List<Advisory> {
        val req = Request.Builder()
            .url("https://www.gdacs.org/xml/rss.xml")
            .header("User-Agent", UA)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body!!.string()
            return Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
                .findAll(body).mapNotNull { m ->
                    val item = m.groupValues[1]
                    val level = tag(item, "gdacs:alertlevel") ?: return@mapNotNull null
                    // Green = monitoring only — too noisy for the chip
                    if (level != "Orange" && level != "Red") return@mapNotNull null
                    if (tag(item, "gdacs:iscurrent") == "false") return@mapNotNull null
                    val ilat = tag(item, "geo:lat")?.toDoubleOrNull() ?: return@mapNotNull null
                    val ilon = tag(item, "geo:long")?.toDoubleOrNull() ?: return@mapNotNull null
                    if (earthKm(lat, lon, ilat, ilon) > 800) return@mapNotNull null
                    val type = tag(item, "gdacs:eventtype") ?: ""
                    val name = tag(item, "gdacs:eventname")?.takeIf { it.isNotBlank() }
                    val country = tag(item, "gdacs:country")?.takeIf { it.isNotBlank() }
                    val label = EVENT_NAMES[type] ?: "Disaster"
                    Advisory(
                        event = buildString {
                            append("$level alert: ")
                            append(name?.let { "$label $it" } ?: label)
                            country?.let { append(" · $it") }
                        },
                        severity = level,
                        url = tag(item, "link")?.replace("&amp;", "&") ?: "",
                        source = "GDACS",
                        headline = tag(item, "title") ?: "",
                        description = stripHtml(tag(item, "description") ?: ""),
                        onsetMillis = isoMillis(tag(item, "gdacs:fromdate")),
                        expiresMillis = isoMillis(tag(item, "gdacs:todate")),
                    )
                }.take(3).toList()
        }
    }

    /** ISO-8601 → epoch millis, tolerant of offsets and missing fields. */
    private fun isoMillis(s: String?): Long {
        if (s.isNullOrBlank()) return 0L
        return runCatching { OffsetDateTime.parse(s.trim()).toInstant().toEpochMilli() }
            .recoverCatching {
                LocalDateTime.parse(s.trim())
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrDefault(0L)
    }

    /** RSS descriptions ship as HTML — strip tags, decode common entities. */
    private fun stripHtml(html: String): String = html
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#0?39;", "'").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ").trim()
        .take(1500)

    private fun tag(xml: String, name: String): String? =
        Regex("<$name[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    /** Great-circle distance, km. */
    fun earthKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
