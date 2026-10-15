package com.nicetide.tides

import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideType
import com.nicetide.tides.notify.TideAlerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TideAlertsTest {

    private val t0 = 1_000_000_000_000L

    private fun ev(type: TideType, offsetMin: Long, h: Double = 4.5) =
        TideEvent(type, t0 + offsetMin * 60_000, h)

    @Test
    fun picksSoonestInsideWindow() {
        val events = listOf(ev(TideType.LOW, 20), ev(TideType.HIGH, 30), ev(TideType.HIGH, 200))
        val hit = TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "all")
        assertEquals(20 * 60_000L + t0, hit?.epochMillis)
    }

    @Test
    fun ignoresEventsBeyondLeadTime() {
        val events = listOf(ev(TideType.HIGH, 60), ev(TideType.HIGH, 300))
        assertNull(TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "all"))
    }

    @Test
    fun respectsKindFilter() {
        val events = listOf(ev(TideType.HIGH, 20), ev(TideType.LOW, 30))
        val hit = TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "low")
        assertEquals(TideType.LOW, hit?.type)
    }

    @Test
    fun alertsShortlyAfterEventPasses() {
        // worker may wake after the window opened but before the event —
        // or just after it; within the grace period still alert
        val events = listOf(ev(TideType.HIGH, -5), ev(TideType.HIGH, 400))
        val hit = TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "all")
        assertEquals(t0 - 5 * 60_000L, hit?.epochMillis)
    }

    @Test
    fun dropsOldEventsBeyondGrace() {
        val events = listOf(ev(TideType.HIGH, -30), ev(TideType.LOW, 300))
        assertNull(TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "all"))
    }

    @Test
    fun skipsHighsBelowThreshold() {
        // soonest candidate is a small high; the taller one beyond it wins
        val events = listOf(ev(TideType.HIGH, 20, 3.0), ev(TideType.HIGH, 40, 5.0))
        val hit = TideAlerts.nextAlertEvent(events, t0, 60 * 60_000L, "all", 4.0)
        assertEquals(t0 + 40 * 60_000L, hit?.epochMillis)
    }

    @Test
    fun thresholdDoesNotFilterLows() {
        val events = listOf(ev(TideType.LOW, 20, 0.1))
        val hit = TideAlerts.nextAlertEvent(events, t0, 45 * 60_000L, "all", 4.0)
        assertEquals(TideType.LOW, hit?.type)
    }

    @Test
    fun exceptionalThresholdPicksTopDecile() {
        // 10 highs 4.0..4.9 → p90 index 8 → 4.8
        val highs = (0..9).map { i -> ev(TideType.HIGH, i * 10L + 60, 4.0 + i / 10.0) }
        val thr = com.nicetide.tides.data.TideMath.exceptionalHighThreshold(highs)
        assertEquals(4.8, thr!!, 0.001)
    }

    @Test
    fun exceptionalThresholdNullWithoutHighs() {
        val events = listOf(ev(TideType.LOW, 60), ev(TideType.LOW, 120))
        assertNull(com.nicetide.tides.data.TideMath.exceptionalHighThreshold(events))
    }
}
