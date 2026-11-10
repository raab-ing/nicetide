package com.nicetide.tides.data

import java.time.LocalDate
import kotlin.math.abs

/**
 * Named upcoming sky events — the almanac layer of the Solunar tab.
 *
 * Three data families, each honest about its provenance:
 *  - **Named full moons** are computed on-device from [SolarMath.lunarAge];
 *    the traditional Farmer's Almanac names hang off the month.
 *  - **Eclipses** are a static NASA Five-Millennium-Canon subset — eclipses
 *    are immutable astronomy, so a baked table is exact, not an estimate.
 *  - **Meteor showers** recur annually on the same dates; the table lists
 *    peak nights and typical zenithal rates.
 */
object SkyEvents {

    data class SkyEvent(
        val kind: Kind,
        val name: String,
        /** First date the event is best observed (station-local). */
        val date: LocalDate,
        /** Extra line — region for eclipses, rate for showers, note for moons. */
        val detail: String,
        /** Reference page opened when the row is tapped — almanac/agency
         *  sources matched to each event family. */
        val url: String = when (kind) {
            Kind.FULL_MOON ->
                "https://www.farmersalmanac.com/full-moon-names/"
            Kind.ECLIPSE ->
                "https://eclipse.gsfc.nasa.gov/OH/OH${date.year}.html"
            Kind.SHOWER ->
                "https://www.amsmeteors.org/meteor-showers/major-meteor-showers/"
        },
    ) {
        enum class Kind { FULL_MOON, ECLIPSE, SHOWER }
    }

    // ---------------- named full moons ----------------

    /** Farmer's Almanac full-moon names by month (1-based). */
    private val FULL_NAMES = arrayOf(
        "", "Wolf Moon", "Snow Moon", "Worm Moon", "Pink Moon",
        "Flower Moon", "Strawberry Moon", "Buck Moon", "Sturgeon Moon",
        "Corn Moon", "Hunter's Moon", "Beaver Moon", "Cold Moon",
    )

    /** Synodic age at exact full — 29.53 / 2. */
    private const val AGE_FULL = 14.77

    /**
     * Scan forward for the day the lunar age crosses [target]; returns the
     * date whose noon-UTC age is nearest. Good to ~±0.3 day — phase nights
     * span ~2 days anyway.
     */
    private fun nextAgeCrossing(from: LocalDate, target: Double,
        maxDays: Int = 40): LocalDate? {
        var prev = SolarMath.lunarAge(from) - target
        for (i in 1..maxDays) {
            val d = from.plusDays(i.toLong())
            val cur = SolarMath.lunarAge(d) - target
            // wrap-safe crossing detection: age jumps ~12°/day except at the
            // new-moon wrap where it flies backward across the target
            if (prev <= 0 && cur >= 0 ||
                abs(cur) < abs(prev) && abs(cur) < 0.6) return d
            prev = cur
        }
        return null
    }

    /**
     * The next named full moon, with a "Blue Moon" override (second full in
     * a calendar month) and a perigee flag — a full moon within ~90% of
     * closest approach is the popular "supermoon" and drives the year's
     * biggest spring tides.
     */
    fun nextFullMoon(from: LocalDate): SkyEvent? {
        val d = nextAgeCrossing(from, AGE_FULL) ?: return null
        val sameMonthEarlier = (1..27).any { i ->
            val back = d.minusDays(i.toLong())
            back.month == d.month &&
                abs(SolarMath.lunarAge(back) - AGE_FULL) < 0.6
        }
        val name = if (sameMonthEarlier) "Blue Moon" else FULL_NAMES[d.monthValue]
        val noon = d.atTime(12, 0).toInstant(java.time.ZoneOffset.UTC)
            .toEpochMilli()
        val dist = SolarMath.moonDistanceKm(noon)
        val detail = if (dist < 360_500) "Perigee full moon — “supermoon”, larger tide range"
            else null
        return SkyEvent(SkyEvent.Kind.FULL_MOON, name, d,
            detail ?: "Next full moon")
    }

    // ---------------- eclipses ----------------

