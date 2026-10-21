package com.nicetide.tides.data

import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

/**
 * Tide curve math. The source data only gives high/low extrema, so the
 * continuous curve is approximated with cosine interpolation between
 * consecutive extrema — the standard approach used by tide apps.
 */
object TideMath {

    /** Estimated water height in metres at [timeMillis]. */
    fun heightAt(events: List<TideEvent>, timeMillis: Long): Double? {
        if (events.isEmpty()) return null
        val sorted = events.sortedBy { it.epochMillis }
        if (timeMillis <= sorted.first().epochMillis) return sorted.first().heightMeters
        if (timeMillis >= sorted.last().epochMillis) return sorted.last().heightMeters

        var prev = sorted.first()
        for (next in sorted) {
            if (next.epochMillis >= timeMillis) {
                val span = (next.epochMillis - prev.epochMillis).toDouble()
                if (span <= 0) return next.heightMeters
                val x = (timeMillis - prev.epochMillis) / span
                val f = (1 - cos(PI * x)) / 2
                return prev.heightMeters + (next.heightMeters - prev.heightMeters) * f
            }
            prev = next
        }
        return sorted.last().heightMeters
    }

    /** First event strictly after [timeMillis], or null. */
    fun nextEvent(events: List<TideEvent>, timeMillis: Long): TideEvent? =
        events.firstOrNull { it.epochMillis > timeMillis }

    /** Most recent event at or before [timeMillis], or null. */
    fun prevEvent(events: List<TideEvent>, timeMillis: Long): TideEvent? =
        events.lastOrNull { it.epochMillis <= timeMillis }

    /** True when the tide is coming in (next extremum is a HIGH). */
    fun isRising(events: List<TideEvent>, timeMillis: Long): Boolean =
        nextEvent(events, timeMillis)?.type == TideType.HIGH

    /** Milliseconds until [event] from [timeMillis]; 0 if already past. */
    fun countdownTo(event: TideEvent, timeMillis: Long): Long =
        (event.epochMillis - timeMillis).coerceAtLeast(0)

    /**
     * Published extrema this far apart imply the provider skipped a shallow
     * extremum — a semidiurnal or mixed station cannot physically run a
     * single 9h+ half-cycle, so the plain cosine draws a misleadingly
     * smooth arc through the gap. Inside such gaps the curve is instead
     * shaped by the station's own harmonic fit (see [guidedHeight]); where
     * the fit genuinely agrees with the cosine — e.g. a truly diurnal
     * stretch — its correction is ~0 and nothing changes.
     */
    const val GUIDED_GAP_MILLIS: Long = 9L * 3600_000

    /**
     * Guidance is only trusted when the harmonic fit demonstrably
     * reproduces this station's own published extrema — a fit worse than
     * this has no authority to reshape the curve, and the plain cosine
     * stays.
     */
    const val GUIDED_MAX_RMSE_METERS: Double = 0.25

    /**
     * Height inside a wide extrema gap, shaped by the station's harmonic
     * fit. Cosine-interpolates the published anchors exactly, then adds the
     * fit's deviation from *its own* cosine between the same anchors — the
     * residual is ~0 at both ends, so the real published values are hit
     * exactly while the interior restores the mixed-tide shoulder the
     * provider didn't list.
     */
    fun guidedHeight(prev: TideEvent, next: TideEvent, t: Long, model: HarmonicFit.Model): Double {
        val span = (next.epochMillis - prev.epochMillis).toDouble()
        if (span <= 0) return next.heightMeters
        val f = (1 - cos(PI * (t - prev.epochMillis) / span)) / 2
        val base = prev.heightMeters + (next.heightMeters - prev.heightMeters) * f
        val m1 = model.height(prev.epochMillis)
        val m2 = model.height(next.epochMillis)
        return base + (model.height(t) - (m1 + (m2 - m1) * f))
    }

