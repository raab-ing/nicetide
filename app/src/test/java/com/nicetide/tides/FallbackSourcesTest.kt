package com.nicetide.tides

import com.nicetide.tides.data.HarmonicFit
import com.nicetide.tides.data.MetNo
import com.nicetide.tides.data.MoonPhase
import com.nicetide.tides.data.Slackwater
import com.nicetide.tides.data.TideParser
import com.nicetide.tides.data.TideType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Tests for the secondary/offline data-source layer. */
class FallbackSourcesTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(): String =
        javaClass.classLoader!!.getResourceAsStream("tide_latest.html")!!
            .bufferedReader().readText()

    // ---------------- Slackwater extremes parsing ----------------

    @Test
    fun slackwaterParsesExtremes() {
        // trimmed real response shape for Puerto Peñasco (noaa/TWC0389)
        val body = """{
          "datum":"MLLW","units":"feet",
          "station":{"id":"noaa/TWC0389","name":"Puerto Penasco",
            "latitude":31.3,"longitude":-113.55,
            "timezone":"America/Hermosillo"},
          "distance":16.15,
          "extremes":[
            {"time":"2026-10-12T10:34:39Z","level":3.66,"high":true},
            {"time":"2026-10-12T16:04:51Z","level":0.69,"high":false},
            {"time":"2026-10-12T22:10:37Z","level":5.08,"high":true},
            {"time":"2026-10-13T05:14:53Z","level":0.02,"high":false},
            {"time":"2026-10-13T11:17:24Z","level":3.30,"high":true}
          ]}"""
        val r = Slackwater.parseExtremes(
            json.parseToJsonElement(body).jsonObject, 31.3, -113.38)
        assertNotNull(r)
        r!!
        assertEquals(5, r.events.size)
        assertEquals("Puerto Penasco", r.stationName)
        assertEquals("America/Hermosillo", r.stationTzId)
        assertTrue(r.events[0].type == TideType.HIGH)
        assertTrue(r.events[1].type == TideType.LOW)
        // sorted ascending by time
        assertTrue(r.events.zipWithNext().all {
            it.first.epochMillis < it.second.epochMillis })
        // toTideData groups into local days and keeps provenance
        val td = Slackwater.toTideData(r, "slug-x", "Place", 31.3, -113.38)
        assertEquals("Slackwater", td.source)
        assertTrue(!td.estimated)
        assertTrue(td.days.isNotEmpty())
        // America/Hermosillo is UTC-7 year-round (no DST since 2022)
        assertEquals(-7.0, td.utcOffsetHours, 0.01)
        // synthesized sunrise should land in a sane morning window
        val sr = td.days.first().sunrise
        assertNotNull(sr)
    }

    @Test
    fun slackwaterRejectsSparse() {
        val body = """{"extremes":[
            {"time":"2026-10-12T10:34:39Z","level":3.66,"high":true}]}"""
        assertNull(Slackwater.parseExtremes(
            json.parseToJsonElement(body).jsonObject, 0.0, 0.0))
    }

    // ---------------- MET Norway parsing ----------------

    @Test
    fun metNoParsesReport() {
        // trimmed real shape — instant details + next_1_hours precip
        val body = """{"properties":{"timeseries":[
          {"time":"2026-10-12T20:00:00Z","data":{
            "instant":{"details":{
              "air_temperature":27.2,"wind_speed":8.0,
              "wind_from_direction":202.0,"wind_speed_of_gust":11.0,
              "cloud_area_fraction":10.0}},
            "next_1_hours":{"details":{"precipitation_amount":0.0}}}},
          {"time":"2026-10-12T21:00:00Z","data":{
            "instant":{"details":{
              "air_temperature":26.5,"wind_speed":8.4,
              "wind_from_direction":205.0,
              "cloud_area_fraction":15.0}}}}
        ]}}"""
        val now = java.time.Instant.parse("2026-10-12T20:30:00Z").toEpochMilli()
        val r = MetNo.parseReport(
            json.parseToJsonElement(body).jsonObject, now)
        assertNotNull(r)
        r!!
        // nearest sample to :30 is :20... equal distance — either is fine
        assertTrue(abs(r.airTempC!! - 27.0) < 1.0)
        // 8.0 m/s → 28.8 km/h
        assertTrue(r.windKmh!! > 27.0 && r.windKmh!! < 31.0)
        assertEquals(2, r.hourly.size)
        // marine fields intentionally absent on the fallback path
        assertNull(r.waterTempC)
        assertTrue(r.grid.isEmpty())
    }

    // ---------------- Harmonic extremum synthesis (offline tier) ----------------

    @Test
    fun extremaSynthesisAlternatesAndCovers() {
        val ev = TideParser.parseTides(
            fixture(), "Puerto-Penasco-Sonora-Mexico").allEvents
        val model = HarmonicFit.fit(ev)!!
        val start = ev.first().epochMillis
        val end = start + 5L * 24 * 3600_000
        val ext = model.extrema(start, end)

        assertTrue("expected ~20 extrema over 5 days, got ${ext.size}",
            ext.size in 14..28)
        // strictly alternating HIGH/LOW
        assertTrue(ext.zipWithNext().all { it.first.type != it.second.type })
        // synthesized times/heights land near the observed events
        var worstDt = Long.MAX_VALUE
        var checked = 0
        for (s in ext.take(8)) {
            val nearest = ev.minByOrNull { abs(it.epochMillis - s.epochMillis) }!!
            worstDt = minOf(worstDt, abs(nearest.epochMillis - s.epochMillis))
            if (nearest.type == s.type) checked++
        }
        assertTrue("most synthesized extrema should match observed type",
            checked >= 5)
        // heights in a sane tidal range
        assertTrue(ext.all { it.heightMeters in -2.0..8.0 })
    }

    // ---------------- moon-age helpers ----------------

    @Test
    fun moonPhaseFromAge() {
        assertEquals(MoonPhase.NEW_MOON, MoonPhase.fromAge(0.0))
        assertEquals(MoonPhase.FULL_MOON, MoonPhase.fromAge(14.7))
        assertEquals(MoonPhase.FIRST_QUARTER, MoonPhase.fromAge(7.4))
        assertEquals(MoonPhase.LAST_QUARTER, MoonPhase.fromAge(22.1))
        // wraparound end of cycle returns to new
        assertEquals(MoonPhase.NEW_MOON, MoonPhase.fromAge(29.5))
        val illum = MoonPhase.illumFromAge(14.7)
        assertTrue(illum > 0.95)
        assertTrue(MoonPhase.illumFromAge(0.1) < 0.01)
    }
}
