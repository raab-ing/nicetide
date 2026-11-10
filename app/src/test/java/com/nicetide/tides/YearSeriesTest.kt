package com.nicetide.tides

import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideType
import com.nicetide.tides.data.eventsToYearDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class YearSeriesTest {

    private val utc = ZoneId.of("UTC")

    private fun at(date: LocalDate, hour: Int, min: Int = 0) =
        ZonedDateTime.of(date, LocalTime.of(hour, min), utc)
            .toInstant().toEpochMilli()

    /**
     * A mixed-tide day whose last extremum lands just past 00:00 — the
     * curve is still falling at midnight, so the day's true low sits far
     * below its last in-day event. Event-only bucketing compressed the
     * day into a stub; the envelope must fold in the boundary curve.
     */
    @Test
    fun `day range includes curve value at midnight boundary`() {
        val d = LocalDate.of(2026, 11, 12)
        val events = listOf(
            TideEvent(TideType.HIGH, at(d, 7, 38), 3.589),
            TideEvent(TideType.LOW,  at(d, 13, 13), 2.429),
            TideEvent(TideType.HIGH, at(d, 17, 20), 2.897),
            TideEvent(TideType.LOW,  at(d.plusDays(1), 0, 32), -0.340),
        )
        val days = eventsToYearDays(events, utc, d)
        // in-day events alone give min 2.429; interpolated curve at
        // 24:00 reaches ≈ -0.30
        assertTrue("boundary low should fold into the day range",
            days[0].minM < 0.5)
        assertEquals(3.589, days[0].maxM, 0.001)
        // the overnight low still counts for the day it lands on
        assertEquals(-0.340, days[1].minM, 0.001)
    }

    /** Ordinary semidiurnal day — boundary samples stay inside the
     *  event extremes, so the range is unchanged. */
    @Test
    fun `ordinary day keeps event extremes`() {
        val d = LocalDate.of(2026, 6, 1)
        val events = listOf(
            TideEvent(TideType.LOW,  at(d, 2, 0), 0.5),
            TideEvent(TideType.HIGH, at(d, 8, 0), 3.0),
            TideEvent(TideType.LOW,  at(d, 14, 0), 0.8),
            TideEvent(TideType.HIGH, at(d, 20, 0), 2.8),
            TideEvent(TideType.LOW,  at(d.plusDays(1), 2, 0), 0.4),
        )
        val days = eventsToYearDays(events, utc, d)
        assertEquals(0.5, days[0].minM, 0.001)
        assertEquals(3.0, days[0].maxM, 0.001)
        // next day's early low still lands on its own date
        assertEquals(0.4, days[1].minM, 0.001)
    }

    /** A day with no events at all still reports the curve's range —
     *  data gaps render as thin days, not holes. */
    @Test
    fun `empty day falls back to interpolated range`() {
        val d = LocalDate.of(2026, 6, 1)
        val events = listOf(
            TideEvent(TideType.LOW,  at(d, 2, 0), 0.5),
            TideEvent(TideType.HIGH, at(d, 8, 0), 3.0),
            TideEvent(TideType.LOW,  at(d, 14, 0), 0.7),
            TideEvent(TideType.HIGH, at(d, 20, 0), 2.9),
            // June 2 carries no events at all
            TideEvent(TideType.LOW,  at(d.plusDays(2), 2, 0), 0.4),
            TideEvent(TideType.HIGH, at(d.plusDays(2), 8, 0), 2.8),
            TideEvent(TideType.LOW,  at(d.plusDays(2), 14, 0), 0.9),
            TideEvent(TideType.HIGH, at(d.plusDays(2), 20, 0), 2.7),
        )
        val days = eventsToYearDays(events, utc, d)
        val j2 = days[1]   // June 2 — empty of events
        assertTrue(j2.minM < j2.maxM)
        assertTrue(j2.minM > 0.0 && j2.maxM < 3.0)
    }
}
