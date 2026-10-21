package com.nicetide.tides

import com.nicetide.tides.data.DailyWeather
import com.nicetide.tides.data.MarineDay
import com.nicetide.tides.data.Quake
import com.nicetide.tides.data.RocketLaunch
import com.nicetide.tides.data.SpaceWeather
import com.nicetide.tides.data.Storm
import com.nicetide.tides.data.WeatherGridPoint
import com.nicetide.tides.data.WeatherHour
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.data.Wunderground
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The secondary-feed disk caches survive process restarts — these payloads
 * must round-trip through the same Json instance + serializers the
 * repository uses, or a cold start would silently refetch everything.
 */
class DiskCacheTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun weatherReportRoundTrips() {
        val r = WeatherReport(
            fetchedAt = 1729000000000L,
            airTempC = 21.5, windKmh = 14.0, windDirDeg = 230.0,
            gustKmh = 28.0, cloudCover = 40, precipMm = 0.0,
            waterTempC = 18.2, waveHeightM = 1.1, waveDirDeg = 270.0,
            wavePeriodS = 9.0, swellHeightM = 0.8, swellDirDeg = 260.0,
            hourly = listOf(
                WeatherHour(millis = 1729000000000L, windKmh = 12.0,
                    windDirDeg = 240.0, cloudCover = 30, waveHeightM = 1.0,
                    tempC = 20.0, code = 2),
            ),
            grid = listOf(
                WeatherGridPoint(lat = 31.3, lon = -113.5, windKmh = 10.0,
                    windDirDeg = 200.0, waveHeightM = 0.9,
                    millis = 1729000000000L, tempC = 19.0),
            ),
            uvIndex = 5.2, usAqi = 42.0, humidityPct = 60,
            daily = listOf(DailyWeather("2026-10-20", 24.0, 16.0,
                0.0, 10, 18.0, 6.0, 2)),
            marineDaily = listOf(MarineDay("2026-10-20", 1.2,
                9.0, 260.0, 0.9, 0.4)),
        )
        val restored = json.decodeFromString(WeatherReport.serializer(),
            json.encodeToString(WeatherReport.serializer(), r))
        assertEquals(r, restored)
    }

    @Test
    fun quakeListRoundTrips() {
        val list = listOf(
            Quake(mag = 4.7, place = "12 km SSW of Guaymas, Mexico",
                timeMillis = 1729000000000L, depthKm = 10.0,
                lat = 27.8, lon = -110.9, url = "https://example.test/e",
                magType = "mww", tsunami = 1, felt = 42, sig = 340,
                alert = "green", mmi = 4.1),
        )
        val ser = ListSerializer(Quake.serializer())
        assertEquals(list, json.decodeFromString(ser,
            json.encodeToString(ser, list)))
        // the empty-list "confidently quiet" state must round-trip too
        assertEquals(emptyList<Quake>(),
            json.decodeFromString(ser, json.encodeToString(ser, emptyList())))
    }

    @Test
    fun stormListRoundTrips() {
        val list = listOf(
            Storm(id = "ep162026", name = "Pamela",
                classification = "HU", windKt = 65, pressureMb = 987,
                lat = 20.0, lon = -108.0, moveDirDeg = 30,
                moveSpeedMph = 12, basin = "ep", advisoryNum = "9",
                updatedMillis = 1729000000000L,
                advisoryUrl = "https://nhc.test/pamela",
                forecastUrl = "https://nhc.test/pamela-tcm",
                hasWatches = true),
        )
        val ser = ListSerializer(Storm.serializer())
        assertEquals(list, json.decodeFromString(ser,
            json.encodeToString(ser, list)))
    }

    @Test
    fun launchListRoundTrips() {
        val list = listOf(
            RocketLaunch(id = "x1", name = "Falcon 9 | Starlink 15-15",
                mission = "Starlink 15-15", netMillis = 1729000000000L,
                statusAbbrev = "Go", padName = "SLC-4E", site = "vafb",
                provider = "SpaceX", netPrecision = "MIN"),
        )
        val ser = ListSerializer(RocketLaunch.serializer())
        assertEquals(list, json.decodeFromString(ser,
            json.encodeToString(ser, list)))
    }

    @Test
    fun spaceWeatherRoundTrips() {
        val sw = SpaceWeather(kp = 4.3, gScale = "Quiet",
            biggestFlare = "M2.1", mxFlareCount = 3,
            forecastMaxKp = 5.0, observedMillis = 1729000000000L)
        assertEquals(sw, json.decodeFromString(SpaceWeather.serializer(),
            json.encodeToString(SpaceWeather.serializer(), sw)))
    }

    @Test
    fun pwsListRoundTrips() {
        val list = listOf(
            Wunderground.PwsStation(id = "KAZYUMA123",
                neighborhood = "Foothills", lat = 32.6, lon = -114.6,
                distanceKm = 1.2, qcStatus = 1,
                updatedMillis = 1729000000000L),
        )
        val ser = ListSerializer(Wunderground.PwsStation.serializer())
        assertEquals(list, json.decodeFromString(ser,
            json.encodeToString(ser, list)))
    }
}
