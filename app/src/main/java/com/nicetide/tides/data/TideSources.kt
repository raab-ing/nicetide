package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Additional verified tide providers wired into the repository's fallback
 * chain. Each client is keyless unless noted, returns the shared models, and
 * carries no usage restrictions beyond a descriptive User-Agent.
 *
 * Verified live (Oct 2026):
 *  - NOAA CO-OPS  api.tidesandcurrents.noaa.gov — official hilo predictions,
 *    ~3500 stations (US + territories + published subordinate stations).
 *  - UKHO Admiralty Tidal API — official UKHO feed; requires the free
 *    subscription key users paste in Settings (Ocp-Apim-Subscription-Key).
 *
 * Verified unusable: CHS IWLS (service unreachable, water-levels only),
 * tides.net / tideking.com (403 bot-wall), saltwatertides.com (406),
 * tides4fishing.com (commercial API only), windfinder/windy (no free
 * tide API).
 */
enum class TideSourceId(val label: String, val blurb: String) {
    AUTO("Auto", "Best coverage — site table, then official feeds"),
    FORECAST("Tide-Forecast", "30-day table with moon & marine weather"),
    NOAA("NOAA", "Official US CO-OPS predictions"),
    UKHO("UK Hydrographic", "Official UK port predictions (needs free key)"),
    SLACKWATER("Openwaters", "Open harmonic-constituent API, ~20k stations"),
}

object NoaaCoOps {

    private const val BASE = "https://api.tidesandcurrents.noaa.gov"

    data class Station(
        val id: String, val name: String,
        val lat: Double, val lon: Double,
        val state: String?, val type: String?,
        val tzCorr: Double?,
        /** ADCP depth bin — only set on current-prediction stations; the
         *  datagetter refuses `product=currents` without `bin=` this. */
        val currBin: Int? = null,
    )

    private val indexLock = Any()
    private var predIndex: List<Station>? = null
    private var obsIndex: List<Station>? = null
    private var currIndex: List<Station>? = null

