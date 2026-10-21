package com.nicetide.tides.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.time.LocalDateTime
import java.time.ZoneOffset

/** One merged hourly sample (wind + cloud + wave) for the forecast strip. */
@Serializable
data class WeatherHour(
    val millis: Long,
    val windKmh: Double?, val windDirDeg: Double?, val cloudCover: Int?,
    val waveHeightM: Double?,
    val tempC: Double? = null,
    val seaTempC: Double? = null,
    val swellHeightM: Double? = null,
    val uvIndex: Double? = null,
    val precipProbPct: Int? = null,
    val humidityPct: Int? = null,
    val dewPointC: Double? = null,
    val visibilityM: Double? = null,
    val swellPeriodS: Double? = null,
    val swellDirDeg: Double? = null,
    /** WMO weather code for the hour — condition icons in forecast strips. */
    val code: Int? = null,
)

/** A nearby grid sample for the map's overlays. `millis` ties the point to
 *  an hour in the forecast series so overlays can be time-scrubbed. */
@Serializable
data class WeatherGridPoint(
    val lat: Double, val lon: Double,
    val windKmh: Double?, val windDirDeg: Double?, val waveHeightM: Double?,
    val millis: Long = 0L,
    val tempC: Double? = null,
    val seaTempC: Double? = null,
    val swellHeightM: Double? = null,
    val cloudCover: Int? = null,
    val uvIndex: Double? = null,
    val feelsLikeC: Double? = null,
    val humidityPct: Int? = null,
    val visibilityM: Double? = null,
    val pressureMsl: Double? = null,
    val usAqi: Double? = null,
)

@Serializable
data class WeatherReport(
    val fetchedAt: Long,
    val airTempC: Double?, val windKmh: Double?, val windDirDeg: Double?,
    val gustKmh: Double?, val cloudCover: Int?, val precipMm: Double?,
    val waterTempC: Double?, val waveHeightM: Double?, val waveDirDeg: Double?,
    val wavePeriodS: Double?, val swellHeightM: Double?, val swellDirDeg: Double?,
    val swellPeriodS: Double? = null,
    val windWaveHeightM: Double? = null,
    val windWaveDirDeg: Double? = null,
    val windWavePeriodS: Double? = null,
    val hourly: List<WeatherHour>,
    val grid: List<WeatherGridPoint>,
    // atmosphere extras — UV and air quality come from Open-Meteo's free
    // air-quality endpoint; merged onto NWS/MET Norway reports too
    val uvIndex: Double? = null,
    val usAqi: Double? = null,
    val pm25UgM3: Double? = null,
    val ozoneUgM3: Double? = null,
    val dustUgM3: Double? = null,
    val feelsLikeC: Double? = null,
    val humidityPct: Int? = null,
    val dewPointC: Double? = null,
    val visibilityM: Double? = null,
    val pressureMsl: Double? = null,
    val precipProbPct: Int? = null,
    /** 7-day outlook rows — day starts are station-local strings; callers
     *  group them into wall-clock days as needed. */
    val daily: List<DailyWeather> = emptyList(),
    /** Marine daily aggregates — empty where the marine model has no
     *  coverage (inland), so modules must omit rather than fake calm. */
    val marineDaily: List<MarineDay> = emptyList(),
)

/** One outlook day from Open-Meteo's daily block. */
@Serializable
data class DailyWeather(
    /** ISO yyyy-MM-dd in the request timezone (GMT — callers localize). */
    val date: String,
    val hiC: Double?, val loC: Double?,
    val precipMm: Double?, val precipProbPct: Int?,
    val windMaxKmh: Double?, val uvMax: Double?,
    /** WMO weather code — 0 clear … 95+ thunder — drives condition icons. */
    val code: Int? = null,
)

/** One marine-outlook day — swell/wave maxima from the marine daily block. */
@Serializable
data class MarineDay(
    val date: String,
    val swellHeightMaxM: Double?,
    val swellPeriodMaxS: Double?,
    val swellDirDeg: Double?,
    val waveHeightMaxM: Double?,
    val windWaveHeightMaxM: Double?,
)

/**
 * Open-Meteo client — free, keyless, global coverage (unlike NOAA, works for
 * Puerto Peñasco: verified live — 29°C SST, wind, waves). Two hosts:
 * forecast API for atmosphere, marine API for the sea state.
 */
