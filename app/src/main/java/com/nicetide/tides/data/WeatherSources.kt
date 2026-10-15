package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import kotlin.math.abs

/**
 * Additional verified weather providers. All keyless with a descriptive
 * User-Agent.
 *
 * Verified live (Oct 2026):
 *  - NWS api.weather.gov /points → forecastGridData: US official gridded
 *    hourly forecast (temperature, wind, sky cover, precip).
 *  - AWC aviationweather.gov /api/data/metar?bbox=… — global airport METAR
 *    observations, updated minutes-level. Used for "observed now" air temp.
 *
 * Verified unusable for forecast data: WPC (products, not point data),
 * Windy/Windfinder (paid API), Ventusky (no public API), NCEI (historical
 * archive with token — not forecasts).
 */
enum class WeatherSourceId(val label: String, val blurb: String) {
    AUTO("Auto", "Open-Meteo global model, MET Norway fallback"),
    OPEN_METEO("Open-Meteo", "Global model + marine waves, no key"),
    NWS("NWS (US)", "Official US grid forecast + MET Norway marine"),
}

object Nws {

    private const val UA = "NiceTide/1.0 (tide app)"

    private fun get(http: OkHttpClient, json: Json, url: String): JsonObject? =
        runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("Accept", "application/geo+json").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                json.parseToJsonElement(
                    resp.body?.string() ?: return@runCatching null).jsonObject
            }
        }.getOrNull()

    /** {validTime:"…/PT1H", value} series → hour-start → value. */
    private fun series(json: JsonObject?, key: String): List<Pair<Long, Double>> =
        json?.get(key)?.jsonObject?.get("values")?.jsonArray
            ?.mapNotNull { el ->
                val o = el.jsonObject
                val t = runCatching {
                    Instant.parse(o["validTime"]!!.jsonPrimitive.content
                        .substringBefore("/")).toEpochMilli()
                }.getOrNull() ?: return@mapNotNull null
                val v = o["value"]?.jsonPrimitive?.doubleOrNull
                    ?: return@mapNotNull null
                t to v
            } ?: emptyList()

    /** km/h normalizer for NWS units. */
    private fun speedToKmh(v: Double, uom: String?): Double = when {
        uom == null -> v
        uom.contains("km") -> v
        uom.contains("kt") || uom.contains("kn") -> v * 1.852
        uom.contains("m_s") || uom.contains("m/s") -> v * 3.6
        uom.contains("mi") || uom.contains("mph") -> v * 1.60934
        else -> v
    }

    private fun tempToC(v: Double, uom: String?): Double = when {
        uom == null -> v
        uom.contains("degF") || uom.contains("fahr") -> (v - 32) * 5 / 9
        else -> v
    }

    /**
     * Gridded hourly forecast for a US point — /points resolves the WFO grid,
     * /gridpoints serves quantitative series. Returns null outside NWS
     * coverage (the service answers 404 for non-US points) or on any error,
     * so callers fall through to the global chain.
     */
    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): WeatherReport? {
        val points = get(http, json,
            "https://api.weather.gov/points/%.4f,%.4f".format(lat, lon))
            ?: return null
        val gridUrl = points["properties"]?.jsonObject
            ?.get("forecastGridData")?.jsonPrimitive?.contentOrNull
            ?: return null
        val grid = get(http, json, gridUrl) ?: return null
        val props = grid["properties"]?.jsonObject ?: return null

        val tempUom = props["temperature"]?.jsonObject
            ?.get("uom")?.jsonPrimitive?.contentOrNull
        val windUom = props["windSpeed"]?.jsonObject
            ?.get("uom")?.jsonPrimitive?.contentOrNull
        val gustUom = props["windGust"]?.jsonObject
            ?.get("uom")?.jsonPrimitive?.contentOrNull

        val temps = series(props, "temperature").map { (t, v) -> t to tempToC(v, tempUom) }
        val winds = series(props, "windSpeed").map { (t, v) -> t to speedToKmh(v, windUom) }
        val gusts = series(props, "windGust").map { (t, v) -> t to speedToKmh(v, gustUom) }
        val dirs = series(props, "windDirection")
        val sky = series(props, "skyCover")
        val precip = series(props, "quantitativePrecipitation")
        if (temps.isEmpty() && winds.isEmpty()) return null

        fun at(map: List<Pair<Long, Double>>, t: Long) =
            map.minByOrNull { abs(it.first - t) }?.second

        val now = System.currentTimeMillis()
        val hourly = temps.map { (t, tempC) ->
            WeatherHour(
                millis = t,
                windKmh = at(winds, t),
                windDirDeg = at(dirs, t),
                cloudCover = at(sky, t)?.toInt(),
                waveHeightM = null,
                tempC = tempC,
            )
        }.filter { it.millis >= now - 2 * 3600_000 }.take(48)

        return WeatherReport(
            fetchedAt = now,
            airTempC = at(temps, now),
            windKmh = at(winds, now),
            windDirDeg = at(dirs, now),
            gustKmh = at(gusts, now),
            cloudCover = at(sky, now)?.toInt(),
            precipMm = at(precip, now),
            waterTempC = null,
            waveHeightM = null, waveDirDeg = null, wavePeriodS = null,
            swellHeightM = null, swellDirDeg = null,
            hourly = hourly,
            grid = emptyList(),
        )
    }

    /** Overlay Open-Meteo's marine fields + wind field onto an NWS report so
     *  the weather map overlay and sea rows still work on the NWS path. */
    fun withMarine(base: WeatherReport, marine: WeatherReport?): WeatherReport {
        marine ?: return base
        val mergedHours = base.hourly.map { h ->
            val m = marine.hourly.minByOrNull { kotlin.math.abs(it.millis - h.millis) }
            h.copy(waveHeightM = m?.waveHeightM,
                seaTempC = m?.seaTempC, swellHeightM = m?.swellHeightM,
                swellPeriodS = m?.swellPeriodS, swellDirDeg = m?.swellDirDeg,
                uvIndex = h.uvIndex ?: m?.uvIndex)
        }
        return base.copy(
            waterTempC = marine.waterTempC,
            waveHeightM = marine.waveHeightM,
            waveDirDeg = marine.waveDirDeg,
            wavePeriodS = marine.wavePeriodS,
            swellHeightM = marine.swellHeightM,
            swellDirDeg = marine.swellDirDeg,
            swellPeriodS = marine.swellPeriodS,
            windWaveHeightM = marine.windWaveHeightM,
            windWaveDirDeg = marine.windWaveDirDeg,
            windWavePeriodS = marine.windWavePeriodS,
            hourly = mergedHours,
            grid = marine.grid,
            // Open-Meteo-only atmosphere extras — fill the gaps in the
            // NWS report without overriding anything it did provide
            uvIndex = base.uvIndex ?: marine.uvIndex,
            usAqi = base.usAqi ?: marine.usAqi,
            pm25UgM3 = base.pm25UgM3 ?: marine.pm25UgM3,
            ozoneUgM3 = base.ozoneUgM3 ?: marine.ozoneUgM3,
            dustUgM3 = base.dustUgM3 ?: marine.dustUgM3,
            dewPointC = base.dewPointC ?: marine.dewPointC,
            visibilityM = base.visibilityM ?: marine.visibilityM,
            precipProbPct = base.precipProbPct ?: marine.precipProbPct,
            daily = base.daily.ifEmpty { marine.daily },
        )
    }
}