    /** km between two points (haversine). */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2).pow(2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    /**
     * Nearest prediction/observation station to [lat],[lon]. The mdapi
     * `stations.json` endpoint ignores lat/lon/radius (returns all stations
     * sorted by id — the old temp path silently read Nawiliwili, Hawaii for
     * every location), so the full index is fetched once, disk-cached for a
     * month, and filtered client-side.
     */
    fun nearest(
        http: OkHttpClient, json: Json, cacheDir: File,
        lat: Double, lon: Double, predictions: Boolean,
    ): Station? {
        val idx = index(http, json, cacheDir,
            if (predictions) "tidepredictions" else "waterlevels")
            ?: return null
        var best: Station? = null
        var bestKm = Double.MAX_VALUE
        for (s in idx) {
            val d = distanceKm(lat, lon, s.lat, s.lon)
            if (d < bestKm) { bestKm = d; best = s }
        }
        return best?.let { it to (bestKm) }?.takeIf {
            // beyond ~200 km a "nearest" prediction station is misleading —
            // the constituent station can be in a different tidal regime
            it.second <= if (predictions) 200.0 else 400.0
        }?.first
    }

    fun stationDistanceKm(station: Station, lat: Double, lon: Double) =
        distanceKm(lat, lon, station.lat, station.lon)

    /** Full prediction-station index for the Station Atlas — same cached
     *  list `nearest` filters (~3,500 stations, disk-cached a month). */
    fun stations(
        http: OkHttpClient, json: Json, cacheDir: File,
    ): List<Station>? = index(http, json, cacheDir, "tidepredictions")

    private fun index(
        http: OkHttpClient, json: Json, cacheDir: File, type: String,
    ): List<Station>? {
        val mem = when (type) {
            "tidepredictions" -> predIndex
            "currentpredictions" -> currIndex
            else -> obsIndex
        }
        if (mem != null) return mem
        val file = File(cacheDir, "noaa_${type}_stations.json")
        synchronized(indexLock) {
            (when (type) {
                "tidepredictions" -> predIndex
                "currentpredictions" -> currIndex
                else -> obsIndex
            })?.let { return it }
            // disk cache is good for a month — stations rarely move
            val fromDisk = runCatching {
                if (file.exists() &&
                    System.currentTimeMillis() - file.lastModified() <
                        30L * 24 * 3600_000
                ) parseStations(json, file.readText()) else null
            }.getOrNull()
            val idx = fromDisk ?: run {
                val body = fetchText(http,
                    "$BASE/mdapi/prod/webapi/stations.json?type=$type")
                    ?: return null
                runCatching { file.writeText(body) }
                parseStations(json, body)
            } ?: return null
            when (type) {
                "tidepredictions" -> predIndex = idx
                "currentpredictions" -> currIndex = idx
                else -> obsIndex = idx
            }
            return idx
        }
    }

    private fun parseStations(json: Json, body: String): List<Station>? =
        runCatching {
            json.parseToJsonElement(body).jsonObject["stations"]?.jsonArray
                ?.mapNotNull { el ->
                    val o = el.jsonObject
                    val id = o["id"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    Station(
                        id = id,
                        name = o["name"]?.jsonPrimitive?.contentOrNull ?: id,
                        lat = o["lat"]?.jsonPrimitive?.doubleOrNull
                            ?: return@mapNotNull null,
                        lon = o["lng"]?.jsonPrimitive?.doubleOrNull
                            ?: return@mapNotNull null,
                        state = o["state"]?.jsonPrimitive?.contentOrNull,
                        type = o["type"]?.jsonPrimitive?.contentOrNull,
                        tzCorr = o["timezonecorr"]?.jsonPrimitive
                            ?.contentOrNull?.toDoubleOrNull(),
                        currBin = o["currbin"]?.jsonPrimitive
                            ?.contentOrNull?.toIntOrNull(),
                    )
                }
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Nearest current-prediction station to [lat],[lon]. Currents are
     *  hyperlocal — a harbor mouth 60 km away tells you nothing about the
     *  beach 5 km north — so the cap is deliberately tighter than tides'. */
    fun nearestCurrent(
        http: OkHttpClient, json: Json, cacheDir: File,
        lat: Double, lon: Double, maxKm: Double = 50.0,
    ): Pair<Station, Double>? {
        val idx = index(http, json, cacheDir, "currentpredictions")
            ?: return null
        var best: Station? = null
        var bestKm = Double.MAX_VALUE
        for (s in idx) {
            if (s.currBin == null) continue
            val d = distanceKm(lat, lon, s.lat, s.lon)
            if (d < bestKm) { bestKm = d; best = s }
        }
        return best?.takeIf { bestKm <= maxKm }?.let { it to bestKm }
    }

    /**
     * Slack / max-flood / max-ebb events for [station] covering the window.
     * `interval=MAX_SLACK` gives exactly those turning points; `bin=` is the
     * station's ADCP depth bin (from the index's `currbin`, usually 1).
     * `Velocity_Major` is signed knots — ebb runs negative, so its direction
     * is the ebb dir, not the flood dir mirrored.
     */
    fun fetchCurrents(
        http: OkHttpClient, json: Json,
        station: Station,
        startMillis: Long, endMillis: Long,
    ): List<CurrentEvent>? {
        val bin = station.currBin ?: return null
        return runCatching {
            val fmt = DateTimeFormatter.ofPattern("yyyyMMdd")
            val begin = Instant.ofEpochMilli(startMillis)
                .atOffset(ZoneOffset.UTC).toLocalDate().format(fmt)
            val end = Instant.ofEpochMilli(endMillis)
                .atOffset(ZoneOffset.UTC).toLocalDate().format(fmt)
            val url = "$BASE/api/prod/datagetter?begin_date=$begin" +
                "&end_date=$end&station=${station.id}" +
                "&product=currents_predictions&bin=$bin" +
                "&units=english&time_zone=gmt&format=json&interval=MAX_SLACK"
            val body = fetchText(http, url) ?: return null
            parseCurrents(json, body)
        }.getOrNull()
    }

    /** Parse a `currents_predictions` response — split out so unit tests
     *  can feed a saved fixture without HTTP. */
    internal fun parseCurrents(json: Json, body: String): List<CurrentEvent>? =
        runCatching {
            val cp = json.parseToJsonElement(body).jsonObject
                .get("current_predictions")?.jsonObject?.get("cp")?.jsonArray
                ?: return null
            cp.mapNotNull { el ->
                val o = el.jsonObject
                val type = when (o["Type"]?.jsonPrimitive?.contentOrNull) {
                    "slack" -> CurrentType.SLACK
                    "flood" -> CurrentType.FLOOD
                    "ebb" -> CurrentType.EBB
                    else -> return@mapNotNull null
                }
                val t = runCatching {
                    // "2026-10-15 01:01" — space-separated GMT wall time
                    LocalDateTime.parse(o["Time"]!!.jsonPrimitive.content
                        .replace(' ', 'T'))
                        .toInstant(ZoneOffset.UTC).toEpochMilli()
                }.getOrNull() ?: return@mapNotNull null
                val kn = o["Velocity_Major"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val dir = when (type) {
                    CurrentType.FLOOD -> o["meanFloodDir"]
                    CurrentType.EBB -> o["meanEbbDir"]
                    CurrentType.SLACK -> null
                }?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                CurrentEvent(type, t, kotlin.math.abs(kn), dir)
            }.sortedBy { it.epochMillis }.takeIf { it.isNotEmpty() }
        }.getOrNull()

    /** US state → IANA zone for DST-correct wall times. NOAA's tide station
     *  roster is US territories + a handful of published foreign ports; the
     *  longitude fallback covers the stragglers. */
    internal fun zoneIdFor(state: String?, lon: Double): ZoneId = when (state) {
        "CA", "OR", "WA", "NV" -> ZoneId.of("America/Los_Angeles")
        "TX", "LA", "MS", "AL" -> ZoneId.of("America/Chicago")
        "FL", "GA", "SC", "NC", "VA", "MD", "DE", "NJ", "NY", "CT", "RI",
        "MA", "NH", "ME", "PA", "DC" -> ZoneId.of("America/New_York")
        "HI" -> ZoneId.of("Pacific/Honolulu")
        "AK" -> ZoneId.of("America/Anchorage")
        "PR", "VI" -> ZoneId.of("America/Puerto_Rico")
        "GU", "MP" -> ZoneId.of("Pacific/Guam")
        "AS" -> ZoneId.of("Pacific/Pago_Pago")
        else -> ZoneId.of("America/Hermosillo").takeIf { lon in -120.0..-100.0 }
            ?: ZoneOffset.ofTotalSeconds(
                (Math.round(lon / 15.0) * 3600).toInt())
    }

    data class Result(
        val events: List<TideEvent>,
        val station: Station,
        val zone: ZoneId,
        val distanceKm: Double,
    )

    /**
     * High/low extremes for [station] covering [startMillis, endMillis].
     * `time_zone=gmt` returns exact instants (no DST ambiguity); the wall
     * time for day grouping comes from the station's zone.
     */
    fun fetchExtremes(
        http: OkHttpClient, json: Json,
        station: Station, distanceKm: Double,
        startMillis: Long, endMillis: Long,
    ): Result? = runCatching {
        val fmt = DateTimeFormatter.ofPattern("yyyyMMdd")
        val begin = Instant.ofEpochMilli(startMillis)
            .atOffset(ZoneOffset.UTC).toLocalDate().format(fmt)
        val end = Instant.ofEpochMilli(endMillis)
            .atOffset(ZoneOffset.UTC).toLocalDate().format(fmt)
        val url = "$BASE/api/prod/datagetter?begin_date=$begin&end_date=$end" +
            "&station=${station.id}&product=predictions&datum=MLLW" +
            "&units=metric&time_zone=gmt&interval=hilo&format=json"
        val root = fetchJsonObject(http, json, url) ?: return null
            val zone = zoneIdFor(station.state, station.lon)
            val events = root["predictions"]?.jsonArray?.mapNotNull { el ->
                val o = el.jsonObject
                val t = runCatching {
                    // NOAA's "t" is "2026-10-11 04:54" — space, not ISO 'T'
                    LocalDateTime.parse(o["t"]!!.jsonPrimitive.content
                        .replace(' ', 'T'))
                        .toInstant(ZoneOffset.UTC).toEpochMilli()
                }.getOrNull() ?: return@mapNotNull null
                val v = o["v"]?.jsonPrimitive?.doubleOrNull
                    ?: return@mapNotNull null
                val type = when (o["type"]?.jsonPrimitive?.contentOrNull) {
                    "H" -> TideType.HIGH
                    "L" -> TideType.LOW
                    else -> return@mapNotNull null
                }
                TideEvent(type, t, v)
            }?.sortedBy { it.epochMillis } ?: return null
            if (events.size < 4) return null
            Result(events, station, zone, distanceKm)
    }.getOrNull()

    /** Assemble a [TideData] — sun/moon synthesized like the other
     *  table-less sources (SolarMath + lunar age anchor). */
    fun toTideData(
        r: Result, slug: String, locName: String,
        queryLat: Double, queryLon: Double,
        weather: List<WeatherPeriod> = emptyList(),
    ): TideData = extremesToTideData(
        r.events, r.zone, slug, locName,
        queryLat, queryLon,
        source = "NOAA ${r.station.name}",
        weather = weather,
    )

    /**
     * Latest observation product (water_temperature / air_temperature) at a
     * water-levels station — returns Celsius.
     */
    fun latestObservation(
        http: OkHttpClient, json: Json, stationId: String, product: String,
    ): Double? = runCatching {
        fetchJsonObject(http, json,
            "$BASE/api/prod/datagetter?date=latest&station=$stationId" +
                "&product=$product&units=metric&format=json")
            ?.get("data")?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("v")?.jsonPrimitive?.contentOrNull
            ?.toDoubleOrNull()
    }.getOrNull()

    /**
     * Latest measured water level (meters above MLLW) with its timestamp —
     * same datum as the hilo predictions, so obs-minus-predicted is a real
     * residual. Null when the station reports nothing.
     */
    fun latestWaterLevel(
        http: OkHttpClient, json: Json, stationId: String,
    ): Pair<Double, Long>? = runCatching {
        val o = fetchJsonObject(http, json,
            "$BASE/api/prod/datagetter?date=latest&station=$stationId" +
                "&product=water_level&datum=MLLW&units=metric" +
                "&time_zone=gmt&format=json")
            ?.get("data")?.jsonArray?.firstOrNull()?.jsonObject
            ?: return@runCatching null
        val v = o["v"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            ?: return@runCatching null
        val t = runCatching {
            LocalDateTime.parse(
                o["t"]!!.jsonPrimitive.content.replace(' ', 'T'))
                .toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(0L)
        v to t
    }.getOrNull()

    /**
     * Hourly measured water levels for the last [hours] at [stationId] —
     * (millis, meters-above-MLLW) pairs, time-ascending. Same datum as the
     * hilo predictions, so the series overlays the predicted curve and its
     * residual is a real surge/setup signal. Null on any failure.
     */
    fun waterLevelSeries(
        http: OkHttpClient, json: Json, stationId: String, days: Int = 2,
    ): List<Pair<Long, Double>>? = runCatching {
        // `range=` is silently ignored by this product — begin/end dates
        // (GMT) are the reliable window: today + the day before
        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        val arr = fetchJsonObject(http, json,
            "$BASE/api/prod/datagetter?" +
                "begin_date=${today.minusDays(days.toLong() - 1).format(fmt)}" +
                "&end_date=${today.format(fmt)}" +
                "&station=$stationId&product=water_level&datum=MLLW" +
                "&units=metric&time_zone=gmt&interval=h&format=json")
            ?.get("data")?.jsonArray ?: return@runCatching null
        arr.mapNotNull { el ->
            val o = el.jsonObject
            val v = o["v"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                ?: return@mapNotNull null
            val t = runCatching {
                LocalDateTime.parse(
                    o["t"]!!.jsonPrimitive.content.replace(' ', 'T'))
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull() ?: return@mapNotNull null
            t to v
        }.sortedBy { it.first }
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}

/** Events → [TideData] shared by NOAA/UKHO: sun times from SolarMath, day
 *  grouping in [zone]. */
internal fun extremesToTideData(
    events: List<TideEvent>, zone: ZoneId,
    slug: String, locName: String,
    queryLat: Double, queryLon: Double,
    source: String,
    weather: List<WeatherPeriod> = emptyList(),
): TideData {
    val offset = zone.rules.getOffset(Instant.now())
    val byDay = events.groupBy {
        Instant.ofEpochMilli(it.epochMillis).atZone(zone).toLocalDate()
    }
    val days = byDay.entries.sortedBy { it.key }.map { (date, evs) ->
        val sunrise = SolarMath.sunTime(date, queryLat, queryLon,
            SolarMath.ZENITH_SUN, rising = true, offset)
        val sunset = SolarMath.sunTime(date, queryLat, queryLon,
            SolarMath.ZENITH_SUN, rising = false, offset)
        val (moonrise, moonset) = SolarMath.moonTimes(date, queryLat, queryLon, offset)
        val age = SolarMath.lunarAge(date)
        DayTides(
            date = date.toString(),
            events = evs,
            sunrise = sunrise?.let {
                date.atTime(it).toEpochSecond(offset) * 1000 },
            sunset = sunset?.let {
                date.atTime(it).toEpochSecond(offset) * 1000 },
            moonrise = moonrise,
            moonset = moonset,
            moonPhase = MoonPhase.fromAge(age),
            moonIllumination = MoonPhase.illumFromAge(age),
            moonAgeDays = age.toInt(),
        )
    }
    return TideData(
        locationSlug = slug,
        locationName = locName,
        utcOffsetHours = offset.totalSeconds / 3600.0,
        fetchedAt = System.currentTimeMillis(),
        days = days,
        weather = weather,
        latitude = queryLat,
        longitude = queryLon,
        source = source,
    )
}

/**
 * UK Hydrographic Office — Admiralty Tidal API. The official UK feed;
 * requires a free subscription key from the Admiralty developer portal,
 * which the user pastes in Settings → Data sources. Without a key the
 * source stays dormant (no request is ever attempted).
 */
object UkhoAdmiralty {

    private const val BASE = "https://admiraltyapi.azure-api.net/uktidalapi/api/V1"
    private var stationIndex: List<NoaaCoOps.Station>? = null

    fun nearest(
        http: OkHttpClient, json: Json, cacheDir: File,
        lat: Double, lon: Double, key: String,
    ): NoaaCoOps.Station? {
        val idx = stationIndex ?: run {
            val file = File(cacheDir, "ukho_stations.json")
            val fromDisk = runCatching {
                if (file.exists() &&
                    System.currentTimeMillis() - file.lastModified() <
                        30L * 24 * 3600_000
                ) parse(json, file.readText()) else null
            }.getOrNull()
            val idx = fromDisk ?: run {
                val body = fetchText(http, "$BASE/Stations",
                    headers = arrayOf("Ocp-Apim-Subscription-Key" to key))
                    ?: return null
                runCatching { file.writeText(body) }
                parse(json, body)
            } ?: return null
            stationIndex = idx
            idx
        }
        return idx.minByOrNull {
            NoaaCoOps.distanceKm(lat, lon, it.lat, it.lon)
        }?.takeIf {
            NoaaCoOps.distanceKm(lat, lon, it.lat, it.lon) <= 400.0
        }
    }

    private fun parse(json: Json, body: String): List<NoaaCoOps.Station>? =
        runCatching {
            json.parseToJsonElement(body).jsonArray.mapNotNull { el ->
                val o = el.jsonObject
                NoaaCoOps.Station(
                    id = o["Id"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null,
                    name = o["Name"]?.jsonPrimitive?.contentOrNull ?: "UK port",
                    lat = o["Latitude"]?.jsonPrimitive?.doubleOrNull
                        ?: return@mapNotNull null,
                    lon = o["Longitude"]?.jsonPrimitive?.doubleOrNull
                        ?: return@mapNotNull null,
                    state = o["Country"]?.jsonPrimitive?.contentOrNull,
                    type = null,
                    tzCorr = null,
                )
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * 7-day high/low events for [stationId] — `/Stations/{id}/TidalEvents`.
     * Times are local wall times at the port; UKHO serves them ISO8601.
     */
    fun fetchExtremes(
        http: OkHttpClient, json: Json,
        stationId: String, key: String, days: Int = 7,
    ): List<TideEvent>? = runCatching {
        val body = fetchText(http,
            "$BASE/Stations/$stationId/TidalEvents?duration=$days",
            headers = arrayOf("Ocp-Apim-Subscription-Key" to key))
            ?: return null
        json.parseToJsonElement(body).jsonArray
                .mapNotNull { el ->
                    val o = el.jsonObject
                    val type = when (
                        o["EventType"]?.jsonPrimitive?.contentOrNull) {
                        "HighWater" -> TideType.HIGH
                        "LowWater" -> TideType.LOW
                        else -> return@mapNotNull null
                    }
                    val t = runCatching {
                        // DateTime carries the port's local offset
                        java.time.OffsetDateTime.parse(
                            o["DateTime"]!!.jsonPrimitive.content)
                            .toInstant().toEpochMilli()
                    }.getOrNull() ?: return@mapNotNull null
                    val h = (o["Height"]?.jsonPrimitive?.doubleOrNull
                        ?: o["HeightInMetres"]?.jsonPrimitive?.doubleOrNull)
                        ?: return@mapNotNull null
                    TideEvent(type, t, h)
                }.sortedBy { it.epochMillis }.takeIf { it.size >= 4 }
    }.getOrNull()
}