    /** Min/max heights across all events — used to set chart y-bounds. */
    fun heightRange(events: List<TideEvent>): Pair<Double, Double> {
        if (events.isEmpty()) return -1.0 to 1.0
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        for (e in events) {
            if (e.heightMeters < min) min = e.heightMeters
            if (e.heightMeters > max) max = e.heightMeters
        }
        val pad = (max - min) * 0.08
        return (min - pad) to (max + pad)
    }

    /**
     * Min/max heights over the visible window only — zooms the y-axis to what
     * is actually on screen so waves stay tall instead of being flattened by
     * distant extremes. Falls back to the full range when nothing is visible.
     */
    fun heightRange(events: List<TideEvent>, fromMillis: Long, toMillis: Long): Pair<Double, Double> {
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        var any = false
        for (e in events) {
            if (e.epochMillis in fromMillis..toMillis) {
                if (e.heightMeters < min) min = e.heightMeters
                if (e.heightMeters > max) max = e.heightMeters
                any = true
            }
        }
        // interpolated heights at the window edges so the curve never clips
        for (t in longArrayOf(fromMillis, toMillis)) {
            heightAt(events, t)?.let {
                if (it < min) min = it
                if (it > max) max = it
                any = true
            }
        }
        if (!any) return heightRange(events)
        val pad = (max - min) * 0.08
        return (min - pad) to (max + pad)
    }

    /**
     * Night intervals (epoch-millis pairs) covering [fromMillis, toMillis].
     * Each day emits two independent bands — dawn (midnight→sunrise) and
     * dusk (sunset→midnight) — so the first day in the series keeps its
     * morning band instead of needing yesterday's record. Abutting bands
     * merge, so consecutive days still read as one continuous night.
     * [offset] is the station zone the `date` strings live in.
     */
    fun nightIntervals(
        days: List<DayTides>, fromMillis: Long, toMillis: Long,
        offset: java.time.ZoneId,
    ): List<LongRange> {
        val out = mutableListOf<LongRange>()
        for (d in days) {
            val date = runCatching { LocalDate.parse(d.date) }.getOrNull()
                ?: continue
            val d0 = date.atStartOfDay().atZone(offset)
                .toInstant().toEpochMilli()
            val d1 = date.plusDays(1).atStartOfDay().atZone(offset)
                .toInstant().toEpochMilli()
            d.sunrise?.let {
                if (it > d0) out += maxOf(d0, fromMillis)..minOf(it, toMillis)
            }
            d.sunset?.let {
                if (it < d1) out += maxOf(it, fromMillis)..minOf(d1, toMillis)
            }
        }
        val merged = mutableListOf<LongRange>()
        for (r in out.sortedBy { it.first }) {
            val last = merged.lastOrNull()
            if (last != null && r.first <= last.last) {
                merged[merged.lastIndex] =
                    last.first..maxOf(last.last, r.last)
            } else merged += r
        }
        return merged.filter { it.last > it.first }
    }