/**
 * Aviation Weather Center METARs — global airport observations. Used as the
 * "measured now" air temperature anywhere a NOAA station isn't in range.
 */
object Awc {

    data class Metar(
        val icaoId: String, val name: String?,
        val lat: Double, val lon: Double,
        val tempC: Double?, val dewpC: Double?,
        val windDirDeg: Double?, val windKmh: Double?,
        val altimHpa: Double?, val obsMillis: Long?,
    )

    fun nearest(
        http: OkHttpClient, json: Json, lat: Double, lon: Double,
        radiusDeg: Double = 0.6,
    ): Metar? = runCatching {
        val url = "https://aviationweather.gov/api/data/metar" +
            "?bbox=${lat - radiusDeg},${lon - radiusDeg}," +
            "${lat + radiusDeg},${lon + radiusDeg}&format=json&hours=4"
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = json.parseToJsonElement(
                resp.body?.string() ?: return null).jsonArray
            arr.mapNotNull { el ->
                val o = el.jsonObject
                val slat = o["lat"]?.jsonPrimitive?.doubleOrNull
                    ?: return@mapNotNull null
                val slon = o["lon"]?.jsonPrimitive?.doubleOrNull
                    ?: return@mapNotNull null
                Metar(
                    icaoId = o["icaoId"]?.jsonPrimitive?.contentOrNull ?: "?",
                    name = o["name"]?.jsonPrimitive?.contentOrNull,
                    lat = slat, lon = slon,
                    tempC = o["temp"]?.jsonPrimitive?.doubleOrNull,
                    dewpC = o["dewp"]?.jsonPrimitive?.doubleOrNull,
                    windDirDeg = o["wdir"]?.jsonPrimitive?.doubleOrNull,
                    windKmh = o["wspd"]?.jsonPrimitive?.doubleOrNull
                        ?.times(1.852),   // knots → km/h
                    altimHpa = o["altim"]?.jsonPrimitive?.doubleOrNull,
                    obsMillis = o["obsTime"]?.jsonPrimitive?.contentOrNull
                        ?.toLongOrNull()?.times(1000),
                )
            }.minByOrNull {
                NoaaCoOps.distanceKm(lat, lon, it.lat, it.lon)
            }
        }
    }.getOrNull()
}
