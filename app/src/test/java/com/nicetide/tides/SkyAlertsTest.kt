package com.nicetide.tides

import com.nicetide.tides.data.RocketLaunch
import com.nicetide.tides.data.SkyEvents
import com.nicetide.tides.notify.SkyAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SkyAlertsTest {

    private val zone = ZoneId.of("UTC")
    /** 2026-11-10T12:00Z — tomorrow is 2026-11-11. */
    private val now = Instant.parse("2026-11-10T12:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 11, 10)

    private fun skyEvent(kind: SkyEvents.SkyEvent.Kind, name: String,
        date: LocalDate, detail: String = "detail") =
        SkyEvents.SkyEvent(kind, name, date, detail)

    private fun launch(netMillis: Long, precision: String = "MIN",
        provider: String = "SpaceX", id: String = "id-1") = RocketLaunch(
        id = id, name = "Falcon 9 Block 5 | USSF-1", mission = "USSF-1",
        netMillis = netMillis, statusAbbrev = "Go",
        padName = "SLC-4E", site = "vafb", provider = provider,
        netPrecision = precision, slug = "falcon-9-ussf-1")

    // ---------------- sky events ----------------

    @Test
    fun showerFiresEveAndPeakNight() {
        val eve = skyEvent(SkyEvents.SkyEvent.Kind.SHOWER, "Leonids",
            today.plusDays(1))
        val fires = SkyAlerts.dueSkyFires(listOf(eve), today)
        assertEquals(1, fires.size)
        assertTrue(fires[0].key.contains(":eve"))
        assertTrue(fires[0].title.contains("tomorrow night"))
        assertFalse(fires[0].launch)

        val day = skyEvent(SkyEvents.SkyEvent.Kind.SHOWER, "Leonids", today)
        val dayFires = SkyAlerts.dueSkyFires(listOf(day), today)
        assertEquals(1, dayFires.size)
        assertTrue(dayFires[0].key.contains(":day"))
        assertTrue(dayFires[0].title.contains("peaks tonight"))
    }

    @Test
    fun showerOutsideWindowStaysQuiet() {
        val e = skyEvent(SkyEvents.SkyEvent.Kind.SHOWER, "Geminids",
            today.plusDays(2))
        assertTrue(SkyAlerts.dueSkyFires(listOf(e), today).isEmpty())
    }

    @Test
    fun fullMoonEveAlwaysFires() {
        val e = skyEvent(SkyEvents.SkyEvent.Kind.FULL_MOON, "Hunter's Moon",
            today.plusDays(1), "Next full moon")
        val fires = SkyAlerts.dueSkyFires(listOf(e), today)
        assertEquals(1, fires.size)
        assertTrue(fires[0].title.contains("tomorrow night"))
    }

    @Test
    fun regularFullMoonDayIsQuiet() {
        val e = skyEvent(SkyEvents.SkyEvent.Kind.FULL_MOON, "Wolf Moon",
            today, "Next full moon")
        assertTrue(SkyAlerts.dueSkyFires(listOf(e), today).isEmpty())
    }

    @Test
    fun supermoonEarnsSameNightCard() {
        val detail = "Perigee full moon — \u201csupermoon\u201d, larger tide range"
        val e = skyEvent(SkyEvents.SkyEvent.Kind.FULL_MOON, "Cold Moon",
            today, detail)
        val fires = SkyAlerts.dueSkyFires(listOf(e), today)
        assertEquals(1, fires.size)
        assertTrue(fires[0].title.contains("Supermoon"))
    }

    @Test
    fun eclipseHeadsUpInsideThreeDays() {
        val e3 = skyEvent(SkyEvents.SkyEvent.Kind.ECLIPSE,
            "Total solar eclipse", today.plusDays(3), "S. America")
        val f3 = SkyAlerts.dueSkyFires(listOf(e3), today)
        assertEquals(1, f3.size)
        assertTrue(f3[0].title.contains("in 3 days"))

        val e0 = e3.copy(date = today)
        val f0 = SkyAlerts.dueSkyFires(listOf(e0), today)
        assertTrue(f0[0].title.endsWith("today"))

        val e4 = e3.copy(date = today.plusDays(4))
        assertTrue(SkyAlerts.dueSkyFires(listOf(e4), today).isEmpty())
    }

    // ---------------- launches ----------------

    @Test
    fun launchEveFiresDayBefore() {
        // 2026-11-11T20:00Z — tomorrow, ~32 h out
        val l = launch(Instant.parse("2026-11-11T20:00:00Z").toEpochMilli())
        val fires = SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12")
        assertEquals(1, fires.size)
        assertTrue(fires[0].key.contains(":eve:"))
        assertTrue(fires[0].title.contains("launches tomorrow"))
        assertEquals("launch:id-1", fires[0].group)
        assertTrue(fires[0].body.contains("Vandenberg"))
        assertTrue(fires[0].body.contains("NET"))
    }

    @Test
    fun launchSoonWindowPostsCountdown() {
        val l = launch(now + 2 * 3600_000L)
        val fires = SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12")
        assertEquals(1, fires.size)
        assertTrue(fires[0].key.contains(":soon:"))
        assertTrue(fires[0].title.contains("in ~2h"))
    }

    @Test
    fun launchWindowNowInsideThirtyMinutes() {
        val l = launch(now + 10 * 60_000L)
        val fires = SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12")
        assertEquals(1, fires.size)
        assertTrue(fires[0].key.contains(":now:"))
        assertTrue(fires[0].title.contains("Launch window"))
    }

    @Test
    fun soonBeatsEveWhenBothCouldMatch() {
        // now = Nov 10 22:00Z, launch Nov 11 01:00Z — tomorrow's date but
        // only 3 h out: the countdown card wins over the day-before card
        val lateNow = Instant.parse("2026-11-10T22:00:00Z").toEpochMilli()
        val l = launch(Instant.parse("2026-11-11T01:00:00Z").toEpochMilli())
        val fires = SkyAlerts.dueLaunchFires(listOf(l), lateNow, zone, "12")
        assertEquals(1, fires.size)
        assertTrue(fires[0].key.contains(":soon:"))
    }

    @Test
    fun placeholderPrecisionNeverFires() {
        val l = launch(now + 3600_000L, precision = "DAY")
        assertTrue(SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12").isEmpty())
    }

    @Test
    fun longPastLaunchIsSkipped() {
        val l = launch(now - 45 * 60_000L)
        assertTrue(SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12").isEmpty())
        // …but just inside the grace window still counts as "now"
        val recent = launch(now - 10 * 60_000L)
        assertNotNull(SkyAlerts.dueLaunchFires(
            listOf(recent), now, zone, "12").firstOrNull())
    }

    @Test
    fun launchLaterTodayWaitsForCountdown() {
        // 8 h out, same date — no eve (that's tomorrow-only), no soon yet
        val l = launch(now + 8 * 3600_000L)
        assertTrue(SkyAlerts.dueLaunchFires(listOf(l), now, zone, "12").isEmpty())
    }

    // ---------------- staleness ----------------

    @Test
    fun skyEntriesStaleAfterTheirDate() {
        val past = "sky:SHOWER:Leonids:2026-11-09:day|d:2026-11-09"
        val todayEntry = "sky:SHOWER:Leonids:2026-11-10:day|d:2026-11-10"
        assertTrue(SkyAlerts.isStale(past, today, now))
        assertFalse(SkyAlerts.isStale(todayEntry, today, now))
    }

    @Test
    fun launchEntriesStaleSixHoursPastNet() {
        val oldNet = now - 7 * 3600_000L
        val freshNet = now - 3600_000L
        assertTrue(SkyAlerts.isStale(
            "launch:id-1:soon:1|t:$oldNet", today, now))
        assertFalse(SkyAlerts.isStale(
            "launch:id-1:soon:1|t:$freshNet", today, now))
    }

    @Test
    fun malformedEntriesAreStale() {
        assertTrue(SkyAlerts.isStale("garbage", today, now))
    }
}
