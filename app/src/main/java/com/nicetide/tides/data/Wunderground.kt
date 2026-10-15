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

/**
 * Weather Underground personal-weather-station network (api.weather.com) —
 * powers the Wonder Map. ~250k neighborhood stations; both endpoints were
 * verified live for San Diego (10 nearest PWS, full current obs).
 *
 * The default key is the one wunderground.com's own web client sends on
 * every request — a public identifier, not a secret. A user-supplied WU API
 * key (issued free to PWS contributors) can override it in Settings.
 */
object Wunderground {

    /** wunderground.com's web-app key — public by construction. */
    const val DEFAULT_KEY = "e1f10a1e78da46f5b10a1e78da96f525"

    private const val BASE = "https://api.weather.com"

    data class PwsStation(
        val id: String, val neighborhood: String?,
        val lat: Double, val lon: Double,
        val distanceKm: Double?,
        val qcStatus: Int,          // 1 = passing QC
        val updatedMillis: Long?,
    )

    data class PwsObs(
        val stationId: String, val neighborhood: String?,
        val lat: Double, val lon: Double,
        val epochMillis: Long,
        val tempC: Double?, val feelsLikeC: Double?, val dewptC: Double?,
        val windChillC: Double?, val humidity: Int?,
        val windDirDeg: Double?, val windKmh: Double?, val gustKmh: Double?,
        val pressureHpa: Double?, val precipRateMm: Double?,
        val precipTodayMm: Double?, val uv: Double?, val solarWm2: Double?,
        val qcStatus: Int,
    )