object OpenMeteo {

    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): WeatherReport? {
        return runCatching {
            val fc = get(http, json, "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,wind_speed_10m,wind_direction_10m," +
                "wind_gusts_10m,cloud_cover,precipitation,uv_index," +
                "apparent_temperature,relative_humidity_2m,pressure_msl" +
                "&hourly=temperature_2m,wind_speed_10m,wind_direction_10m," +
                "cloud_cover,uv_index,dew_point_2m,visibility," +
                "precipitation_probability,relative_humidity_2m," +
                "weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min," +
                "precipitation_sum,precipitation_probability_max," +
                "wind_speed_10m_max,uv_index_max" +
                "&forecast_days=8&timezone=GMT&wind_speed_unit=kmh")
            val mr = get(http, json, "https://marine-api.open-meteo.com/v1/marine" +
                "?latitude=$lat&longitude=$lon" +
                "&current=wave_height,wave_direction,wave_period," +
                "sea_surface_temperature,swell_wave_height,swell_wave_direction," +
                "swell_wave_period,wind_wave_height,wind_wave_direction," +
                "wind_wave_period" +
                "&hourly=wave_height,sea_surface_temperature,swell_wave_height," +
                "swell_wave_period,swell_wave_direction" +
                "&daily=wave_height_max,swell_wave_height_max," +
                "swell_wave_period_max,swell_wave_direction_dominant," +
                "wind_wave_height_max" +
                "&forecast_days=8&timezone=GMT")
            // free, keyless, global — CAMS-based AQI/particulates/dust
            val aq = get(http, json,
                "https://air-quality-api.open-meteo.com/v1/air-quality" +
                "?latitude=$lat&longitude=$lon" +
                "&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,dust" +
                "&forecast_days=1&timezone=GMT")

            // 3x3 field around the station for the map overlay, hourly so
            // the fullscreen map can be time-scrubbed — Open-Meteo takes
            // comma-separated coords in one request
            val grid = fetchGrid(http, json, lat, lon)

            val fcCur = (fc as? kotlinx.serialization.json.JsonObject)
                ?.get("current")?.jsonObject
            val mrCur = (mr as? kotlinx.serialization.json.JsonObject)
                ?.get("current")?.jsonObject
            val aqCur = (aq as? kotlinx.serialization.json.JsonObject)
                ?.get("current")?.jsonObject

            val windH = hours(fc, "temperature_2m", "wind_speed_10m",
                "wind_direction_10m", "cloud_cover", "uv_index",
                "dew_point_2m", "visibility", "precipitation_probability",
                "relative_humidity_2m", "weather_code")
            val waveH = hours(mr, "wave_height", "sea_surface_temperature",
                "swell_wave_height", "swell_wave_period", "swell_wave_direction")
            val merged = mutableMapOf<Long, WeatherHour>()
            for ((t, v) in windH) {
                merged[t] = WeatherHour(t,
                    v.getDouble("wind_speed_10m"), v.getDouble("wind_direction_10m"),
                    v["cloud_cover"]?.jsonPrimitive?.intOrNull, null,
                    tempC = v.getDouble("temperature_2m"),
                    uvIndex = v.getDouble("uv_index"),
                    precipProbPct = v["precipitation_probability"]?.jsonPrimitive?.intOrNull,
                    humidityPct = v["relative_humidity_2m"]?.jsonPrimitive?.intOrNull,
                    dewPointC = v.getDouble("dew_point_2m"),
                    visibilityM = v.getDouble("visibility"),
                    code = v["weather_code"]?.jsonPrimitive?.intOrNull)
            }
            for ((t, v) in waveH) {
                val prev = merged[t]
                merged[t] = (prev ?: WeatherHour(t, null, null, null, null))
                    .copy(waveHeightM = v.getDouble("wave_height"),
                        seaTempC = v.getDouble("sea_surface_temperature"),
                        swellHeightM = v.getDouble("swell_wave_height"),
                        swellPeriodS = v.getDouble("swell_wave_period"),
                        swellDirDeg = v.getDouble("swell_wave_direction"))
            }

            // fields the current block doesn't carry come from the hour
            // closest to now
            val nowMs = System.currentTimeMillis()
            val nearest = merged.values.minByOrNull {
                kotlin.math.abs(it.millis - nowMs) }

            // 8-day outlook — daily arrays align by index
            val daily = runCatching {
                val d = (fc as? kotlinx.serialization.json.JsonObject)
                    ?.get("daily")?.jsonObject ?: return@runCatching emptyList()
                val dates = d["time"]?.jsonArray ?: return@runCatching emptyList()
                fun num(k: String, i: Int) = d[k]?.jsonArray?.getOrNull(i)
                    ?.jsonPrimitive?.doubleOrNull
                dates.mapIndexedNotNull { i, el ->
                    val ds = el.jsonPrimitive.contentOrNull
                        ?: return@mapIndexedNotNull null
                    DailyWeather(
                        date = ds,
                        hiC = num("temperature_2m_max", i),
                        loC = num("temperature_2m_min", i),
                        precipMm = num("precipitation_sum", i),
                        precipProbPct = num("precipitation_probability_max", i)
                            ?.toInt(),
                        windMaxKmh = num("wind_speed_10m_max", i),
                        uvMax = num("uv_index_max", i),
                        code = num("weather_code", i)?.toInt(),
                    )
                }
            }.getOrDefault(emptyList())

            // 8-day marine outlook — nulls mean no marine coverage inland
            val marineDaily = runCatching {
                val d = (mr as? kotlinx.serialization.json.JsonObject)
                    ?.get("daily")?.jsonObject ?: return@runCatching emptyList()
                val dates = d["time"]?.jsonArray ?: return@runCatching emptyList()
                fun num(k: String, i: Int) = d[k]?.jsonArray?.getOrNull(i)
                    ?.jsonPrimitive?.doubleOrNull
                dates.mapIndexedNotNull { i, el ->
                    val ds = el.jsonPrimitive.contentOrNull
                        ?: return@mapIndexedNotNull null
                    MarineDay(
                        date = ds,
                        swellHeightMaxM = num("swell_wave_height_max", i),
                        swellPeriodMaxS = num("swell_wave_period_max", i),
                        swellDirDeg = num("swell_wave_direction_dominant", i),
                        waveHeightMaxM = num("wave_height_max", i),
                        windWaveHeightMaxM = num("wind_wave_height_max", i),
                    )
                }
            }.getOrDefault(emptyList())

            WeatherReport(
                fetchedAt = System.currentTimeMillis(),
                airTempC = fcCur?.get("temperature_2m")?.jsonPrimitive?.doubleOrNull,
                windKmh = fcCur?.get("wind_speed_10m")?.jsonPrimitive?.doubleOrNull,
                windDirDeg = fcCur?.get("wind_direction_10m")?.jsonPrimitive?.doubleOrNull,
                gustKmh = fcCur?.get("wind_gusts_10m")?.jsonPrimitive?.doubleOrNull,
                cloudCover = fcCur?.get("cloud_cover")?.jsonPrimitive?.intOrNull,
                precipMm = fcCur?.get("precipitation")?.jsonPrimitive?.doubleOrNull,
                waterTempC = mrCur?.get("sea_surface_temperature")?.jsonPrimitive?.doubleOrNull,
                waveHeightM = mrCur?.get("wave_height")?.jsonPrimitive?.doubleOrNull,
                waveDirDeg = mrCur?.get("wave_direction")?.jsonPrimitive?.doubleOrNull,
                wavePeriodS = mrCur?.get("wave_period")?.jsonPrimitive?.doubleOrNull,
                swellHeightM = mrCur?.get("swell_wave_height")?.jsonPrimitive?.doubleOrNull,
                swellDirDeg = mrCur?.get("swell_wave_direction")?.jsonPrimitive?.doubleOrNull,
                swellPeriodS = mrCur?.get("swell_wave_period")?.jsonPrimitive?.doubleOrNull,
                windWaveHeightM = mrCur?.get("wind_wave_height")?.jsonPrimitive?.doubleOrNull,
                windWaveDirDeg = mrCur?.get("wind_wave_direction")?.jsonPrimitive?.doubleOrNull,
                windWavePeriodS = mrCur?.get("wind_wave_period")?.jsonPrimitive?.doubleOrNull,
                hourly = merged.values.sortedBy { it.millis },
                grid = grid,
                uvIndex = fcCur?.get("uv_index")?.jsonPrimitive?.doubleOrNull
                    ?: nearest?.uvIndex,
                usAqi = aqCur?.get("us_aqi")?.jsonPrimitive?.doubleOrNull,
                pm25UgM3 = aqCur?.get("pm2_5")?.jsonPrimitive?.doubleOrNull,
                ozoneUgM3 = aqCur?.get("ozone")?.jsonPrimitive?.doubleOrNull,
                dustUgM3 = aqCur?.get("dust")?.jsonPrimitive?.doubleOrNull,
                feelsLikeC = fcCur?.get("apparent_temperature")
                    ?.jsonPrimitive?.doubleOrNull,
                humidityPct = fcCur?.get("relative_humidity_2m")
                    ?.jsonPrimitive?.intOrNull ?: nearest?.humidityPct,
                dewPointC = nearest?.dewPointC,
                visibilityM = nearest?.visibilityM,
                pressureMsl = fcCur?.get("pressure_msl")?.jsonPrimitive?.doubleOrNull,
                precipProbPct = nearest?.precipProbPct,
                daily = daily,
                marineDaily = marineDaily,
            )
        }.getOrNull()
    }

    /** 3x3 field at ~±0.45° around the station — hourly per point so the
     *  map overlay can be scrubbed through the forecast. */
    private fun fetchGrid(http: OkHttpClient, json: Json, lat: Double, lon: Double):
        List<WeatherGridPoint> {
        val lats = mutableListOf<Double>()
        val lons = mutableListOf<Double>()
        for (dy in -1..1) for (dx in -1..1) {
            lats += lat + dy * 0.45
            lons += lon + dx * 0.45
        }
        val latParam = lats.joinToString(",") { "%.3f".format(it) }
        val lonParam = lons.joinToString(",") { "%.3f".format(it) }
        val wind = get(http, json, "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$latParam&longitude=$lonParam" +
            "&hourly=temperature_2m,cloud_cover,wind_speed_10m," +
            "wind_direction_10m,uv_index,apparent_temperature," +
            "relative_humidity_2m,visibility,pressure_msl" +
            "&forecast_days=2&timezone=GMT&wind_speed_unit=kmh")
        val wave = get(http, json, "https://marine-api.open-meteo.com/v1/marine" +
            "?latitude=$latParam&longitude=$lonParam" +
            "&hourly=wave_height,sea_surface_temperature,swell_wave_height" +
            "&forecast_days=2&timezone=GMT")
        // same 9-point field for air quality — the AQI map layer scrubs
        // hour-for-hour with the rest
        val aq = get(http, json,
            "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=$latParam&longitude=$lonParam" +
            "&hourly=us_aqi&forecast_days=2&timezone=GMT")
        // multi-point responses are arrays of location objects, each with
        // its own hourly block; the marine cadence matches hour-for-hour
        val windArr = (wind as? JsonArray) ?: return emptyList()
        val waveArr = wave as? JsonArray
        val aqArr = aq as? JsonArray
        val out = mutableListOf<WeatherGridPoint>()
        windArr.forEachIndexed { i, el ->
            val h = el.jsonObject["hourly"]?.jsonObject ?: return@forEachIndexed
            val times = h["time"]?.jsonArray ?: return@forEachIndexed
            val wh = waveArr?.getOrNull(i)?.jsonObject?.get("hourly")?.jsonObject
            val ah = aqArr?.getOrNull(i)?.jsonObject?.get("hourly")?.jsonObject
            val pLat = lats.getOrElse(i) { lat }
            val pLon = lons.getOrElse(i) { lon }
            for (tIdx in times.indices) {
                val ms = runCatching {
                    LocalDateTime.parse(times[tIdx].jsonPrimitive.content)
                        .toInstant(ZoneOffset.UTC).toEpochMilli()
                }.getOrNull() ?: continue
                fun hv(root: kotlinx.serialization.json.JsonObject?, k: String) =
                    root?.get(k)?.jsonArray?.getOrNull(tIdx)
                        ?.jsonPrimitive?.doubleOrNull
                out += WeatherGridPoint(
                    lat = pLat, lon = pLon, millis = ms,
                    windKmh = hv(h, "wind_speed_10m"),
                    windDirDeg = hv(h, "wind_direction_10m"),
                    waveHeightM = hv(wh, "wave_height"),
                    tempC = hv(h, "temperature_2m"),
                    cloudCover = hv(h, "cloud_cover")?.toInt(),
                    seaTempC = hv(wh, "sea_surface_temperature"),
                    swellHeightM = hv(wh, "swell_wave_height"),
                    uvIndex = hv(h, "uv_index"),
                    feelsLikeC = hv(h, "apparent_temperature"),
                    humidityPct = hv(h, "relative_humidity_2m")?.toInt(),
                    visibilityM = hv(h, "visibility"),
                    pressureMsl = hv(h, "pressure_msl"),
                    usAqi = hv(ah, "us_aqi"),
                )
            }
        }
        return out
    }

    /** Zip an hourly time array with the requested variable arrays → (time, vals). */
    private fun hours(root: kotlinx.serialization.json.JsonElement?, vararg vars: String):
        List<Pair<Long, Map<String, kotlinx.serialization.json.JsonElement>>> {
        val h = (root as? kotlinx.serialization.json.JsonObject)
            ?.get("hourly")?.jsonObject ?: return emptyList()
        val times = h["time"]?.jsonArray ?: return emptyList()
        val out = mutableListOf<Pair<Long, Map<String, kotlinx.serialization.json.JsonElement>>>()
        for (i in times.indices) {
            val t = runCatching {
                LocalDateTime.parse(times[i].jsonPrimitive.content)
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull() ?: continue
            val vals = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
            for (v in vars) h[v]?.jsonArray?.getOrNull(i)?.let { vals[v] = it }
            out += t to vals
        }
        return out
    }

    private fun Map<String, kotlinx.serialization.json.JsonElement>.getDouble(k: String) =
        this[k]?.jsonPrimitive?.doubleOrNull

    private fun get(http: OkHttpClient, json: Json, url: String) =
        fetchJson(http, json, url)
}
