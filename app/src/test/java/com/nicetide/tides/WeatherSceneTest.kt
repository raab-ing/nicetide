package com.nicetide.tides

import com.nicetide.tides.data.WeatherHour
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.data.sceneKindFor
import com.nicetide.tides.data.sceneWeather
import com.nicetide.tides.data.SkyScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherSceneTest {

    private fun report(
        hourly: List<WeatherHour> = emptyList(),
        windKmh: Double? = null, windDirDeg: Double? = null,
        cloudCover: Int? = null, precipMm: Double? = null,
        precipProbPct: Int? = null,
    ) = WeatherReport(
        fetchedAt = 0L,
        airTempC = null, windKmh = windKmh, windDirDeg = windDirDeg,
        gustKmh = null, cloudCover = cloudCover, precipMm = precipMm,
        waterTempC = null, waveHeightM = null, waveDirDeg = null,
        wavePeriodS = null, swellHeightM = null, swellDirDeg = null,
        hourly = hourly, grid = emptyList(),
        precipProbPct = precipProbPct,
    )

    private fun hour(millis: Long, code: Int? = null,
        windKmh: Double? = null, windDirDeg: Double? = null,
        precipProbPct: Int? = null) = WeatherHour(
        millis = millis, windKmh = windKmh, windDirDeg = windDirDeg,
        cloudCover = null, waveHeightM = null, code = code,
        precipProbPct = precipProbPct)

    // ---- sceneKindFor -------------------------------------------------

    @Test fun `wmo codes map to scenes`() {
        assertEquals(SkyScene.CLEAR, sceneKindFor(0, null))
        assertEquals(SkyScene.PARTLY, sceneKindFor(1, null))
        assertEquals(SkyScene.PARTLY, sceneKindFor(2, null))
        assertEquals(SkyScene.CLOUD, sceneKindFor(3, null))
        assertEquals(SkyScene.FOG, sceneKindFor(45, null))
        assertEquals(SkyScene.FOG, sceneKindFor(48, null))
        assertEquals(SkyScene.RAIN, sceneKindFor(51, null))
        assertEquals(SkyScene.RAIN, sceneKindFor(67, null))
        assertEquals(SkyScene.RAIN, sceneKindFor(80, null))
        assertEquals(SkyScene.RAIN, sceneKindFor(82, null))
        assertEquals(SkyScene.SNOW, sceneKindFor(71, null))
        assertEquals(SkyScene.SNOW, sceneKindFor(77, null))
        assertEquals(SkyScene.SNOW, sceneKindFor(85, null))
        assertEquals(SkyScene.SNOW, sceneKindFor(86, null))
        assertEquals(SkyScene.STORM, sceneKindFor(95, null))
        assertEquals(SkyScene.STORM, sceneKindFor(99, null))
    }

    @Test fun `null code falls back to precip probability`() {
        assertEquals(SkyScene.RAIN, sceneKindFor(null, 40))
        assertEquals(SkyScene.RAIN, sceneKindFor(null, 90))
        assertEquals(SkyScene.CLEAR, sceneKindFor(null, 39))
        assertEquals(SkyScene.CLEAR, sceneKindFor(null, null))
    }

    // ---- sceneWeather -------------------------------------------------

    @Test fun `null report yields null scene`() {
        assertNull(sceneWeather(null, 1_000_000L))
    }

    @Test fun `nearest hourly code wins`() {
        val now = 10_000_000L
        val r = report(hourly = listOf(
            hour(now - 2 * 3600_000, code = 61),   // rain, 2h ago
            hour(now + 5 * 3600_000, code = 0),    // clear, 5h ahead
        ))
        val s = sceneWeather(r, now)!!
        assertEquals(SkyScene.RAIN, s.kind)
    }

    @Test fun `hourly wind flows into the scene`() {
        val now = 10_000_000L
        val r = report(
            hourly = listOf(hour(now, code = 61,
                windKmh = 42.0, windDirDeg = 270.0)),
        )
        val s = sceneWeather(r, now)!!
        assertEquals(42.0, s.windKmh!!, 0.001)
        assertEquals(270.0, s.windDirDeg!!, 0.001)
    }

    @Test fun `stale hourly falls back to report fields`() {
        val now = 10_000_000L
        // only hourly sample is 6h away — outside the 3h trust window
        val r = report(
            hourly = listOf(hour(now + 6 * 3600_000, code = 95)),
            precipMm = 1.5,
        )
        val s = sceneWeather(r, now)!!
        assertEquals(SkyScene.RAIN, s.kind)
    }

    @Test fun `precip fallback without any code`() {
        val s = sceneWeather(report(precipMm = 0.8), 0L)!!
        assertEquals(SkyScene.RAIN, s.kind)
        assertEquals(SkyScene.CLOUD,
            sceneWeather(report(cloudCover = 90), 0L)!!.kind)
    }

    @Test fun `empty atmosphere yields null — no fabricated sky`() {
        assertNull(sceneWeather(report(), 0L))
    }
}
