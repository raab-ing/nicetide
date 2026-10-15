package com.nicetide.tides

import com.nicetide.tides.data.DayTides
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TideMathTest {

    private fun ev(t: Long, h: Double, type: TideType) =
        TideEvent(type, t, h)

    // a full semi-diurnal day: L(1.0)@0h H(4.0)@6h L(0.8)@12h H(3.8)@18h
    private val day = listOf(
        ev(0L, 1.0, TideType.LOW),
        ev(6L * 3600_000, 4.0, TideType.HIGH),
        ev(12L * 3600_000, 0.8, TideType.LOW),
        ev(18L * 3600_000, 3.8, TideType.HIGH),
    )

    @Test
    fun heightAtInterpolatesMidpointSymmetrically() {
        // cosine midpoint between L(1.0) and H(4.0) is exactly 2.5
        val mid = TideMath.heightAt(day, 3L * 3600_000)!!
        assertEquals(2.5, mid, 1e-9)
    }

    @Test
    fun heightAtHitsExtremaExactly() {
        assertEquals(4.0, TideMath.heightAt(day, 6L * 3600_000)!!, 1e-9)
        assertEquals(0.8, TideMath.heightAt(day, 12L * 3600_000)!!, 1e-9)
    }

    @Test
    fun heightAtClampsOutsideWindow() {
        assertEquals(1.0, TideMath.heightAt(day, -3600_000)!!, 1e-9)
        assertEquals(3.8, TideMath.heightAt(day, 24L * 3600_000)!!, 1e-9)
    }

    @Test
    fun heightAtEmptyReturnsNull() {
        assertNull(TideMath.heightAt(emptyList(), 0L))
    }

    @Test
    fun heightAtUnsortedInputStillSorted() {
        val shuffled = listOf(day[2], day[0], day[3], day[1])
        assertEquals(2.5, TideMath.heightAt(shuffled, 3L * 3600_000)!!, 1e-9)
    }

    @Test
    fun nextAndPrevEventsBracketNow() {
        val now = 7L * 3600_000
        assertEquals(12L * 3600_000, TideMath.nextEvent(day, now)!!.epochMillis)
        assertEquals(6L * 3600_000, TideMath.prevEvent(day, now)!!.epochMillis)
        assertNull(TideMath.nextEvent(day, 19L * 3600_000))
        assertNull(TideMath.prevEvent(day, -1L))
    }

    @Test
    fun isRisingFollowsNextEventType() {
        assertTrue(TideMath.isRising(day, 3L * 3600_000))   // next is HIGH
        assertFalse(TideMath.isRising(day, 7L * 3600_000))  // next is LOW
    }

    @Test
    fun countdownFloorsAtZero() {
        val e = day[1]
        assertEquals(0L, TideMath.countdownTo(e, e.epochMillis + 1))
        assertEquals(3600_000L, TideMath.countdownTo(e, e.epochMillis - 3600_000))
    }

    @Test
    fun windowedHeightRangeFitsVisibleEvents() {
        // window covering only the first low→high swing
        val (lo, hi) = TideMath.heightRange(day, 0L, 7L * 3600_000)
        assertTrue(lo < 1.0 && hi > 4.0)
        // global fallback stays wider than the window
        val (gLo, gHi) = TideMath.heightRange(day)
        assertTrue(gLo <= lo && gHi >= hi)
    }

    @Test
    fun samplerMatchesScalarHeightAt() {
        val s = TideMath.sampler(day)
        for (t in longArrayOf(-1000L, 0L, 3600_000L, 6L * 3600_000,
            9L * 3600_000, 18L * 3600_000, 30L * 3600_000)) {
            assertEquals(TideMath.heightAt(day, t)!!, s.at(t)!!, 1e-9)
        }
    }

    @Test
    fun samplerRewindsForNonMonotonicQueries() {
        val s = TideMath.sampler(day)
        s.at(9L * 3600_000)                 // cursor advances past 6h high
        assertEquals(2.5, s.at(3L * 3600_000)!!, 1e-9)  // rewind still exact
    }

    @Test
    fun extremeTidesNeedsEnoughEvents() {
        // fewer than 8 lows or highs → null, never a fake threshold
        val thin = listOf(DayTides("2026-01-01", day.take(2)))
        assertNull(TideMath.extremeTides(thin, 0L))
    }

    @Test
    fun extremeTidesFindsKingsAndMinuses() {
        // 20 days of 4 events each → deciles meaningful; the extreme
        // events sit on days 0/1 so they fall inside the take(6) window
        val days = (0 until 20).map { i ->
            val base = i * 24L * 3600_000
            val king = if (i == 0) 4.6 else 4.0
            val minus = if (i == 1) 0.2 else 0.8
            DayTides("2026-01-${"%02d".format(i + 1)}", listOf(
                ev(base, 1.0, TideType.LOW),
                ev(base + 6L * 3600_000, king, TideType.HIGH),
                ev(base + 12L * 3600_000, minus, TideType.LOW),
                ev(base + 18L * 3600_000, 3.8, TideType.HIGH),
            ))
        }
        val ex = TideMath.extremeTides(days, now = -1L)!!
        assertTrue(ex.kings.any { it.epochMillis == 6L * 3600_000 })
        assertTrue(ex.minus.any { it.epochMillis == 24L * 3600_000 + 12L * 3600_000 })
    }

    @Test
    fun extremeTidesExcludesPastEvents() {
        val days = (0 until 20).map { i ->
            val base = i * 24L * 3600_000
            DayTides("2026-01-${"%02d".format(i + 1)}", listOf(
                ev(base, 1.0, TideType.LOW),
                ev(base + 6L * 3600_000, 4.6, TideType.HIGH),  // every high is "king"
                ev(base + 12L * 3600_000, 0.2, TideType.LOW),
                ev(base + 18L * 3600_000, 3.8, TideType.HIGH),
            ))
        }
        // "now" lands mid-window — past kings must not resurface
        val now = 10L * 24 * 3600_000 + 7L * 3600_000
        val ex = TideMath.extremeTides(days, now = now)!!
        assertTrue(ex.kings.all { it.epochMillis > now })
        assertTrue(ex.minus.all { it.epochMillis > now })
    }

    @Test
    fun nightIntervalsClampToWindow() {
        val days = listOf(
            DayTides("2026-06-01", emptyList(), sunrise = 100L, sunset = 500L),
            DayTides("2026-06-02", emptyList(), sunrise = 900L, sunset = 1300L),
        )
        val nights = TideMath.nightIntervals(days, 0L, 1000L)
        assertEquals(1, nights.size)
        assertEquals(500L..900L, nights[0])
    }

    @Test
    fun formatCountdownCompacts() {
        assertEquals("3h 5m", TideMath.formatCountdown(3L * 3600_000 + 5L * 60_000))
        assertEquals("42m", TideMath.formatCountdown(42L * 60_000))
    }

    // ---- flow & twelfths ----

    @Test
    fun flowPeaksMidCycle() {
        // halfway L(1.0)@0h → H(4.0)@6h the level moves fastest
        val f = TideMath.flowAt(day, 3L * 3600_000)!!
        assertEquals(1.0, f.fraction, 1e-6)
        assertTrue(f.rising)
        assertEquals(0.5, f.through, 1e-9)
    }

    @Test
    fun flowIsSlackAtExtrema() {
        val atHigh = TideMath.flowAt(day, 6L * 3600_000)!!
        assertEquals(0.0, atHigh.fraction, 1e-6)
        assertFalse(atHigh.rising)   // next move is the ebb
        val atLow = TideMath.flowAt(day, 0L)!!
        assertEquals(0.0, atLow.fraction, 1e-6)
        assertTrue(atLow.rising)
    }

    @Test
    fun flowNullOutsideEvents() {
        assertNull(TideMath.flowAt(day, -3600_000))
        assertNull(TideMath.flowAt(day, 24L * 3600_000))
        assertNull(TideMath.flowAt(emptyList(), 0L))
    }

    @Test
    fun twelfthsSharesPeakInMiddleHours() {
        val f = TideMath.flowAt(day, 3L * 3600_000)!!
        assertEquals(1.0, f.sixthShares.sum(), 1e-9)
        // rule-of-twelfths shape: hour 1 < hour 3, hour 6 < hour 4
        assertTrue(f.sixthShares[0] < f.sixthShares[2])
        assertTrue(f.sixthShares[5] < f.sixthShares[3])
        assertEquals(3, f.activeSixth)
    }

    @Test
    fun twelfthsActiveSixthTracksCycle() {
        // first hour of the L→H half-cycle is sixth 0
        val early = TideMath.flowAt(day, 30L * 60_000)!!
        assertEquals(0, early.activeSixth)
        // last hour before the high is sixth 5
        val late = TideMath.flowAt(day, 5L * 3600_000 + 30 * 60_000)!!
        assertEquals(5, late.activeSixth)
    }

    // ---- range index ----

    private fun dayOf(date: String, lo: Double, hi: Double, base: Long) =
        DayTides(date, listOf(
            ev(base, lo, TideType.LOW),
            ev(base + 6 * 3600_000, hi, TideType.HIGH)))

    @Test
    fun rangeIndexScalesToWindowMax() {
        val big = dayOf("2023-11-14", 0.5, 4.5, 0L)          // range 4.0
        val half = dayOf("2023-11-15", 1.5, 3.5, 86400_000L) // range 2.0
        val days = listOf(big, half)
        assertEquals(100, TideMath.rangeIndex(big, days))
        assertEquals(50, TideMath.rangeIndex(half, days))
    }

    @Test
    fun rangeIndexNullOnDegenerateDays() {
        val oneEvent = DayTides("2023-11-14",
            listOf(ev(0L, 1.0, TideType.LOW)))
        assertNull(TideMath.rangeIndex(oneEvent, listOf(oneEvent)))
        assertNull(TideMath.rangeIndex(
            DayTides("2023-11-14", emptyList()), emptyList()))
    }
}
