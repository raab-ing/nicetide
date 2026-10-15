package com.nicetide.tides.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

/**
 * MET Norway Locationforecast — free, keyless, global weather (requires a
 * descriptive User-Agent per their ToS). This is the secondary weather source
 * behind Open-Meteo: verified live for Puerto Peñasco.
 *
 * Their oceanforecast product is Northern/Western-Europe only, so marine
 * fields come back null on this path — the UI renders "—" for waves/swim
 * temps rather than failing, which is the intended graceful degradation.
 */
object MetNo {

    fun fetch(http: OkHttpClient, json: Json, lat: Double, lon: Double): WeatherReport? =
        runCatching {
            val req = Request.Builder()
                .url("https://api.met.no/weatherapi/locationforecast/2.0/compact" +
                    "?lat=%.4f&lon=%.4f".format(lat, lon))
                .header("User-Agent", "NiceTide/1.0 tide app (contact: github.com)")
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = json.parseToJsonElement(
                    resp.body?.string() ?: return null).jsonObject
                parseReport(root)
            }
        }.getOrNull()

    internal data class Sample(
        val t: Long,
        val temp: Double?, val wind: Double?, val dir: Double?,
        val gust: Double?, val cloud: Double?, val precip: Double?,
    )

    /** Pure parser — separated for unit tests. */
    internal fun parseReport(
        root: kotlinx.serialization.json.JsonObject,
        now: Long = System.currentTimeMillis(),
    ): WeatherReport? {
        val series = root["properties"]?.jsonObject
            ?.get("timeseries")?.jsonArray ?: return null

        val samples = series.mapNotNull { el ->
            val o = el.jsonObject
            val t = runCatching {
                Instant.parse(o["time"]!!.jsonPrimitive.content).toEpochMilli()
            }.getOrNull() ?: return@mapNotNull null
            val data = o["data"]?.jsonObject
            val d = data?.get("instant")?.jsonObject
                ?.get("details")?.jsonObject
            val precip = data?.get("next_1_hours")?.jsonObject
                ?.get("details")?.jsonObject
                ?.get("precipitation_amount")?.jsonPrimitive?.doubleOrNull
            Sample(
                t = t,
                temp = d?.get("air_temperature")?.jsonPrimitive?.doubleOrNull,
                // m/s → km/h for the app's wind units
                wind = d?.get("wind_speed")?.jsonPrimitive?.doubleOrNull
                    ?.times(3.6),
                dir = d?.get("wind_from_direction")?.jsonPrimitive?.doubleOrNull,
                gust = d?.get("wind_speed_of_gust")?.jsonPrimitive?.doubleOrNull
                    ?.times(3.6),
                cloud = d?.get("cloud_area_fraction")?.jsonPrimitive?.doubleOrNull,
                precip = precip,
            )
        }
        if (samples.isEmpty()) return null

        val cur = samples.minByOrNull { kotlin.math.abs(it.t - now) }!!
        return WeatherReport(
            fetchedAt = now,
            airTempC = cur.temp,
            windKmh = cur.wind,
            windDirDeg = cur.dir,
            gustKmh = cur.gust,
            cloudCover = cur.cloud?.toInt(),
            precipMm = cur.precip,
            waterTempC = null,
            waveHeightM = null, waveDirDeg = null, wavePeriodS = null,
            swellHeightM = null, swellDirDeg = null,
            hourly = samples.take(48).map {
                WeatherHour(it.t, it.wind, it.dir, it.cloud?.toInt(), null,
                    tempC = it.temp)
            },
            grid = emptyList(),
        )
    }
}
