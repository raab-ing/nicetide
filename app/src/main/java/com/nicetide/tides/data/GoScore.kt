package com.nicetide.tides.data

import java.time.ZoneId

/**
 * Go Score — a 0–100 "is today good for X" read per activity, with reasons.
 *
 * Every factor scores on available data only; a missing input (no marine
 * coverage inland, weather still loading) marks the score `partial` rather
 * than fabricating a middle value. The result is normalized over the
 * factors that could actually be evaluated.
 */
data class GoScore(
    val activity: String,
    val score: Int,
    /** Top explanations, highest-impact first — drives the card subline. */
    val reasons: List<String>,
    /** True when ≥1 relevant input was unavailable. */
    val partial: Boolean,
)

object GoScoreEngine {

    /** Grouped so the card can page by category — order is display order. */
    val ACTIVITY_GROUPS: List<Pair<String, LinkedHashMap<String, String>>> = listOf(
        "In the water" to linkedMapOf(
            "surf" to "Surf",
            "swim" to "Swim",
            "snorkel" to "Snorkel",
            "kitesurf" to "Kite & wind",
        ),
        "On the water" to linkedMapOf(
            "paddle" to "Paddle",
            "boating" to "Boating",
            "fishing" to "Fishing",
            "tidepool" to "Tide pools",
        ),
        "Explore" to linkedMapOf(
            "beachcomb" to "Beachcomb",
            "fossil" to "Fossils",
            "birds" to "Birding",
            "photo" to "Photo",
        ),
        "Play" to linkedMapOf(
            "run" to "Run & yoga",
            "games" to "Beach games",
            "kitefly" to "Kite flying",
            "sand" to "Sandcastles",
        ),
        "Relax" to linkedMapOf(
            "sunbathe" to "Sun & read",
            "picnic" to "Picnic & BBQ",
            "cleanup" to "Clean-up",
            "bonfire" to "Bonfire",
        ),
        "After dark" to linkedMapOf(
            "stargaze" to "Stargaze",
            "walk" to "Beach walk",
        ),
    )

    /** Flat id → label map for callers that iterate everything. */
    val ACTIVITIES: LinkedHashMap<String, String> =
        ACTIVITY_GROUPS.fold(linkedMapOf()) { acc, (_, m) -> acc.apply { putAll(m) } }

    private class Factors {
        var pts = 0.0; var max = 0.0; var partial = false
        val reasons = mutableListOf<Pair<Double, String>>() // (impact, text)
        /** [got] of [maxPts]; [reason] explains the verdict either way. */
        fun add(maxPts: Double, got: Double, reason: String? = null) {
            pts += got; max += maxPts
            if (reason != null) reasons += (maxPts - got) to reason
        }
        fun missing(maxPts: Double) { max += maxPts; partial = true }
    }

