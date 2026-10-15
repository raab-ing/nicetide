package com.nicetide.tides

import com.nicetide.tides.data.TideParser
import com.nicetide.tides.data.TideType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class TideParserTest {

    private fun fixture(): String =
        javaClass.classLoader!!.getResourceAsStream("tide_latest.html")!!
            .bufferedReader().readText()

    @Test
    fun parsesLocationAndOffset() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        assertTrue(d.locationName.contains("Puerto Penasco"))
        assertEquals(-7.0, d.utcOffsetHours, 0.001)
    }

    @Test
    fun parsesAboutThirtyDays() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        assertTrue("expected >= 28 days, got ${d.days.size}", d.days.size >= 28)
    }

    @Test
    fun parsesTodayEvents() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        val offset = ZoneOffset.ofTotalSeconds((d.utcOffsetHours * 3600).toInt())
        val first = d.days.first()
        assertEquals(4, first.events.size)

        val e = first.events[0]
        assertEquals(TideType.HIGH, e.type)
        assertEquals(3.77, e.heightMeters, 0.001)
        val t = Instant.ofEpochMilli(e.epochMillis).atOffset(offset)
        assertEquals("00:04", t.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US)))
    }

    @Test
    fun parsesSunMoonTimes() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        assertNotNull(d.days.first().sunrise)
        assertNotNull(d.days.first().sunset)
        val withMoon = d.days.drop(1).firstOrNull { it.moonrise != null && it.moonset != null }
        assertNotNull("expected a day with moonrise+moonset", withMoon)
    }

    @Test
    fun parsesTodayMoonTimes() {
        // today's moonrise/moonset come from the positional moon-table attach
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        val first = d.days.first()
        assertNotNull("today's moonrise missing", first.moonrise)
        assertNotNull("today's moonset missing", first.moonset)
        assertNotNull("today's moon phase missing", first.moonPhase)
        assertNotNull("today's illumination missing", first.moonIllumination)
    }

    @Test
    fun parsesCoordinates() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        assertNotNull("station latitude missing", d.latitude)
        assertNotNull("station longitude missing", d.longitude)
        assertTrue(d.latitude!! in -90.0..90.0)
        assertTrue(d.longitude!! in -180.0..180.0)
    }

    @Test
    fun parsesMoonPhases() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        val withPhase = d.days.filter { it.moonPhase != null }
        assertTrue("expected moon phases on most days, got ${withPhase.size}/${d.days.size}",
            withPhase.size >= 28)
        val day = withPhase.first()
        assertNotNull(day.moonIllumination)
        assertTrue(day.moonIllumination!! in 0.0..1.0)
        // waxing then waning across the month — phases shouldn't all be identical
        assertTrue(withPhase.map { it.moonPhase }.distinct().size > 4)
    }

    @Test
    fun parsesMoonAge() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        val ages = d.days.mapNotNull { it.moonAgeDays }
        assertTrue("expected moon age on most days, got ${ages.size}/${d.days.size}",
            ages.size >= 28)
        assertTrue(ages.all { it in 0..30 })
        // ages advance day over day
        assertTrue(ages.zipWithNext().count { (a, b) -> b != a } > 10)
    }

    @Test
    fun parsesWeatherPeriods() {
        val d = TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico")
        assertTrue(d.weather.isNotEmpty())
    }
}
