package com.nicetide.tides

import com.nicetide.tides.data.CurrentType
import com.nicetide.tides.data.NoaaCoOps
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * NOAA CO-OPS currents_predictions parsing — fixture is a real response from
 * station ACT0091 (Eastport, Friar Roads), interval=MAX_SLACK, GMT.
 */
class CurrentsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(): String =
        javaClass.classLoader!!.getResourceAsStream("currents_act0091.json")!!
            .bufferedReader().readText()

    @Test
    fun parsesAllEvents() {
        val ev = NoaaCoOps.parseCurrents(json, fixture())
        assertNotNull(ev)
        assertEquals(8, ev!!.size)
    }

    @Test
    fun slackEventsAreZeroKnotsNoDirection() {
        val ev = NoaaCoOps.parseCurrents(json, fixture())!!
        val slacks = ev.filter { it.type == CurrentType.SLACK }
        assertEquals(4, slacks.size)
        assertTrue(slacks.all { it.speedKn == 0.0 })
        assertTrue(slacks.all { it.dirDeg == null })
    }

    @Test
    fun floodAndEbbCarrySpeedAndDirection() {
        val ev = NoaaCoOps.parseCurrents(json, fixture())!!
        val floods = ev.filter { it.type == CurrentType.FLOOD }
        val ebbs = ev.filter { it.type == CurrentType.EBB }
        assertEquals(2, floods.size)
        assertEquals(2, ebbs.size)
        // real fixture: floods run toward 210°, ebbs toward 40°
        assertTrue(floods.all { it.dirDeg == 210 })
        assertTrue(ebbs.all { it.dirDeg == 40 })
        assertTrue(floods.all { it.speedKn > 0 })
        assertTrue(ebbs.all { it.speedKn > 0 })
        // Velocity_Major is signed upstream — ebb must surface positive speed
        assertEquals(2.35, ebbs.first().speedKn, 0.01)
    }

    @Test
    fun eventsAreTimeSortedAndGmt() {
        val ev = NoaaCoOps.parseCurrents(json, fixture())!!
        assertTrue(ev.zipWithNext().all { (a, b) -> a.epochMillis <= b.epochMillis })
        // first event "2026-10-15 01:01" GMT
        val first = Instant.ofEpochMilli(ev.first().epochMillis)
            .atOffset(ZoneOffset.UTC)
        assertEquals(1, first.hour)
        assertEquals(1, first.minute)
        assertEquals(15, first.dayOfMonth)
    }

    @Test
    fun emptyResponseReturnsNull() {
        assertNull(NoaaCoOps.parseCurrents(json, """{"current_predictions":{"cp":[]}}"""))
        assertNull(NoaaCoOps.parseCurrents(json, """{"error":{"message":"x"}}"""))
        assertNull(NoaaCoOps.parseCurrents(json, "not json"))
    }
}