    /**
     * Sequential sampler over sorted events for chart pixel sweeps — keeps a
     * cursor index so queries cost O(1) amortized instead of re-sorting and
     * linearly scanning the whole list per call. Safe for non-monotonic
     * queries (rewinds the cursor when needed). Not thread-safe.
     */
    class HeightSampler(
        events: List<TideEvent>,
        private val model: HarmonicFit.Model? = null,
    ) {
        val sorted = events.sortedBy { it.epochMillis }
        private var i = 0   // index of the last event at-or-before the last query
        private val guided = model != null &&
            model.rmseMeters <= GUIDED_MAX_RMSE_METERS

        fun at(t: Long): Double? {
            if (sorted.isEmpty()) return null
            if (t <= sorted.first().epochMillis) return sorted.first().heightMeters
            while (i > 0 && sorted[i].epochMillis > t) i--
            while (i + 1 < sorted.size && sorted[i + 1].epochMillis <= t) i++
            val prev = sorted[i]
            if (i + 1 >= sorted.size) return prev.heightMeters
            val next = sorted[i + 1]
            val span = (next.epochMillis - prev.epochMillis).toDouble()
            if (span <= 0) return next.heightMeters
            if (guided && span > GUIDED_GAP_MILLIS)
                return guidedHeight(prev, next, t, model!!)
            val x = (t - prev.epochMillis) / span
            val f = (1 - cos(PI * x)) / 2
            return prev.heightMeters + (next.heightMeters - prev.heightMeters) * f
        }

        /**
         * Min/max over [fromMillis,toMillis] — same answer as
         * [heightRange](events, from, to) but with zero re-sorts; the window
         * scan early-exits once events pass the range. Height queries move
         * the cursor forward, which the pixel sweep tolerates (it rewinds).
         */
        fun range(fromMillis: Long, toMillis: Long): Pair<Double, Double> {
            var min = Double.MAX_VALUE
            var max = -Double.MAX_VALUE
            var any = false
            for (e in sorted) {
                if (e.epochMillis > toMillis) break
                if (e.epochMillis >= fromMillis) {
                    if (e.heightMeters < min) min = e.heightMeters
                    if (e.heightMeters > max) max = e.heightMeters
                    any = true
                }
            }
            // interpolated heights at the window edges so the curve never clips
            at(fromMillis)?.let { if (it < min) min = it; if (it > max) max = it; any = true }
            at(toMillis)?.let { if (it < min) min = it; if (it > max) max = it; any = true }
            // a guided gap can hold an interior excursion the extrema alone
            // don't show — coarse sweep so the y-range contains the curve
            if (guided) {
                val st = ((toMillis - fromMillis) / 40).coerceAtLeast(60_000L)
                var ts = fromMillis + st / 2
                while (ts < toMillis) {
                    at(ts)?.let {
                        if (it < min) min = it
                        if (it > max) max = it
                    }
                    ts += st
                }
            }
            if (!any) return heightRange(sorted)
            val pad = (max - min) * 0.08
            return (min - pad) to (max + pad)
        }
    }

    fun sampler(events: List<TideEvent>, model: HarmonicFit.Model? = null) =
        HeightSampler(events, model)

    /**
     * The [p]-quantile (0..1) of HIGH-tide heights, or null when there are no
     * highs. Used for "exceptional tides only" alerting — p=0.9 ≈ spring/king.
     */
    fun exceptionalHighThreshold(events: List<TideEvent>, p: Double = 0.9): Double? {
        val hs = events.filter { it.type == TideType.HIGH }
            .map { it.heightMeters }.sorted()
        if (hs.isEmpty()) return null
        val idx = ((hs.size - 1) * p).toInt().coerceIn(0, hs.size - 1)
        return hs[idx]
    }

    /** Mirror of [exceptionalHighThreshold] for LOWs — p=0.1 ≈ minus tide. */
    fun exceptionalLowThreshold(events: List<TideEvent>, p: Double = 0.1): Double? {
        val ls = events.filter { it.type == TideType.LOW }
            .map { it.heightMeters }.sorted()
        if (ls.isEmpty()) return null
        val idx = ((ls.size - 1) * p).toInt().coerceIn(0, ls.size - 1)
        return ls[idx]
    }

    /** One extreme event in the upcoming window (king or minus tide). */
    data class Extreme(
        val date: String,           // DayTides date key for display
        val epochMillis: Long,
        val heightMeters: Double,
    )
    data class Extremes(
        val minus: List<Extreme>,
        val kings: List<Extreme>,
        val lowThresholdM: Double,
        val highThresholdM: Double,
    )

    /**
     * Minus tides and king tides in the loaded window: future lows at or
     * below the window's 10th-percentile low, future highs at or above its
     * 90th-percentile high. ~5 weeks of days spans two spring-neap cycles,
     * so the deciles are meaningful; thresholds come back for alert rules.
     */
    fun extremeTides(days: List<DayTides>, now: Long, take: Int = 6): Extremes? {
        val events = days.flatMap { d -> d.events.map { d.date to it } }
        val lows = events.filter { it.second.type == TideType.LOW }
        val highs = events.filter { it.second.type == TideType.HIGH }
        if (lows.size < 8 || highs.size < 8) return null
        val loTh = exceptionalLowThreshold(lows.map { it.second })
            ?: return null
        val hiTh = exceptionalHighThreshold(highs.map { it.second })
            ?: return null
        val minus = lows.filter {
            it.second.epochMillis > now && it.second.heightMeters <= loTh
        }.sortedBy { it.second.epochMillis }
            .map { Extreme(it.first, it.second.epochMillis, it.second.heightMeters) }
            .take(take)
        val kings = highs.filter {
            it.second.epochMillis > now && it.second.heightMeters >= hiTh
        }.sortedBy { it.second.epochMillis }
            .map { Extreme(it.first, it.second.epochMillis, it.second.heightMeters) }
            .take(take)
        return Extremes(minus, kings, loTh, hiTh)
    }

