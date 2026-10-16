package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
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
 *  - ECCC `weather.gc.ca` point alerts — Canada; the feed resolves the
 *    coordinate itself and 404s outside Canada.
 *  - Met Office via Meteoalarm UK feed — UK points (CAP documents carry
 *    area polygons, so genuine point matching).
 *  - MET Norway `metalerts` — Nordics + Meteoalarm-participating Europe
 *    (skipped for UK, which the dedicated Met Office path covers).
 *  - BOM `bom.gov.au` per-state warning RSS — Australia, routed by state
 *    bounding box (border zones can hit two states, which is correct).
 *  - KMA `weather.go.kr` CAP index — Korea; per-product CAP documents
 *    with polygons, filtered to non-cancelled issues only.
 *  - GDACS (UN/EU JRC) — worldwide disaster-level alerts (tropical cyclones,
 *    floods, volcanoes, major quakes). Orange/Red within ~800 km only; this
 *    is what covers countries like Mexico whose national services publish no
 *    public machine-readable advisory feed.
 */
object WeatherAlerts {


    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): List<Advisory> {
        val out = mutableListOf<Advisory>()
        runCatching { out += nws(http, json, lat, lon) }
        if (inCanada(lat, lon)) runCatching { out += eccc(http, lat, lon) }
        if (inUk(lat, lon)) runCatching { out += metOffice(http, lat, lon) }
        else runCatching { out += metNo(http, json, lat, lon) }
        for (f in bomFeeds(lat, lon)) runCatching { out += bom(http, f) }
        if (inKorea(lat, lon)) runCatching { out += kma(http, lat, lon) }
        runCatching { out += gdacs(http, lat, lon) }
        return out.distinctBy { it.event + it.source }.take(4)
    }

    // ---------------- Region gates ----------------

    internal fun inCanada(lat: Double, lon: Double) =
        lat in 41.5..84.0 && lon in -141.5..-52.0

    /** Great Britain (incl. Shetland/Orkney) + Northern Ireland + Channel
     *  Islands. Kept off Ireland's south/west; Donegal's north tip is the
     *  known edge — CAP polygons downstream still self-correct it. */
    internal fun inUk(lat: Double, lon: Double): Boolean =
        (lat in 49.9..60.9 && lon in -5.9..1.9) ||   // Great Britain
            (lat in 54.0..55.3 && lon in -8.1..-5.4) || // Northern Ireland
            (lat in 49.1..49.8 && lon in -2.8..-1.8)    // Channel Islands

    internal fun inKorea(lat: Double, lon: Double) =
        lat in 32.8..39.6 && lon in 123.4..132.6

    internal data class BomFeed(val url: String, val product: String)

    private data class BomState(
        val latLo: Double, val latHi: Double,
        val lonLo: Double, val lonHi: Double,
        val product: String,
    )

    /** State bounding boxes → BOM state warning feeds. Boxes deliberately
     *  overlap borders so border towns see both states' warnings. ACT sits
     *  inside the NSW box and the NSW feed covers it. */
    private val BOM_STATES = listOf(
        BomState(-36.0, -13.0, 112.5, 129.2, "IDZ00060.warnings_wa.xml"),
        BomState(-26.2, -10.4, 128.9, 138.2, "IDZ00055.warnings_nt.xml"),
        BomState(-38.4, -25.9, 128.9, 141.2, "IDZ00057.warnings_sa.xml"),
        BomState(-29.2, -10.4, 137.8, 153.9, "IDZ00056.warnings_qld.xml"),
        BomState(-37.7, -28.9, 140.8, 153.9, "IDZ00054.warnings_nsw.xml"),
        BomState(-39.4, -33.9, 140.8, 150.2, "IDZ00059.warnings_vic.xml"),
        BomState(-43.9, -39.3, 143.6, 148.8, "IDZ00058.warnings_tas.xml"),
    )

    internal fun bomFeeds(lat: Double, lon: Double): List<BomFeed> {
        // ACT sits inside both the NSW and VIC boxes — the NSW feed covers
        // it, so short-circuit before the general box scan
        if (lat in -35.95..-35.05 && lon in 148.7..149.45)
            return listOf(BomFeed(
                "https://www.bom.gov.au/fwo/IDZ00054.warnings_nsw.xml",
                "IDZ00054.warnings_nsw.xml"))
        return BOM_STATES.mapNotNull { s ->
            if (lat in s.latLo..s.latHi && lon in s.lonLo..s.lonHi)
                BomFeed("https://www.bom.gov.au/fwo/${s.product}", s.product)
            else null
        }
    }

    // ---------------- NWS (US) ----------------

    private fun nws(http: OkHttpClient, json: Json, lat: Double, lon: Double): List<Advisory> {
        val root = fetchJsonObject(http, json,
            "https://api.weather.gov/alerts/active?point=$lat,$lon",
            headers = arrayOf("Accept" to "application/geo+json"))
            ?: return emptyList()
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
            val root = fetchJsonObject(http, json,
                "https://api.met.no/weatherapi/metalerts/2.0/current.json" +
                    "?lang=en&lat=$lat&lon=$lon") ?: return emptyList()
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

    // ---------------- ECCC (Canada) ----------------

    /** Environment Canada publishes an Atom feed per coordinate — the feed
     *  itself resolves the point to its warning regions. Quiescent feeds
     *  carry a single "No watches or warnings in effect" sentinel entry. */
    private fun eccc(http: OkHttpClient, lat: Double, lon: Double): List<Advisory> {
        val url = "https://weather.gc.ca/rss/alerts/${lat}_${lon}_e.xml"
        return parseEccc(fetchText(http, url) ?: return emptyList())
    }

    internal fun parseEccc(body: String): List<Advisory> =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
            .findAll(body).mapNotNull { m ->
                val e = m.groupValues[1]
                val title = tag(e, "title") ?: return@mapNotNull null
                if (title.contains("No watches or warnings", true))
                    return@mapNotNull null
                val cat = Regex("<category[^>]*term=\"([^\"]+)\"")
                    .find(e)?.groupValues?.get(1) ?: ""
                Advisory(
                    event = title.replace(Regex("\\s+in effect$"), ""),
                    severity = when {
                        cat.equals("Warnings", true) -> "Severe"
                        cat.equals("Watches", true) -> "Moderate"
                        else -> "Minor"
                    },
                    url = Regex("<link[^>]*href=\"([^\"]+)\"")
                        .find(e)?.groupValues?.get(1) ?: "",
                    source = "ECCC",
                    headline = title,
                    description = stripHtml(tag(e, "summary") ?: ""),
                    onsetMillis = isoMillis(tag(e, "updated")),
                    senderName = "Environment Canada",
                )
            }.take(4).toList()

    // ---------------- Met Office via Meteoalarm (UK) ----------------

    /** The UK national feed on Meteoalarm carries Met Office NSWWS
     *  warnings. Entries link out to full CAP documents; those carry
     *  `<area><polygon>` so we keep only warnings whose area actually
     *  covers the point (falls back to include when no polygon exists). */
    private fun metOffice(http: OkHttpClient, lat: Double, lon: Double): List<Advisory> {
        val body = fetchText(http,
            "https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-united-kingdom")
            ?: return emptyList()
        return meteoalarmCapLinks(body).mapNotNull { u ->
            val cap = fetchText(http, u) ?: return@mapNotNull null
            parseCap(cap, lat, lon, "Met Office", u)
        }.take(4)
    }

    /** Atom entries → CAP document links (preferring .xml hrefs). */
    internal fun meteoalarmCapLinks(body: String): List<String> =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
            .findAll(body).mapNotNull { m ->
                val hrefs = Regex("<link[^>]*href=\"([^\"]+)\"")
                    .findAll(m.groupValues[1]).map { it.groupValues[1] }.toList()
                hrefs.firstOrNull { it.endsWith(".xml") } ?: hrefs.firstOrNull()
            }.distinct().take(4).toList()

    // ---------------- BOM (Australia) ----------------

    /** Per-state RSS — items are terse titles like
     *  "16/16:45 EDT Warning to Sheep Graziers for Northern Tablelands
     *  forecast district". BOM's RSS carries no severity/polygon; the title
     *  names the affected district, which is the honest level of detail. */
    private fun bom(http: OkHttpClient, feed: BomFeed): List<Advisory> {
        val body = fetchText(http, feed.url, BOM_UA) ?: return emptyList()
        return parseBomItems(body)
    }

    internal fun parseBomItems(body: String): List<Advisory> =
        Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
            .findAll(body).mapNotNull { m ->
                val item = m.groupValues[1]
                val raw = tag(item, "title") ?: return@mapNotNull null
                val title = raw.replace(Regex("^\\d+/\\d+:\\d+\\s+\\w+\\s+"), "")
                    .replace(Regex("\\s+"), " ").trim()
                if (title.isEmpty()) return@mapNotNull null
                // lifecycle noise, same reasoning as dropping GDACS Green
                if (title.startsWith("Cancellation of", true))
                    return@mapNotNull null
                val link = tag(item, "link") ?: ""
                val area = Regex("\\bfor\\s+(.+?)(?:\\s+forecast district)?$")
                    .find(title)?.groupValues?.get(1)?.trim() ?: ""
                Advisory(
                    event = title,
                    url = if (link.startsWith("http")) link else "",
                    source = "BOM",
                    headline = title,
                    areaDesc = area,
                    onsetMillis = rfcMillis(tag(item, "pubDate")),
                    senderName = "Bureau of Meteorology",
                )
            }.take(3).toList()

    /** BOM's CDN rejects generic script UAs; a descriptive browser UA is
     *  what their public RSS expects (same approach as the tide scrapes). */
    private const val BOM_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    // ---------------- KMA (Korea) ----------------

    /** KMA publishes an RSS index of warning products; each links to a
     *  CAP-XML file. Item titles embed a 3-letter code ending in "L" for
     *  cancellations ("…Clear(WWL)") — those are skipped. The remaining
     *  newest products get fetched and polygon-matched. */
    private fun kma(http: OkHttpClient, lat: Double, lon: Double): List<Advisory> {
        val body = fetchText(http,
            "https://www.weather.go.kr/w/rss/cap/warning.do") ?: return emptyList()
        return kmaIndexLinks(body).mapNotNull { u ->
            val cap = fetchText(http, u) ?: return@mapNotNull null
            parseCap(cap, lat, lon, "KMA", "https://www.kma.go.kr/neng/forecast/warning.do")
        }.distinctBy { it.event }.take(4)
    }

    /** RSS index → CAP links for non-cancelled products only. Item codes
     *  ending in "L" are cancellations ("…Clear(WWL)"). */
    internal fun kmaIndexLinks(body: String): List<String> =
        Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
            .findAll(body).mapNotNull { m ->
                val item = m.groupValues[1]
                val code = Regex("\\(([A-Z]{3})\\)")
                    .find(item)?.groupValues?.get(1) ?: return@mapNotNull null
                if (code.endsWith("L")) return@mapNotNull null
                tag(item, "link")
            // product types interleave (wind/wave/rain each have their own
            // series) — a wide window gets the newest issuance of each
            }.take(8).toList()

    // ---------------- Shared CAP parsing ----------------

    /** Parse a CAP 1.2 document → one advisory per English-language
     *  `<info>` block whose areas contain the point (all areas when the
     *  document publishes no polygons). */
    internal fun parseCap(cap: String, lat: Double, lon: Double,
                         source: String, urlFallback: String): Advisory? {
        val infos = Regex("<info>(.*?)</info>", RegexOption.DOT_MATCHES_ALL)
            .findAll(cap).map { it.groupValues[1] }.toList()
        val en = infos.firstOrNull { info ->
            tag(info, "language")?.contains("en") != false
        } ?: return null
        val areas = Regex("<area>(.*?)</area>", RegexOption.DOT_MATCHES_ALL)
            .findAll(en).map { it.groupValues[1] }.toList()
        val polys = areas.mapNotNull { tag(it, "polygon") }
        if (polys.isNotEmpty() && polys.none { pointInPolygon(lat, lon, it) })
            return null
        val expires = isoMillis(tag(en, "expires"))
        // indexes list recent issuances, not live status — an expired CAP
        // is dead info on the chip (the sheet still stamps "expired" for
        // races between fetch and render)
        if (expires in 1..System.currentTimeMillis()) return null
        val event = tag(en, "event") ?: return null
        val web = tag(en, "web")?.takeIf { it.startsWith("http") } ?: urlFallback
        return Advisory(
            event = event,
            severity = tag(en, "severity") ?: "",
            url = web,
            source = source,
            headline = tag(en, "headline") ?: event,
            description = stripHtml(tag(en, "description") ?: ""),
            instruction = stripHtml(tag(en, "instruction") ?: ""),
            areaDesc = areas.mapNotNull { tag(it, "areaDesc") }
                .distinct().joinToString("; "),
            senderName = tag(cap, "senderName") ?: tag(cap, "sender") ?: "",
            onsetMillis = isoMillis(tag(en, "onset") ?: tag(en, "effective")),
            expiresMillis = expires,
            certainty = tag(en, "certainty") ?: "",
            urgency = tag(en, "urgency") ?: "",
        )
    }

    /** Point-in-polygon on "lat,lon lat,lon …" CAP polygons (even-odd). */
    internal fun pointInPolygon(lat: Double, lon: Double, polygon: String): Boolean {
        val pts = polygon.trim().split(Regex("\\s+")).mapNotNull { p ->
            val c = p.split(",")
            if (c.size < 2) null else {
                val a = c[0].toDoubleOrNull(); val o = c[1].toDoubleOrNull()
                if (a != null && o != null) a to o else null
            }
        }
        if (pts.size < 3) return false
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val (ai, oi) = pts[i]; val (aj, oj) = pts[j]
            if ((oi > lon) != (oj > lon) &&
                lat < (aj - ai) * (lon - oi) / (oj - oi) + ai) inside = !inside
            j = i
        }
        return inside
    }

    /** RFC-822/1123 date → millis (RSS pubDate). */
    private fun rfcMillis(s: String?): Long = s?.let {
        runCatching {
            java.time.ZonedDateTime.parse(it.trim(),
                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
        }.getOrNull()
    } ?: 0L

    // ---------------- GDACS (global disasters) ----------------

    private val EVENT_NAMES = mapOf(
        "TC" to "Tropical cyclone", "FL" to "Flood", "VO" to "Volcano",
        "WF" to "Wildfire", "EQ" to "Major earthquake", "DR" to "Drought",
        "TS" to "Tsunami",
    )

    private fun gdacs(http: OkHttpClient, lat: Double, lon: Double): List<Advisory> {
        val body = fetchText(http, "https://www.gdacs.org/xml/rss.xml")
            ?: return emptyList()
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