    fun score(
        activity: String,
        data: TideData,
        now: Long,
        zone: ZoneId,
        timeLabel: (Long) -> String,
        report: WeatherReport? = null,
    ): GoScore {
        val f = Factors()
        val h12 = data.weather.filter { it.startMillis in now..(now + 12 * 3600_000L) }
        val windMax = h12.mapNotNull { it.windSpeedKmh }.maxOrNull()
        val windMin = h12.mapNotNull { it.windSpeedKmh }.minOrNull()
        val swellMax = h12.mapNotNull { it.swellHeightM }.maxOrNull()
        val swellPeriod = h12.firstOrNull { (it.swellHeightM ?: 0.0) > 0 }
            ?.swellPeriodS?.takeIf { it > 0 }
        val day = data.days.firstOrNull {
            it.events.isNotEmpty() || it.sunrise != null
        } ?: data.days.firstOrNull()
        val daylight = day?.let { now in (it.sunrise ?: 0)..(it.sunset ?: 0) }
        val majors = day?.let { solunarMajorStarts(it) } ?: emptyList()
        val nextMajor = majors.filter { it > now }.minOrNull()
        val inMajor = majors.any { now in it..(it + 2 * 3600_000L) }
        val nextChange = data.allEvents
            .filter { it.epochMillis > now }.minByOrNull { it.epochMillis }
        val hasTides = data.hasTides
        val advisory = data.advisories.isNotEmpty()

        // richer report inputs — absent report → those factors mark partial
        val cloud = report?.cloudCover
        val rainPct = report?.precipProbPct
        val visKm = report?.visibilityM?.let { it / 1000.0 }
        val uv = report?.uvIndex
        val airC = report?.airTempC ?: data.airTempC
        val seaC = report?.waterTempC ?: data.waterTempC

        // nearest LOW event either side of now — tide pools, wrack lines,
        // and firm sand all key on the low, not the next change whatever it is
        val evs = data.allEvents
        val lowNear = if (hasTides) evs.filter { it.type == TideType.LOW }
            .minByOrNull { kotlin.math.abs(it.epochMillis - now) } else null
        val lowHrs = lowNear?.let {
            kotlin.math.abs(it.epochMillis - now) / 3600_000.0 }

        // golden window for photography — within ~75 min of sunrise or sunset
        val golden = day?.let { d ->
            listOfNotNull(d.sunrise, d.sunset)
                .minOfOrNull { kotlin.math.abs(it - now) / 3600_000.0 } }

        when (activity) {
            "fishing" -> {
                if (hasTides && nextChange != null) {
                    val hrs = (nextChange.epochMillis - now) / 3600_000.0
                    f.add(30.0, (1 - hrs / 6).coerceIn(0.0, 1.0) * 30,
                        "tide change ${timeLabel(nextChange.epochMillis)}")
                } else f.missing(30.0)
                when {
                    inMajor -> f.add(30.0, 30.0, "major solunar window now")
                    nextMajor != null && nextMajor - now < 6 * 3600_000L ->
                        f.add(30.0, 20.0,
                            "major window ${timeLabel(nextMajor)}")
                    nextMajor != null -> f.add(30.0, 8.0)
                    else -> f.missing(30.0)
                }
                windScore(f, windMax, 40.0, gentle = 15.0, rough = 40.0)
            }
            "surf" -> {
                if (swellMax != null) {
                    f.add(45.0,
                        ((swellMax - 0.4) / 1.4).coerceIn(0.0, 1.0) * 45,
                        if (swellMax >= 1.2) "solid swell running" else
                            if (swellMax >= 0.7) "rideable swell" else
                                "weak swell")
                } else f.missing(45.0)
                if (swellPeriod != null)
                    f.add(25.0,
                        ((swellPeriod - 7.0) / 5.0).coerceIn(0.0, 1.0) * 25,
                        if (swellPeriod >= 11) "long-period energy" else
                            "short-period chop")
                else f.missing(25.0)
                windScore(f, windMax, 30.0, gentle = 20.0, rough = 50.0)
            }
            "boating" -> {
                windScore(f, windMax, 40.0, gentle = 15.0, rough = 45.0)
                if (swellMax != null)
                    f.add(30.0,
                        (1 - (swellMax - 0.6) / 1.9).coerceIn(0.0, 1.0) * 30,
                        if (swellMax <= 0.6) "calm seas" else "bumpy seas")
                else f.missing(30.0)
                if (advisory) f.add(30.0, 0.0, "active advisory")
                else f.add(30.0, 30.0)
            }
            "paddle" -> {
                windScore(f, windMin, 45.0, gentle = 10.0, rough = 35.0,
                    kind = "wind")
                if (daylight != null)
                    f.add(25.0, if (daylight) 25.0 else 10.0,
                        if (daylight) "daylight hours" else "after dark")
                else f.missing(25.0)
                if (swellMax != null)
                    f.add(30.0,
                        (1 - (swellMax - 0.4) / 1.1).coerceIn(0.0, 1.0) * 30,
                        if (swellMax <= 0.5) "flat water" else "exposed swell")
                else f.missing(30.0)
            }
            "swim" -> {
                tempBand(f, seaC, 30.0, 18.0, 26.0, "warm water", "cool water")
                tempBand(f, airC, 20.0, 20.0, 30.0, "warm air", "cool air")
                if (swellMax != null)
                    f.add(25.0,
                        (1 - (swellMax - 0.5) / 1.5).coerceIn(0.0, 1.0) * 25,
                        if (swellMax <= 0.6) "calm surf" else "rough surf")
                else f.missing(25.0)
                windScore(f, windMax, 15.0, gentle = 20.0, rough = 45.0)
                if (advisory) f.add(10.0, 0.0, "active advisory")
                else f.add(10.0, 10.0)
            }
            "snorkel" -> {
                if (swellMax != null)
                    f.add(35.0,
                        (1 - (swellMax - 0.4) / 1.1).coerceIn(0.0, 1.0) * 35,
                        if (swellMax <= 0.5) "settled water" else "churned up")
                else f.missing(35.0)
                windScore(f, windMax, 25.0, gentle = 12.0, rough = 35.0)
                tempBand(f, seaC, 20.0, 18.0, 28.0, "warm water", "cold water")
                daylight(f, daylight, 20.0)
            }
            "kitesurf" -> {
                windBand(f, windMax, 50.0, 18.0, 40.0, 14.0)
                daylight(f, daylight, 15.0)
                rainScore(f, rainPct, 20.0)
                tempBand(f, airC, 15.0, 12.0, 32.0, "comfortable", "raw")
            }
            "tidepool" -> {
                lowTide(f, lowHrs, 45.0, "low tide — pools exposed")
                daylight(f, daylight, 25.0, "pools unlit")
                if (swellMax != null)
                    f.add(20.0,
                        (1 - (swellMax - 0.5) / 1.5).coerceIn(0.0, 1.0) * 20,
                        if (swellMax <= 0.7) "sheltered pools" else
                            "swell flooding pools")
                else f.missing(20.0)
                windScore(f, windMax, 10.0, gentle = 25.0, rough = 50.0)
            }
            "beachcomb" -> {
                lowTide(f, lowHrs, 30.0, "fresh wrack line")
                daylight(f, daylight, 25.0)
                rainScore(f, rainPct, 25.0)
                windScore(f, windMax, 20.0, gentle = 22.0, rough = 45.0)
            }
            "fossil" -> {
                lowTide(f, lowHrs, 35.0, "low tide — cuts exposed")
                daylight(f, daylight, 25.0)
                rainScore(f, rainPct, 20.0)
                windScore(f, windMax, 20.0, gentle = 22.0, rough = 45.0)
            }
            "birds" -> {
                daylight(f, daylight, 30.0)
                visScore(f, visKm, 30.0)
                windScore(f, windMax, 20.0, gentle = 20.0, rough = 45.0)
                rainScore(f, rainPct, 20.0)
            }
            "photo" -> {
                if (golden != null)
                    f.add(40.0, (1 - golden / 3).coerceIn(0.0, 1.0) * 40,
                        if (golden <= 1.25) "golden light" else "midday light")
                else f.missing(40.0)
                if (cloud != null)
                    f.add(20.0,
                        (1 - kotlin.math.abs(cloud - 45.0) / 55.0)
                            .coerceIn(0.0, 1.0) * 20,
                        when { cloud in 20..70 -> "interesting sky"
                            cloud > 85 -> "flat grey" else -> "empty sky" })
                else f.missing(20.0)
                rainScore(f, rainPct, 20.0)
                visScore(f, visKm, 20.0)
            }
            "run" -> {
                lowTide(f, lowHrs, 30.0, "firm wet sand")
                tempBand(f, airC, 25.0, 12.0, 26.0, "comfortable", "extreme temp")
                rainScore(f, rainPct, 20.0)
                daylight(f, daylight, 15.0)
                windScore(f, windMax, 10.0, gentle = 25.0, rough = 50.0)
            }
            "games" -> {
                daylight(f, daylight, 30.0)
                rainScore(f, rainPct, 25.0)
                windScore(f, windMax, 25.0, gentle = 28.0, rough = 50.0)
                tempBand(f, airC, 20.0, 16.0, 30.0, "comfortable", "extreme temp")
            }
            "kitefly" -> {
                windBand(f, windMax, 40.0, 12.0, 32.0, 10.0)
                daylight(f, daylight, 20.0)
                rainScore(f, rainPct, 20.0)
                tempBand(f, airC, 20.0, 10.0, 30.0, "comfortable", "extreme temp")
            }
            "sand" -> {
                lowTide(f, lowHrs, 30.0, "damp sand to work")
                rainScore(f, rainPct, 25.0)
                windScore(f, windMax, 25.0, gentle = 22.0, rough = 40.0)
                daylight(f, daylight, 20.0)
            }
            "sunbathe" -> {
                tempBand(f, airC, 30.0, 22.0, 30.0, "warm", "cool for sunning")
                if (uv != null)
                    f.add(15.0,
                        when { uv in 3.0..8.0 -> 15.0
                            uv > 11.0 -> 0.0
                            uv > 8.0 -> 15.0 * (1 - (uv - 8) / 3)
                            else -> 15.0 * (uv / 3) },
                        when { uv in 3.0..8.0 -> "good sun"
                            uv > 8.0 -> "UV extreme" else -> "weak sun" })
                else f.missing(15.0)
                rainScore(f, rainPct, 25.0)
                windScore(f, windMax, 20.0, gentle = 20.0, rough = 40.0)
                if (cloud != null)
                    f.add(10.0,
                        (1 - kotlin.math.abs(cloud - 35.0) / 65.0)
                            .coerceIn(0.0, 1.0) * 10,
                        if (cloud <= 40) "sunny" else "overcast")
                else f.missing(10.0)
            }
            "picnic" -> {
                rainScore(f, rainPct, 30.0)
                windScore(f, windMax, 25.0, gentle = 20.0, rough = 40.0)
                daylight(f, daylight, 20.0)
                tempBand(f, airC, 25.0, 16.0, 28.0, "pleasant", "extreme temp")
            }
            "bonfire" -> {
                night(f, daylight, 35.0)
                windScore(f, windMax, 35.0, gentle = 14.0, rough = 30.0,
                    kind = "wind for fire")
                rainScore(f, rainPct, 20.0)
                if (airC != null)
                    f.add(10.0, if (airC >= 5) 10.0 else 3.0,
                        if (airC >= 5) "mild evening" else "bitter cold")
                else f.missing(10.0)
            }
            "stargaze" -> {
                night(f, daylight, 35.0)
                if (cloud != null)
                    f.add(35.0, (1 - cloud / 100.0).coerceIn(0.0, 1.0) * 35,
                        if (cloud <= 25) "clear skies" else
                            if (cloud >= 80) "clouded out" else "broken cloud")
                else f.missing(35.0)
                day?.moonIllumination?.let { ill ->
                    f.add(20.0, (1 - ill).coerceIn(0.0, 1.0) * 20,
                        if (ill <= 0.3) "dark moon" else "bright moon")
                } ?: f.missing(20.0)
                visScore(f, visKm, 10.0)
            }
            "cleanup" -> {
                daylight(f, daylight, 30.0)
                rainScore(f, rainPct, 30.0)
                windScore(f, windMax, 20.0, gentle = 25.0, rough = 45.0)
                lowTide(f, lowHrs, 20.0, "wrack line exposed")
            }
            "walk" -> {
                daylight(f, daylight, 25.0)
                tempBand(f, airC, 25.0, 12.0, 26.0, "pleasant", "extreme temp")
                rainScore(f, rainPct, 25.0)
                windScore(f, windMax, 15.0, gentle = 25.0, rough = 50.0)
                lowTide(f, lowHrs, 10.0, "beach exposed")
            }
        }

        val total = if (f.max > 0) (f.pts / f.max * 100).toInt() else 0
        val reasons = f.reasons
            .sortedBy { it.first }          // biggest shortfall first
            .map { it.second }
            .take(3)
            .ifEmpty { listOf(if (f.partial) "limited data" else "fair") }
        return GoScore(activity, total.coerceIn(0, 100), reasons,
            f.partial || f.max == 0.0)
    }

