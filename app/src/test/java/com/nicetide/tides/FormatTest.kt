package com.nicetide.tides

import com.nicetide.tides.ui.Format
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    /** The 2025-11-02 US fall-back: 02:00 local repeats. A fixed
     *  offset captured in October (EDT, -4) renders post-transition
     *  times an hour late; a real ZoneId resolves rules per-instant. */
    @Test
    fun dstBoundaryResolvesPerInstant() {
        val zone = ZoneId.of("America/New_York")
        // 05:00Z = 01:00 EDT; 07:00Z = 02:00 EST (transition at 06:00Z)
        assertEquals("01:00", Format.time(Instant.parse("2025-11-02T05:00:00Z").toEpochMilli(), zone, "24"))
        assertEquals("02:00", Format.time(Instant.parse("2025-11-02T07:00:00Z").toEpochMilli(), zone, "24"))
    }

    /** Same boundary a fixed-offset bug would get wrong: formatting a
     *  December event while "now" sits in October must already use EST. */
    @Test
    fun farSideOfDstUsesWinterOffset() {
        val zone = ZoneId.of("America/New_York")
        val dec = Instant.parse("2025-12-15T12:00:00Z")
        assertEquals("07:00", Format.time(dec.toEpochMilli(), zone, "24")) // EST -5, not EDT -4
    }

    @Test
    fun displayOffsetDeviceModeReturnsZoneId() {
        val data = tideData(utcOffsetHours = -8.0)
        val zone = Format.displayOffset(data, "device")
        assertEquals(ZoneId.systemDefault(), zone)
    }

    @Test
    fun displayOffsetStationModeIsFixed() {
        val data = tideData(utcOffsetHours = -8.0)
        val zone = Format.displayOffset(data, "station")
        assertTrue(zone is ZoneOffset || zone.rules.isFixedOffset)
        assertEquals(-8 * 3600, zone.rules.getOffset(Instant.EPOCH).totalSeconds)
    }

    @Test
    fun fixedStationOffsetShowsSameHourAllYear() {
        // A station zone fixed at -8 renders identical wall-clock rules in
        // July and January — station-local predictions stay stable.
        val zone = ZoneOffset.ofHours(-8)
        val jul = Format.time(Instant.parse("2025-07-15T12:00:00Z").toEpochMilli(), zone, "24")
        val jan = Format.time(Instant.parse("2025-01-15T12:00:00Z").toEpochMilli(), zone, "24")
        assertEquals(jul, jan)
        assertEquals("04:00", jul)
    }

    @Test
    fun dayLabelTodayTomorrow() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        assertTrue(Format.dayLabel(today, zone).endsWith(", Today"))
        assertTrue(Format.dayLabel(today.plusDays(1), zone).endsWith(", Tomorrow"))
    }

    private fun tideData(utcOffsetHours: Double) = com.nicetide.tides.data.TideData(
        locationSlug = "test",
        locationName = "Test",
        utcOffsetHours = utcOffsetHours,
        fetchedAt = 0L,
        days = emptyList(),
    )
}
