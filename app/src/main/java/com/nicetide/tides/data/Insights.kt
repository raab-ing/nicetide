package com.nicetide.tides.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Cross-domain outlook — a one-line "what's changing" sentence for the
 * Today hero, derived from the merged hourly forecast. Every claim is a
 * trend read off the actual series (never an absolute prediction), and the
 * whole line stays null when there's nothing worth saying.
 */
object Insights {

    private fun fmt(ms: Long, offset: ZoneId, tf: String): String {
        val t = Instant.ofEpochMilli(ms).atZone(offset)
        return if (tf == "24")
            t.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        else t.format(DateTimeFormatter.ofPattern("h a", Locale.US))
                .lowercase(Locale.US)
    }

    private fun hUnit(m: Double, units: String) =
        if (units == "ft") "~${(m * 3.28084).roundToInt()} ft"
        else "~%.1f m".format(Locale.US, m)

    private fun wUnit(kmh: Double, units: String, windUnit: String): String {
        val pref = if (windUnit == "auto") (if (units == "ft") "mph" else "kmh")
            else windUnit
        return when (pref) {
            "mph" -> "~${(kmh * 0.621371).roundToInt()} mph"
            "kn" -> "~${(kmh * 0.539957).roundToInt()} kn"
            else -> "~${kmh.roundToInt()} km/h"
        }
    }

    /**
     * Up to two short fragments ("waves build to ~4 ft", "rain likely ~4 pm"),
     * joined with a middot by the caller. Returns null when the horizon is
     * flat — silence is honest.
     */
    fun outlook(
        report: WeatherReport, nowMs: Long,
        offset: ZoneId, timeFormat: String,
        units: String, windUnit: String,
    ): String? {
        val ahead = report.hourly.filter { it.millis in nowMs..nowMs + 24 * 3600_000L }
        if (ahead.size < 4) return null
        val out = mutableListOf<String>()

        // waves — compare now to the 24 h max; only call a real swing
        val nowWave = report.waveHeightM
            ?: ahead.minByOrNull { kotlin.math.abs(it.millis - nowMs) }?.waveHeightM
        if (nowWave != null) {
            val waveHours = ahead.filter { it.waveHeightM != null }
            val peak = waveHours.maxByOrNull { it.waveHeightM!! }
            val trough = waveHours.minByOrNull { it.waveHeightM!! }
            if (peak != null && peak.waveHeightM!! - nowWave >= 0.4) {
                out += "waves build to ${hUnit(peak.waveHeightM!!, units)}" +
                    " by ${fmt(peak.millis, offset, timeFormat)}"
            } else if (trough != null && nowWave - trough.waveHeightM!! >= 0.4) {
                out += "waves ease to ${hUnit(trough.waveHeightM!!, units)}" +
                    " by ${fmt(trough.millis, offset, timeFormat)}"
            }
        }

        // wind — next-24h max meaningfully above the current reading
        val nowWind = report.windKmh
        if (nowWind != null && out.size < 2) {
            val windHours = ahead.filter { it.windKmh != null }
            val wPeak = windHours.maxByOrNull { it.windKmh!! }
            if (wPeak != null && wPeak.windKmh!! >= nowWind * 1.5 &&
                wPeak.windKmh!! - nowWind >= 10) {
                out += "wind picks up to ${wUnit(wPeak.windKmh!!, units, windUnit)}" +
                    " ~${fmt(wPeak.millis, offset, timeFormat)}"
            }
        }

        // rain — first hour crossing 40% probability
        if (out.size < 2) {
            val wet = ahead.firstOrNull {
                (it.precipProbPct ?: 0) >= 40 && it.millis > nowMs + 1800_000 }
            if (wet != null)
                out += "rain likely ~${fmt(wet.millis, offset, timeFormat)}" +
                    " (${wet.precipProbPct}%)"
        }

        return out.take(2).joinToString("  ·  ").takeIf { it.isNotBlank() }
    }
}
