package com.nicetide.tides.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * NOAA sunrise equation — the local time the sun crosses a given zenith
 * angle on a given date at a station's coordinates. Pure math, no network;
 * the source page never lists dawn/dusk times, so civil/nautical/astro
 * twilight rows are computed here instead.
 *
 * Zeniths (degrees below horizon conventions):
 *  - 90.833  official sunrise/sunset (disc + refraction)
 *  - 96.0    civil twilight
 *  - 102.0   nautical twilight
 *  - 108.0   astronomical twilight
 */
object SolarMath {

    const val ZENITH_SUN = 90.833
    const val ZENITH_CIVIL = 96.0
    const val ZENITH_NAUTICAL = 102.0
    const val ZENITH_ASTRO = 108.0

    /**
     * Local time (in [offset]) of the sun crossing [zenithDeg] on [date] —
     * rising when [rising], setting otherwise. Null when the sun never
     * reaches that zenith (polar day/night).
     */
    fun sunTime(
        date: LocalDate, latDeg: Double, lonDeg: Double,
        zenithDeg: Double, rising: Boolean, offset: ZoneOffset,
    ): LocalTime? {
        val day = date.dayOfYear.toDouble()
        val lngHour = lonDeg / 15.0
        val t = day + ((if (rising) 6.0 else 18.0) - lngHour) / 24.0

        // sun's mean anomaly → true longitude
        val m = 0.9856 * t - 3.289
        var l = m + 1.916 * sin(m.rad()) + 0.020 * sin(2 * m.rad()) + 282.634
        l = norm360(l)

        // right ascension (hours), adjusted into the sun's quadrant
        var ra = atan(0.91764 * tan(l.rad())).deg()
        ra = norm360(ra)
        ra += (Math.floor(l / 90.0) * 90.0) - (Math.floor(ra / 90.0) * 90.0)
        ra /= 15.0

        // declination → hour angle
        val sinDec = 0.39782 * sin(l.rad())
        val cosDec = cos(asin(sinDec))
        val cosH = (cos(zenithDeg.rad()) - sinDec * sin(latDeg.rad())) /
            (cosDec * cos(latDeg.rad()))
        if (cosH > 1.0 || cosH < -1.0) return null

        var h = if (rising) 360.0 - acos(cosH).deg() else acos(cosH).deg()
        h /= 15.0

        // local mean time → UTC → station-local
        val tLocal = h + ra - 0.06571 * t - 6.622
        var local = tLocal - lngHour + offset.totalSeconds / 3600.0
        local = norm24(local)

        val mins = Math.round(local * 60.0) % (24 * 60)
        return LocalTime.of((mins / 60).toInt(), (mins % 60).toInt())
    }

    /**
     * The sun's altitude above the horizon at solar noon on [date]
     * (degrees; negative → never rises that day). Same declination math
     * as [sunTime], evaluated at local noon — good to ~±0.5°.
     */
    fun solarNoonAltitudeDeg(date: LocalDate, latDeg: Double, lonDeg: Double): Double {
        val day = date.dayOfYear.toDouble()
        val lngHour = lonDeg / 15.0
        val t = day + (12.0 - lngHour) / 24.0
        val m = 0.9856 * t - 3.289
        var l = m + 1.916 * sin(m.rad()) + 0.020 * sin(2 * m.rad()) + 282.634
        l = norm360(l)
        val dec = asin(0.39782 * sin(l.rad())).deg()
        return 90.0 - Math.abs(latDeg - dec)
    }

    /**
     * Moonrise/moonset (epoch millis) on [date] at (lat, lon), computed
     * astronomically — used when a tide source ships no moon table (NOAA,
     * Slackwater, estimates). Truncated lunar theory (dominant evection/
     * variation terms) → geocentric RA/dec → rise/set where the center
     * crosses +0.125° altitude (accounts for parallax + semidiameter).
     * Good to ~±10 min — right for a position arc and activity windows,
     * though an official table wins when the source provides one.
     */
    fun moonTimes(
        date: LocalDate, latDeg: Double, lonDeg: Double, offset: ZoneOffset,
    ): Pair<Long?, Long?> {
        val dayStart = date.atStartOfDay().toInstant(offset).toEpochMilli()
        val dayMs = 24 * 3600_000L
        fun jd(t: Long) = t / 86400000.0 + 2440587.5
        fun alt(t: Long): Double {
            val (raH, dec) = moonRaDec(jd(t))
            val gmst = norm360(280.46061837 + 360.98564736629 * (jd(t) - 2451545.0))
            val h = ((gmst + lonDeg) - raH * 15.0).rad()
            return asin(sin(latDeg.rad()) * sin(dec.rad()) +
                cos(latDeg.rad()) * cos(dec.rad()) * cos(h)).deg()
        }
        val h0 = 0.125
        val step = 4 * 60_000L
        var rise: Long? = null
        var set: Long? = null
        var prevT = dayStart - 2 * 3600_000L
        var prevA = alt(prevT) - h0
        var t = prevT + step
        while (t <= dayStart + dayMs + 2 * 3600_000L) {
            val a = alt(t) - h0
            if ((prevA < 0) != (a < 0)) {
                // bisect the crossing
                var lo = prevT; var hi = t
                repeat(12) {
                    val mid = (lo + hi) / 2
                    if ((alt(mid) - h0 < 0) == (prevA < 0)) lo = mid else hi = mid
                }
                val cross = (lo + hi) / 2
                if (cross in dayStart until dayStart + dayMs) {
                    if (prevA < 0) { if (rise == null) rise = cross }
                    else if (set == null) set = cross
                }
            }
            prevA = a; prevT = t; t += step
        }
        // single-crossing days: the moon stays on one side past midnight —
        // close the open end at the day boundary so callers get a full pair
        if (rise != null && set == null) set = dayStart + dayMs - 60_000L
        if (set != null && rise == null) rise = dayStart
        if (rise == null && set == null && alt(dayStart + dayMs / 2) > h0) {
            rise = dayStart; set = dayStart + dayMs - 60_000L
        }
        return rise to set
    }