    fun nearby(
        http: OkHttpClient, json: Json, key: String,
        lat: Double, lon: Double,
    ): List<PwsStation> = runCatching {
        val url = "$BASE/v3/location/near?geocode=$lat,$lon" +
            "&product=pws&format=json&apiKey=$key"
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val loc = json.parseToJsonElement(
                resp.body?.string() ?: return emptyList())
                .jsonObject["location"]?.jsonObject ?: return emptyList()
            val ids = loc["stationId"]?.jsonArray ?: return emptyList()
            val names = loc["stationName"]?.jsonArray
            val lats = loc["latitude"]?.jsonArray
            val lons = loc["longitude"]?.jsonArray
            val dist = loc["distanceKm"]?.jsonArray
            val qc = loc["qcStatus"]?.jsonArray
            val upd = loc["updateTimeUtc"]?.jsonArray
            ids.mapIndexedNotNull { i, idEl ->
                val la = lats?.getOrNull(i)?.jsonPrimitive?.doubleOrNull
                    ?: return@mapIndexedNotNull null
                val lo = lons?.getOrNull(i)?.jsonPrimitive?.doubleOrNull
                    ?: return@mapIndexedNotNull null
                PwsStation(
                    id = idEl.jsonPrimitive.content,
                    neighborhood = names?.getOrNull(i)
                        ?.jsonPrimitive?.contentOrNull,
                    lat = la, lon = lo,
                    distanceKm = dist?.getOrNull(i)
                        ?.jsonPrimitive?.doubleOrNull,
                    qcStatus = qc?.getOrNull(i)?.jsonPrimitive?.intOrNull ?: -1,
                    updatedMillis = upd?.getOrNull(i)
                        ?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        ?.times(1000),
                )
            }
        }
    }.getOrDefault(emptyList())

    /** Current observation block for one station. */
    fun current(
        http: OkHttpClient, json: Json, key: String, stationId: String,
    ): PwsObs? = runCatching {
        val url = "$BASE/v2/pws/observations/current?stationId=$stationId" +
            "&format=json&units=m&apiKey=$key"
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obs = json.parseToJsonElement(
                resp.body?.string() ?: return null)
                .jsonObject["observations"]?.jsonArray
                ?.firstOrNull()?.jsonObject ?: return null
            parseObs(obs)
        }
    }.getOrNull()

    /** ~24 h of sub-hourly samples — feeds the detail sheet sparkline. */
    fun historyDay(
        http: OkHttpClient, json: Json, key: String, stationId: String,
    ): List<PwsObs> = runCatching {
        val url = "$BASE/v2/pws/observations/all/1day?stationId=$stationId" +
            "&format=json&units=m&apiKey=$key"
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            json.parseToJsonElement(
                resp.body?.string() ?: return emptyList())
                .jsonObject["observations"]?.jsonArray
                ?.mapNotNull { el ->
                    runCatching { parseObs(el.jsonObject) }.getOrNull()
                }
                ?.sortedBy { it.epochMillis } ?: emptyList()
        }
    }.getOrDefault(emptyList())

    /**
     * One aggregated row per hour (history/hourly) or per day
     * (history/daily). Both endpoints answer the same schema — highs, lows
     * and averages for every metric the station reports — so a single model
     * covers the Day breakdown table and the Week/Month/Year aggregates.
     *
     * Verified live: history/hourly accepts `?stationId=&date=YYYYMMDD`;
     * history/daily accepts `?stationId=&startDate=&endDate=` with a hard
     * 32-day range cap — [historyDaily] chunks longer spans automatically.
     */
    data class PwsDay(
        /** Period end (epoch millis) — hourly rows stamp the hour close. */
        val epochMillis: Long,
        /** "yyyy-MM-dd" in the station's own timezone. */
        val dateLocal: String,
        /** Hour of the local day (0–23) for hourly rows; null on daily rows. */
        val hourLocal: Int? = null,
        val tempHighC: Double? = null, val tempLowC: Double? = null,
        val tempAvgC: Double? = null,
        val humidityHigh: Int? = null, val humidityLow: Int? = null,
        val humidityAvg: Int? = null,
        val windHighKmh: Double? = null, val windAvgKmh: Double? = null,
        val winddirAvg: Double? = null,
        val gustHighKmh: Double? = null,
        val dewptHighC: Double? = null, val dewptLowC: Double? = null,
        val pressureMaxHpa: Double? = null, val pressureMinHpa: Double? = null,
        /** Trend code WU reports on daily summaries (+/- rising/falling). */
        val precipTotalMm: Double? = null,
        val precipRateMaxMm: Double? = null,
        val solarHighWm2: Double? = null, val uvHigh: Double? = null,
    )

    /** Hourly aggregates for one local day ("yyyyMMdd"). */
    fun historyHourly(
        http: OkHttpClient, json: Json, key: String,
        stationId: String, dateYmd: String,
    ): List<PwsDay> =
        fetchSummaries(http, json, key,
            "$BASE/v2/pws/history/hourly?stationId=$stationId" +
                "&date=$dateYmd&format=json&units=m&apiKey=$key")

    /**
     * Daily aggregates over [startYmd]..[endYmd] ("yyyyMMdd"), chunked at
     * the endpoint's 32-day cap — a full year is ~12 sequential calls.
     * Missing days simply don't appear in the response (station offline or
     * predates reporting); callers should treat gaps as "not recorded".
     */
    fun historyDaily(
        http: OkHttpClient, json: Json, key: String,
        stationId: String, startYmd: String, endYmd: String,
    ): List<PwsDay> {
        val fmt = java.time.format.DateTimeFormatter
            .ofPattern("yyyyMMdd")
        val start = runCatching {
            java.time.LocalDate.parse(startYmd, fmt) }.getOrNull()
            ?: return emptyList()
        val end = runCatching {
            java.time.LocalDate.parse(endYmd, fmt) }.getOrNull()
            ?: return emptyList()
        if (end.isBefore(start)) return emptyList()
        val out = mutableListOf<PwsDay>()
        var chunkStart = start
        var guard = 0
        while (!chunkStart.isAfter(end) && guard++ < 14) {
            val chunkEnd = chunkStart.plusDays(31).let {
                if (it.isAfter(end)) end else it }
            out += fetchSummaries(http, json, key,
                "$BASE/v2/pws/history/daily?stationId=$stationId" +
                    "&startDate=${chunkStart.format(fmt)}" +
                    "&endDate=${chunkEnd.format(fmt)}" +
                    "&format=json&units=m&apiKey=$key")
            chunkStart = chunkEnd.plusDays(1)
        }
        return out.distinctBy { it.dateLocal }.sortedBy { it.epochMillis }
    }

    private fun fetchSummaries(
        http: OkHttpClient, json: Json, key: String, url: String,
    ): List<PwsDay> = runCatching {
        val req = Request.Builder().url(url)
            .header("User-Agent", "NiceTide/1.0 (tide app)").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            json.parseToJsonElement(
                resp.body?.string() ?: return emptyList())
                .jsonObject["observations"]?.jsonArray
                ?.mapNotNull { el ->
                    runCatching { parseSummary(el.jsonObject) }.getOrNull()
                }
                ?.sortedBy { it.epochMillis } ?: emptyList()
        }
    }.getOrDefault(emptyList())

    private fun parseSummary(o: kotlinx.serialization.json.JsonObject): PwsDay? {
        val m = o["metric"]?.jsonObject ?: return null
        val local = o["obsTimeLocal"]?.jsonPrimitive?.contentOrNull ?: ""
        return PwsDay(
            epochMillis = (o["epoch"]?.jsonPrimitive?.contentOrNull
                ?.toLongOrNull() ?: return null) * 1000,
            dateLocal = local.substringBefore(" "),
            hourLocal = local.substringAfter(" ", "")
                .substringBefore(":").toIntOrNull(),
            tempHighC = m.firstOf("tempHigh"),
            tempLowC = m.firstOf("tempLow"),
            tempAvgC = m.firstOf("tempAvg"),
            humidityHigh = o["humidityHigh"]?.jsonPrimitive?.intOrNull
                ?: o["humidityHigh"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            humidityLow = o["humidityLow"]?.jsonPrimitive?.intOrNull
                ?: o["humidityLow"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            humidityAvg = o["humidityAvg"]?.jsonPrimitive?.intOrNull
                ?: o["humidityAvg"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            windHighKmh = m.firstOf("windspeedHigh"),
            windAvgKmh = m.firstOf("windspeedAvg"),
            winddirAvg = o["winddirAvg"]?.jsonPrimitive?.doubleOrNull,
            gustHighKmh = m.firstOf("windgustHigh"),
            dewptHighC = m.firstOf("dewptHigh"),
            dewptLowC = m.firstOf("dewptLow"),
            pressureMaxHpa = m.firstOf("pressureMax"),
            pressureMinHpa = m.firstOf("pressureMin"),
            precipTotalMm = m.firstOf("precipTotal"),
            precipRateMaxMm = m.firstOf("precipRate"),
            solarHighWm2 = o["solarRadiationHigh"]?.jsonPrimitive?.doubleOrNull,
            uvHigh = o["uvHigh"]?.jsonPrimitive?.doubleOrNull,
        )
    }

    private fun kotlinx.serialization.json.JsonObject.firstOf(
        vararg keys: String,
    ): Double? = keys.firstNotNullOfOrNull {
        this[it]?.jsonPrimitive?.doubleOrNull
    }

    private fun parseObs(o: kotlinx.serialization.json.JsonObject): PwsObs? {
        val m = o["metric"]?.jsonObject
        return PwsObs(
            stationId = o["stationID"]?.jsonPrimitive?.contentOrNull
                ?: return null,
            neighborhood = o["neighborhood"]?.jsonPrimitive?.contentOrNull,
            lat = o["lat"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            lon = o["lon"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            epochMillis = (o["epoch"]?.jsonPrimitive?.contentOrNull
                ?.toLongOrNull() ?: 0L) * 1000,
            // all/1day uses avg/high/low names (tempAvg, windspeedAvg…)
            // where current uses singular (temp, windSpeed…) — accept both
            tempC = m?.firstOf("temp", "tempAvg"),
            feelsLikeC = m?.firstOf("heatIndex", "heatindexAvg"),
            dewptC = m?.firstOf("dewpt", "dewptAvg"),
            windChillC = m?.firstOf("windChill", "windchillAvg"),
            humidity = o["humidity"]?.jsonPrimitive?.intOrNull
                ?: o["humidityAvg"]?.jsonPrimitive?.doubleOrNull?.toInt(),
            windDirDeg = o["winddir"]?.jsonPrimitive?.doubleOrNull
                ?: o["winddirAvg"]?.jsonPrimitive?.doubleOrNull,
            windKmh = m?.firstOf("windSpeed", "windspeedAvg"),
            gustKmh = m?.firstOf("windGust", "windgustAvg"),
            pressureHpa = m?.firstOf("pressure", "pressureMax"),
            precipRateMm = m?.get("precipRate")?.jsonPrimitive?.doubleOrNull,
            precipTodayMm = m?.get("precipTotal")?.jsonPrimitive?.doubleOrNull,
            uv = o["uv"]?.jsonPrimitive?.doubleOrNull,
            solarWm2 = o["solarRadiation"]?.jsonPrimitive?.doubleOrNull,
            qcStatus = o["qcStatus"]?.jsonPrimitive?.intOrNull ?: -1,
        )
    }
}
