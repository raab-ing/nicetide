package com.nicetide.tides.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Short-record harmonic analysis: least-squares fits the major tidal
 * constituents to the ~30 days of observed data the source provides, then
 * synthesizes heights for a full year. This is the standard technique behind
 * year-range tide calendars for short records — no external data or keys.
 *
 * The fit is honest about its limits: [Model.rmseMeters] exposes how well it
 * reproduces the observed series, and the UI labels the result "Estimated".
 */
object HarmonicFit {

    /** Constituent periods in hours (standard tidal constituents). */
    private val PERIODS_H = doubleArrayOf(
        12.4206012, // M2  — principal lunar semidiurnal
        12.0,       // S2  — principal solar semidiurnal
        12.6583475, // N2  — larger lunar elliptic
        11.9672361, // K2  — lunisolar semidiurnal
        23.9344721, // K1  — lunisolar diurnal
        25.8193387, // O1  — principal lunar diurnal
        24.0658877, // P1  — principal solar diurnal
        327.8589,   // Mf  — lunar fortnightly
        661.3111,   // Mm  — lunar monthly
    )

    class Model internal constructor(
        private val coeffs: DoubleArray,   // [mean, a1, b1, a2, b2, ...]
        private val epochMillis: Long,
        /** RMS error of the fit against the observed series, metres. */
        val rmseMeters: Double,
    ) {
        /** Synthesized height in metres at [tMillis]. */
        fun height(tMillis: Long): Double {
            val th = (tMillis - epochMillis) / 3_600_000.0
            var h = coeffs[0]
            for (i in PERIODS_H.indices) {
                val w = 2.0 * PI / PERIODS_H[i]
                h += coeffs[1 + 2 * i] * cos(w * th) +
                    coeffs[2 + 2 * i] * sin(w * th)
            }
            return h
        }

        /** (min, max) of the synthesized curve over the 24h from [dayStart]. */
        fun dayRange(dayStartMillis: Long): Pair<Double, Double> {
            var lo = Double.POSITIVE_INFINITY
            var hi = Double.NEGATIVE_INFINITY
            var t = dayStartMillis
            val end = dayStartMillis + 24L * 3600_000
            while (t < end) {
                val h = height(t)
                if (h < lo) lo = h
                if (h > hi) hi = h
                t += 20L * 60_000
            }
            return lo to hi
        }

        /**
         * High/low extrema of the synthesized curve over [start,end) — used by
         * the offline fallback tier to rebuild a usable event series when all
         * network sources are down. 10-min walk + sign-change detection, then a
         * bisection refine so event times land within ~1 min of the true peak.
         */
        fun extrema(startMillis: Long, endMillis: Long): List<TideEvent> {
            val out = mutableListOf<TideEvent>()
            val step = 10L * 60_000
            var prevT = startMillis
            var prevD = height(prevT + step) - height(prevT)
            var t = startMillis + step
            while (t < endMillis) {
                val d = height(t + step) - height(t)
                if (prevD > 0 && d <= 0 || prevD < 0 && d >= 0) {
                    // extremum in (prevT, t] — bisect for the derivative's root
                    var lo = prevT; var hiT = t + step
                    repeat(24) {
                        val mid = (lo + hiT) / 2
                        val dm = height(mid + step / 4) - height(mid - step / 4)
                        if ((prevD > 0) == (dm > 0)) lo = mid else hiT = mid
                    }
                    val peak = (lo + hiT) / 2
                    out += TideEvent(
                        if (prevD > 0) TideType.HIGH else TideType.LOW,
                        peak, height(peak))
                }
                prevD = d; prevT = t; t += step
            }
            return out
        }
    }

    /**
     * Fit the observed series. [events] must span at least ~14 days for the
     * semidiurnal/diurnal separation to be meaningful; returns null otherwise.
     */
    fun fit(events: List<TideEvent>): Model? {
        if (events.size < 40) return null
        val first = events.minOf { it.epochMillis }
        val last = events.maxOf { it.epochMillis }
        if (last - first < 14L * 24 * 3600_000) return null

        // dense series via cosine interpolation between extrema
        val sampler = TideMath.sampler(events)
        val step = 1_800_000L
        val n = ((last - first) / step).toInt()
        if (n < 200) return null
        val t0 = first
        val ts = LongArray(n) { t0 + it * step }
        val ys = DoubleArray(n) { sampler.at(ts[it]) ?: 0.0 }

        // normal equations: rows are [1, cos w_i t, sin w_i t] per constituent
        val p = 1 + 2 * PERIODS_H.size
        val ata = Array(p) { DoubleArray(p) }
        val aty = DoubleArray(p)
        for (k in 0 until n) {
            val th = (ts[k] - t0) / 3_600_000.0
            val row = DoubleArray(p)
            row[0] = 1.0
            for (i in PERIODS_H.indices) {
                val w = 2.0 * PI / PERIODS_H[i]
                row[1 + 2 * i] = cos(w * th)
                row[2 + 2 * i] = sin(w * th)
            }
            for (i in 0 until p) {
                aty[i] += row[i] * ys[k]
                for (j in i until p) ata[i][j] += row[i] * row[j]
            }
        }
        for (i in 0 until p) for (j in 0 until i) ata[i][j] = ata[j][i]

        val x = solve(ata, aty) ?: return null

        var se = 0.0
        for (k in 0 until n) {
            val th = (ts[k] - t0) / 3_600_000.0
            var pred = x[0]
            for (i in PERIODS_H.indices) {
                val w = 2.0 * PI / PERIODS_H[i]
                pred += x[1 + 2 * i] * cos(w * th) + x[2 + 2 * i] * sin(w * th)
            }
            val e = pred - ys[k]
            se += e * e
        }
        return Model(x, t0, sqrt(se / n))
    }

    /** Gaussian elimination with partial pivoting. Null on singular matrix. */
    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        val m = Array(n) { a[it].copyOf() }
        val y = b.copyOf()
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (Math.abs(m[r][col]) > Math.abs(m[piv][col])) piv = r
            if (Math.abs(m[piv][col]) < 1e-10) return null
            if (piv != col) {
                val tr = m[piv]; m[piv] = m[col]; m[col] = tr
                val tv = y[piv]; y[piv] = y[col]; y[col] = tv
            }
            for (r in col + 1 until n) {
                val f = m[r][col] / m[col][col]
                for (c in col until n) m[r][c] -= f * m[col][c]
                y[r] -= f * y[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = y[r]
            for (c in r + 1 until n) s -= m[r][c] * x[c]
            x[r] = s / m[r][r]
        }
        return x
    }
}
