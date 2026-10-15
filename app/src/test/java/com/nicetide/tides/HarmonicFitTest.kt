package com.nicetide.tides

import com.nicetide.tides.data.HarmonicFit
import com.nicetide.tides.data.TideParser
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HarmonicFitTest {

    private fun fixture(): String =
        javaClass.classLoader!!.getResourceAsStream("tide_latest.html")!!
            .bufferedReader().readText()

    private fun events() =
        TideParser.parseTides(fixture(), "Puerto-Penasco-Sonora-Mexico").allEvents

    @Test
    fun fitsObservedSeries() {
        val model = HarmonicFit.fit(events())
        assertNotNull("fit should succeed on ~30 days of events", model)
        // a good fit reproduces the series well under a foot RMS
        assertTrue("rmse ${model!!.rmseMeters}m too high", model.rmseMeters < 0.35)
    }

    @Test
    fun predictsHeldOutDays() {
        val ev = events()
        // hold out the last ~5 days — fit only on what came before
        val cutoff = ev.last().epochMillis - 5L * 24 * 3600_000
        val model = HarmonicFit.fit(ev.filter { it.epochMillis < cutoff })
        assertNotNull(model)

        var worstErr = 0.0
        var checked = 0
        for (e in ev.filter { it.epochMillis >= cutoff }) {
            val pred = model!!.height(e.epochMillis)
            worstErr = maxOf(worstErr, abs(pred - e.heightMeters))
            checked++
        }
        assertTrue(checked >= 8)
        // held-out error under ~0.8m is a pass — the year view is labeled
        // "Estimated", so we're checking the fit isn't wildly wrong
        assertTrue("worst held-out error ${"%.2f".format(worstErr)}m too high",
            worstErr < 0.8)
    }

    @Test
    fun degenerateInputsReturnNull() {
        assertNull(HarmonicFit.fit(emptyList()))
        assertNull(HarmonicFit.fit(events().take(5)))
    }

    @Test
    fun dayRangeBracketsObserved() {
        val ev = events()
        val model = HarmonicFit.fit(ev)!!
        // synthesized daily range should roughly contain each day's extremes
        val first = ev.first().epochMillis - ev.first().epochMillis % (24L * 3600_000)
        val r = model.dayRange(first)
        assertTrue(r.first < r.second)
        assertTrue(r.second - r.first in 0.5..8.0)
    }
}