    /**
     * Water-level flow at [timeMillis]: how fast the level is changing right
     * now, normalized to the surrounding half-cycle's maximum rate (0 at the
     * extrema — slack water, 1 mid-cycle). This is a *level* flow rate
     * derived from the prediction curve, not a horizontal current speed.
     */
    data class Flow(
        /** 0..1 — fraction of this half-cycle's peak flow rate. */
        val fraction: Double,
        val rising: Boolean,
        /** Half-cycle position 0..1 (0 = just past prev extremum). */
        val through: Double,
        val prevEvent: TideEvent,
        val nextEvent: TideEvent,
        /** Per-sixth shares of this half-cycle's range (the "twelfths"
         *  buckets, computed from the cosine model rather than the
         *  1,2,3,3,2,1 rule of thumb). Sums to ~1.0. */
        val sixthShares: List<Double>,
        /** Index 0..5 of the sixth [timeMillis] falls in, or -1 outside. */
        val activeSixth: Int,
    )

    fun flowAt(events: List<TideEvent>, timeMillis: Long): Flow? {
        val sorted = events.sortedBy { it.epochMillis }
        if (sorted.size < 2) return null
        val prev = sorted.lastOrNull { it.epochMillis <= timeMillis }
            ?: return null
        val next = sorted.firstOrNull { it.epochMillis > timeMillis }
            ?: return null
        val span = (next.epochMillis - prev.epochMillis).toDouble()
        if (span <= 0) return null
        val x = ((timeMillis - prev.epochMillis) / span).coerceIn(0.0, 1.0)
        // dh/dx of the cosine curve peaks at sin(πx)=1 mid-cycle
        val rate = kotlin.math.sin(PI * x)
        val amp = (next.heightMeters - prev.heightMeters) / 2
        // actual fraction of the half-range moved in each sixth of the cycle
        val shares = (0 until 6).map { i ->
            val a = (1 - cos(PI * i / 6)) / 2
            val b = (1 - cos(PI * (i + 1) / 6)) / 2
            (b - a).coerceAtLeast(0.0)
        }
        return Flow(
            fraction = rate,
            rising = amp > 0,
            through = x,
            prevEvent = prev,
            nextEvent = next,
            sixthShares = shares,
            activeSixth = (x * 6).toInt().coerceIn(0, 5),
        )
    }

    /**
     * Tidal-coefficient-style index for a day: its high-low range as a
     * percentage of the largest daily range in [allDays] (0..100). Honest
     * relative-range measure — spring days read ~100, neap days drop low.
     * Null when the day has <2 events or the window has no range.
     */
    fun rangeIndex(day: DayTides, allDays: List<DayTides>): Int? {
        val ranges = allDays.mapNotNull { d ->
            val lo = d.events.minOfOrNull { it.heightMeters } ?: return@mapNotNull null
            val hi = d.events.maxOfOrNull { it.heightMeters } ?: return@mapNotNull null
            (hi - lo).takeIf { it > 0.01 }
        }
        val maxRange = ranges.maxOrNull() ?: return null
        val lo = day.events.minOfOrNull { it.heightMeters } ?: return null
        val hi = day.events.maxOfOrNull { it.heightMeters } ?: return null
        val range = hi - lo
        if (range <= 0.01) return null
        return (range / maxRange * 100).toInt().coerceIn(0, 100)
    }

    fun formatCountdown(millis: Long): String {
        val totalMin = millis / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }
}
