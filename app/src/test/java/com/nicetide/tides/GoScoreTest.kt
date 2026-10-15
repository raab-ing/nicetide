package com.nicetide.tides

import com.nicetide.tides.data.DayTides
import com.nicetide.tides.data.GoScoreEngine
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideType
import com.nicetide.tides.data.WeatherPeriod
import com.nicetide.tides.data.WeatherReport
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoScoreTest {

    private val t0 = 1_700_000_000_000L
    private val zone = ZoneId.of("UTC")
    private val label: (Long) -> String = { it.toString() }

    private fun ev(type: TideType, offsetH: Double, h: Double = 2.0) =
        TideEvent(type, t0 + (offsetH * 3600_000).toLong(), h)

    private fun wx(
        windKmh: Double? = 15.0,
        swellM: Double? = 0.6,
        cloud: Int = 15,
        rainPct: Int = 5,
        visKm: Double = 15.0,
        airC: Double = 24.0,
        seaC: Double = 22.0,
        uv: Double = 6.0,
    ) = WeatherReport(
        fetchedAt = t0,
        airTempC = airC, windKmh = windKmh, windDirDeg = null,
        gustKmh = null, cloudCover = cloud, precipMm = 0.0,
        waterTempC = seaC, waveHeightM = null, waveDirDeg = null,
        wavePeriodS = null, swellHeightM = swellM, swellDirDeg = null,
        hourly = emptyList(), grid = emptyList(),
        uvIndex = uv, visibilityM = visKm * 1000, precipProbPct = rainPct)

    private fun data(
        now: Long,
        windKmh: Double? = 15.0,
        swellM: Double? = 0.6,
        sunrise: Long? = null,
        sunset: Long? = null,
        moonIll: Double? = null,
        events: List<TideEvent> = emptyList(),
    ): TideData {
        val day = DayTides("2023-11-14", events,
            sunrise = sunrise, sunset = sunset,
            moonIllumination = moonIll)
        val periods = listOf(
            WeatherPeriod(now, 6 * 3600L, "test", windKmh, null,
                swellM, 10.0, "W"))
        return TideData(
            locationSlug = "test", locationName = "Test",
            utcOffsetHours = 0.0, fetchedAt = now,
            days = listOf(day), weather = periods,
            latitude = 0.0, longitude = 0.0)
    }

    private fun score(
        act: String, d: TideData, now: Long, r: WeatherReport? = null,
    ) = GoScoreEngine.score(act, d, now, zone, label, report = r)

    @Test
    fun everyCatalogActivityScores() {
        // low at t0 — gives every tide-dependent activity a fair shot
        val d = data(t0, events = listOf(
            ev(TideType.LOW, 0.0), ev(TideType.HIGH, 6.0)),
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000,
            moonIll = 0.4)
        val r = wx()
        GoScoreEngine.ACTIVITIES.keys.forEach { act ->
            val s = score(act, d, t0, r)
            assertTrue("$act out of range", s.score in 0..100)
        }
        // groups tile the flat map completely
        assertEquals(GoScoreEngine.ACTIVITIES.keys,
            GoScoreEngine.ACTIVITY_GROUPS.flatMap { it.second.keys }.toSet())
    }

    @Test
    fun tidepoolBestAtLowTide() {
        val lowAtNow = data(t0, events = listOf(
            ev(TideType.LOW, 0.0), ev(TideType.HIGH, 6.0)),
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000)
        val lowAt4h = data(t0, events = listOf(
            ev(TideType.HIGH, 0.0), ev(TideType.LOW, 4.0)),
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000)
        val r = wx()
        assertTrue(score("tidepool", lowAtNow, t0, r).score >
            score("tidepool", lowAt4h, t0, r).score)
    }

    @Test
    fun kitesurfWantsABandNotCalm() {
        // 25 km/h inside the 18–40 band must beat 5 km/h becalmed
        val windy = data(t0, windKmh = 25.0,
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000)
        val calm = data(t0, windKmh = 5.0,
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000)
        val r = wx()
        assertTrue(score("kitesurf", windy, t0, r).score >
            score("kitesurf", calm, t0, r).score)
    }

    @Test
    fun stargazeNeedsDarkness() {
        // clear sky + dark moon both times — only daylight differs
        val noon = data(t0,
            sunrise = t0 - 4 * 3600_000, sunset = t0 + 4 * 3600_000,
            moonIll = 0.1)
        val midnight = data(t0,
            sunrise = t0 + 8 * 3600_000, sunset = t0 - 4 * 3600_000,
            moonIll = 0.1)
        val r = wx(cloud = 5)
        assertTrue(score("stargaze", midnight, t0, r).score >
            score("stargaze", noon, t0, r).score)
    }

    @Test
    fun brightMoonCostsStargazing() {
        val mk = { ill: Double -> data(t0,
            sunrise = t0 + 8 * 3600_000, sunset = t0 - 4 * 3600_000,
            moonIll = ill) }
        val r = wx(cloud = 5)
        assertTrue(score("stargaze", mk(0.1), t0, r).score >
            score("stargaze", mk(0.95), t0, r).score)
    }

    @Test
    fun swimPrefersCalmWarmWater() {
        val d = data(t0, sunrise = t0 - 3600_000,
            sunset = t0 + 8 * 3600_000)
        val balmy = wx(swellM = 0.4, seaC = 24.0, airC = 26.0)
        val rough = wx(swellM = 2.2, seaC = 12.0, airC = 10.0)
        assertTrue(score("swim", d, t0, balmy).score >
            score("swim", d, t0, rough).score)
    }

    @Test
    fun missingReportMarksPartial() {
        val d = data(t0, sunrise = t0 - 3600_000,
            sunset = t0 + 8 * 3600_000)
        assertTrue(score("beachcomb", d, t0, null).partial)
    }

    @Test
    fun noTidesMarksTidepoolPartial() {
        val d = data(t0, events = emptyList(),
            sunrise = t0 - 3600_000, sunset = t0 + 8 * 3600_000)
        val s = score("tidepool", d, t0, wx())
        assertTrue(s.partial)
        // and the reason doesn't pretend pools are exposed
        assertTrue(s.reasons.none { it.contains("pools exposed") })
    }

    @Test
    fun advisoryZeroesSwimSafetyFactor() {
        val d0 = data(t0, sunrise = t0 - 3600_000,
            sunset = t0 + 8 * 3600_000)
        val adv = com.nicetide.tides.data.Advisory(
            event = "Small craft advisory")
        val d1 = d0.copy(advisories = listOf(adv))
        val r = wx()
        assertTrue(score("swim", d0, t0, r).score >
            score("swim", d1, t0, r).score)
    }
}
