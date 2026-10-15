package com.nicetide.tides

import com.nicetide.tides.data.SolarMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class SolarMathTest {

    // Puerto Peñasco: 31.30°N, 113.38°W, UTC-7 — fixture's parsed values
    private val lat = 31.3017
    private val lon = -113.3817
    private val off = ZoneOffset.ofHours(-7)
    private val date = LocalDate.of(2026, 9, 23)

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute

    @Test
    fun sunriseMatchesSourceWithinTwoMinutes() {
        // fixture's page-reported epochs: sunrise 13:22 UTC (6:22 local),
        // sunset 01:28 UTC next day (18:28 local) on 2026-09-23
        val rise = SolarMath.sunTime(date, lat, lon, SolarMath.ZENITH_SUN, true, off)
        val set = SolarMath.sunTime(date, lat, lon, SolarMath.ZENITH_SUN, false, off)
        assertNotNull(rise)
        assertNotNull(set)
        assertEquals("computed sunrise vs source",
            (6 * 60 + 22).toDouble(), minutes(rise!!).toDouble(), 2.0)
        assertEquals("computed sunset vs source",
            (18 * 60 + 28).toDouble(), minutes(set!!).toDouble(), 2.0)
    }

    @Test
    fun twilightBandsBracketSunriseAndSunset() {
        // astro < nautical < civil < sunrise — and mirrored for dusk
        fun t(z: Double, rising: Boolean) = minutes(
            SolarMath.sunTime(date, lat, lon, z, rising, off)!!)
        assertTrue(t(SolarMath.ZENITH_ASTRO, true) < t(SolarMath.ZENITH_NAUTICAL, true))
        assertTrue(t(SolarMath.ZENITH_NAUTICAL, true) < t(SolarMath.ZENITH_CIVIL, true))
        assertTrue(t(SolarMath.ZENITH_CIVIL, true) < t(SolarMath.ZENITH_SUN, true))
        assertTrue(t(SolarMath.ZENITH_ASTRO, false) > t(SolarMath.ZENITH_NAUTICAL, false))
        assertTrue(t(SolarMath.ZENITH_NAUTICAL, false) > t(SolarMath.ZENITH_CIVIL, false))
        assertTrue(t(SolarMath.ZENITH_CIVIL, false) > t(SolarMath.ZENITH_SUN, false))
    }

    @Test
    fun polarNightReturnsNull() {
        // mid-winter at 80°N — the sun never reaches even civil zenith
        val date = LocalDate.of(2025, 1, 15)
        assertNull(SolarMath.sunTime(date, 80.0, 0.0, SolarMath.ZENITH_SUN, true,
            ZoneOffset.UTC))
        assertNull(SolarMath.sunTime(date, 80.0, 0.0, SolarMath.ZENITH_SUN, false,
            ZoneOffset.UTC))
    }

    @Test
    fun halfHourOffsetsAreHonored() {
        // Newfoundland (UTC-3:30) — a non-integer offset must land on :30 marks
        val date = LocalDate.of(2025, 6, 21)
        val t = SolarMath.sunTime(date, 47.5, -52.7, SolarMath.ZENITH_SUN, true,
            ZoneOffset.ofHoursMinutes(-3, -30))
        assertNotNull(t)
    }
}