    private fun windScore(
        f: Factors, wind: Double?, pts: Double,
        gentle: Double, rough: Double, kind: String = "wind",
    ) {
        if (wind == null) { f.missing(pts); return }
        f.add(pts,
            (1 - (wind - gentle) / (rough - gentle)).coerceIn(0.0, 1.0) * pts,
            if (wind <= gentle) "light $kind" else "$kind picking up")
    }

    /** Wind sports want a *band*, not "less is better": full marks inside
     *  [lo,hi] km/h, linear fade to zero [fade] km/h outside the band. */
    private fun windBand(
        f: Factors, wind: Double?, pts: Double,
        lo: Double, hi: Double, fade: Double,
    ) {
        if (wind == null) { f.missing(pts); return }
        val got = when {
            wind in lo..hi -> pts
            wind < lo -> pts * (1 - (lo - wind) / fade).coerceIn(0.0, 1.0)
            else -> pts * (1 - (wind - hi) / fade).coerceIn(0.0, 1.0)
        }
        f.add(pts, got,
            when { wind in lo..hi -> "good wind"
                wind < lo -> "too light" else -> "too much wind" })
    }

    /** Temperature comfort band — full marks inside [lo,hi] °C. */
    private fun tempBand(
        f: Factors, c: Double?, pts: Double,
        lo: Double, hi: Double, good: String, off: String,
    ) {
        if (c == null) { f.missing(pts); return }
        val got = when {
            c in lo..hi -> pts
            c < lo -> pts * (1 - (lo - c) / 8).coerceIn(0.0, 1.0)
            else -> pts * (1 - (c - hi) / 8).coerceIn(0.0, 1.0)
        }
        f.add(pts, got, if (c in lo..hi) good else off)
    }