    /** (name, date, type label, where it's visible) — NASA canon, 2026–2030. */
    private val ECLIPSES = listOf(
        Quad("Annular solar eclipse", LocalDate.of(2027, 2, 6),
            "Solar", "S. America, Atlantic, Africa"),
        Quad("Penumbral lunar eclipse", LocalDate.of(2027, 2, 20),
            "Lunar", "Americas, Europe, Africa, Asia"),
        Quad("Penumbral lunar eclipse", LocalDate.of(2027, 7, 18),
            "Lunar", "Asia, Australia, Pacific"),
        Quad("Total solar eclipse", LocalDate.of(2027, 8, 2),
            "Solar", "N. Africa, Middle East — 6m23s maximum"),
        Quad("Penumbral lunar eclipse", LocalDate.of(2027, 8, 17),
            "Lunar", "Pacific, Americas, E. Asia"),
        Quad("Partial lunar eclipse", LocalDate.of(2028, 1, 12),
            "Lunar", "Americas, Europe, Africa"),
        Quad("Annular solar eclipse", LocalDate.of(2028, 1, 26),
            "Solar", "S. America, Atlantic, S. Europe"),
        Quad("Partial lunar eclipse", LocalDate.of(2028, 7, 6),
            "Lunar", "Europe, Africa, Asia, Australia"),
        Quad("Total solar eclipse", LocalDate.of(2028, 7, 22),
            "Solar", "Australia, New Zealand — 5m10s maximum"),
        Quad("Total lunar eclipse", LocalDate.of(2028, 12, 31),
            "Lunar", "Europe, Africa, Asia, Australia, Pacific"),
        Quad("Total lunar eclipse", LocalDate.of(2029, 6, 26),
            "Lunar", "Americas, Europe, Africa, Atlantic"),
        Quad("Total lunar eclipse", LocalDate.of(2029, 12, 20),
            "Lunar", "Americas, Europe, Africa, Asia"),
        Quad("Annular solar eclipse", LocalDate.of(2030, 6, 1),
            "Solar", "N. Africa, Europe, Asia"),
        Quad("Partial lunar eclipse", LocalDate.of(2030, 6, 15),
            "Lunar", "Europe, Africa, Asia, Australia"),
        Quad("Total solar eclipse", LocalDate.of(2030, 11, 25),
            "Solar", "S. Africa, Australia — 3m43s maximum"),
        Quad("Penumbral lunar eclipse", LocalDate.of(2030, 12, 9),
            "Lunar", "Americas, Europe, Africa"),
    )

    private data class Quad(val name: String, val date: LocalDate,
        val type: String, val where: String)

    /** Eclipses on or after [from], soonest first. */
    fun nextEclipses(from: LocalDate, count: Int = 2): List<SkyEvent> =
        ECLIPSES.filter { it.date >= from }.sortedBy { it.date }
            .take(count).map {
                SkyEvent(SkyEvent.Kind.ECLIPSE, it.name, it.date, it.where)
            }

    // ---------------- meteor showers ----------------

    /** (name, peak month, peak day, typical ZHR) — annual, dates stable
     *  within a day; best seen on moonless nights after moonset. */
    private val SHOWERS = listOf(
        arrayOf("Quadrantids", "1", "4", "~40/hr"),
        arrayOf("Lyrids", "4", "22", "~18/hr"),
        arrayOf("Eta Aquariids", "5", "6", "~50/hr"),
        arrayOf("Delta Aquariids", "7", "30", "~25/hr"),
        arrayOf("Perseids", "8", "13", "~100/hr"),
        arrayOf("Draconids", "10", "8", "~10/hr"),
        arrayOf("Orionids", "10", "21", "~20/hr"),
        arrayOf("Leonids", "11", "17", "~15/hr"),
        arrayOf("Geminids", "12", "14", "~120/hr"),
        arrayOf("Ursids", "12", "22", "~10/hr"),
    )

    /** Next meteor shower peak on or after [from] (rolls into next year). */
    fun nextShower(from: LocalDate): SkyEvent? {
        for (year in from.year..from.year + 1) {
            for (s in SHOWERS) {
                val d = LocalDate.of(year, s[1].toInt(), s[2].toInt())
                if (d >= from) return SkyEvent(SkyEvent.Kind.SHOWER,
                    s[0], d, "Peak night · ${s[3]} typical")
            }
        }
        return null
    }

    /**
     * The upcoming-event list for the Solunar card — next named full moon,
     * next one or two eclipses, and the next meteor shower, merged and
     * sorted by date.
     */
    fun upcoming(from: LocalDate, count: Int = 4): List<SkyEvent> =
        (listOfNotNull(nextFullMoon(from), nextShower(from)) +
            nextEclipses(from, 2))
            .sortedBy { it.date }.take(count)
}