    /** Geocentric lunar RA (hours) and declination (deg) at Julian day. */
    private fun moonRaDec(jd: Double): Pair<Double, Double> {
        val t = (jd - 2451545.0) / 36525.0
        val lp = norm360(218.3164477 + 481267.88123421 * t)
        val mp = (134.9633964 + 477198.8675055 * t).rad()
        val m = (357.5291092 + 35999.0502909 * t).rad()
        val d = (297.8501921 + 445267.1114034 * t).rad()
        val f = (93.2720950 + 483202.0175233 * t).rad()
        val lon = lp + 6.289 * sin(mp) + 1.274 * sin(2 * d - mp) +
            0.658 * sin(2 * d) + 0.214 * sin(2 * mp) -
            0.186 * sin(m) - 0.114 * sin(2 * f)
        val lat = 5.128 * sin(f) + 0.281 * sin(mp + f) +
            0.278 * sin(f - mp) + 0.173 * sin(2 * d - f)
        val eps = 23.4393.rad()
        val lr = lon.rad(); val br = lat.rad()
        val ra = kotlin.math.atan2(
            sin(lr) * cos(eps) - tan(br) * sin(eps), cos(lr))
        val dec = asin(sin(br) * cos(eps) + cos(br) * sin(eps) * sin(lr))
        return norm360(ra.deg()) / 15.0 to dec.deg()
    }

    /**
     * Sun altitude/azimuth (degrees; azimuth from true north, east = 90) at
     * an instant — low-precision solar position, good to ~1'. Used for the
     * "sun now: NN° up, bearing ESE" line on the Solunar card.
     */
    fun sunAltAz(tMillis: Long, latDeg: Double, lonDeg: Double): Pair<Double, Double> {
        val jd = tMillis / 86400000.0 + 2440587.5
        val n = jd - 2451545.0
        val l = norm360(280.460 + 0.9856474 * n)
        val g = (357.528 + 0.9856003 * n).rad()
        val lambda = norm360(l + 1.915 * sin(g) + 0.020 * sin(2 * g)).rad()
        val eps = (23.439 - 0.0000004 * n).rad()
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda)).deg()
        val dec = asin(sin(eps) * sin(lambda))
        val gmst = norm360(280.46061837 + 360.98564736629 * n)
        val h = ((gmst + lonDeg) - ra).rad()
        return altAz(latDeg, dec, h)
    }

    /**
     * Moon altitude/azimuth at an instant — same truncated theory as
     * [moonTimes], evaluated directly instead of scanned for crossings.
     */
    fun moonAltAz(tMillis: Long, latDeg: Double, lonDeg: Double): Pair<Double, Double> {
        val jd = tMillis / 86400000.0 + 2440587.5
        val (raH, decDeg) = moonRaDec(jd)
        val gmst = norm360(280.46061837 + 360.98564736629 * (jd - 2451545.0))
        val h = ((gmst + lonDeg) - raH * 15.0).rad()
        return altAz(latDeg, decDeg.rad(), h)
    }

    /** Alt/az (deg, azimuth from north through east) from declination +
     *  local hour angle. */
    private fun altAz(latDeg: Double, decRad: Double, hRad: Double): Pair<Double, Double> {
        val lat = latDeg.rad()
        val alt = asin(sin(lat) * sin(decRad) +
            cos(lat) * cos(decRad) * cos(hRad)).deg()
        val az = atan2(sin(hRad),
            cos(hRad) * sin(lat) - tan(decRad) * cos(lat)).deg()
        // atan2 gives 0° at south; shift to compass bearing
        return alt to norm360(az + 180.0)
    }

    /**
     * Geocentric lunar distance (km) — dominant terms of the same truncated
     * series as [moonRaDec]. ~356.5k–370.4k near perigee, ~404k–406.7k near
     * apogee; ±a few hundred km is enough for "perigee → stronger tides".
     */
    fun moonDistanceKm(tMillis: Long): Double {
        val jd = tMillis / 86400000.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        val mp = (134.9633964 + 477198.8675055 * t).rad()
        val d = (297.8501921 + 445267.1114034 * t).rad()
        // four dominant terms — enough to flag perigee/apogee weeks
        return 385000.56 - 20905 * cos(mp) - 3699 * cos(2 * d - mp) -
            2956 * cos(2 * d) - 570 * cos(2 * mp)
    }

    /**
     * Synodic lunar age (0–29.53 days) for [date] — noon UTC. Anchored to
     * the 2000-01-06 18:14 UTC new moon (JD 2451550.26); mean-motion only,
     * good to ~±0.3 day — plenty for phase labels and illumination bars.
     * Used when the tide source ships no moon table (NOAA/UKHO/Slackwater).
     */
    fun lunarAge(date: LocalDate): Double {
        val noonJd = 2440587.5 +
            date.toEpochDay() + 0.5
        val age = (noonJd - 2451550.26) % 29.530588853
        return if (age < 0) age + 29.530588853 else age
    }

    private fun Double.rad() = this * PI / 180.0
    private fun Double.deg() = this * 180.0 / PI
    private fun norm360(v: Double) = ((v % 360.0) + 360.0) % 360.0
    private fun norm24(v: Double) = ((v % 24.0) + 24.0) % 24.0
}
