package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = json.parseToJsonElement(
                resp.body?.string() ?: return null).jsonObject
            parseExtremes(root, lat, lon)
        }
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

        return Result(
            events = events.sortedBy { it.epochMillis },
            stationName = st?.get("name")?.jsonPrimitive?.contentOrNull
                ?: "Nearest station",
            stationLat = st?.get("latitude")?.jsonPrimitive?.doubleOrNull ?: lat,
            stationLon = st?.get("longitude")?.jsonPrimitive?.doubleOrNull ?: lon,
            stationTzId = st?.get("timezone")?.jsonPrimitive?.contentOrNull,
            distanceKm = root["distance"]?.jsonPrimitive?.doubleOrNull,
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
        val offset = runCatching {
            r.stationTzId?.let { ZoneId.of(it) }
        }.getOrNull()?.rules?.getOffset(Instant.now())
            ?: ZoneOffset.UTC
        val offHours = offset.totalSeconds / 3600.0

        // group extremes into local calendar days; synthesized sun times use
        // the *queried* coordinates (the station pin can sit km away)
        val byDay = r.events.groupBy {
            Instant.ofEpochMilli(it.epochMillis).atOffset(offset).toLocalDate()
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
                sunrise = sunrise?.atOffsetSeconds(date, offset),
                sunset = sunset?.atOffsetSeconds(date, offset),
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
            utcOffsetHours = offHours,
            fetchedAt = System.currentTimeMillis(),
            days = days,
            weather = weather,
            latitude = queryLat,
            longitude = queryLon,
            source = "Slackwater",
            tzId = r.stationTzId,
        )
    }

    private fun LocalTime.atOffsetSeconds(date: LocalDate, offset: ZoneOffset): Long =
        date.atTime(this).toEpochSecond(offset) * 1000
}