    /** Proximity to the nearest low tide — full marks at the low, fading
     *  to zero 4 h either side. Pools, wrack lines, and firm sand all live
     *  on this clock. */
    private fun lowTide(f: Factors, lowHrs: Double?, pts: Double, good: String) {
        if (lowHrs == null) { f.missing(pts); return }
        f.add(pts, (1 - lowHrs / 4).coerceIn(0.0, 1.0) * pts,
            if (lowHrs <= 1.25) good else "past the low")
    }

    private fun daylight(
        f: Factors, daylight: Boolean?, pts: Double, off: String = "after dark",
    ) {
        if (daylight == null) { f.missing(pts); return }
        f.add(pts, if (daylight) pts else pts * 0.25,
            if (daylight) "daylight" else off)
    }

    private fun night(f: Factors, daylight: Boolean?, pts: Double) {
        if (daylight == null) { f.missing(pts); return }
        f.add(pts, if (!daylight) pts else pts * 0.1,
            if (!daylight) "dark" else "still light out")
    }

    private fun rainScore(f: Factors, pct: Int?, pts: Double) {
        if (pct == null) { f.missing(pts); return }
        f.add(pts, (1 - pct / 100.0).coerceIn(0.0, 1.0) * pts,
            when {
                pct <= 20 -> "dry"
                pct >= 60 -> "rain likely"
                else -> "showers possible"
            })
    }

    /** Visibility in km — 10 km+ is a long view. */
    private fun visScore(f: Factors, visKm: Double?, pts: Double) {
        if (visKm == null) { f.missing(pts); return }
        f.add(pts, (visKm / 10.0).coerceIn(0.0, 1.0) * pts,
            if (visKm >= 10) "long views" else "hazy")
    }
}
