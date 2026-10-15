package com.nicetide.tides.data

import kotlinx.serialization.Serializable

/**
 * Custom alert rules — user-authored conditions evaluated against each
 * fresh TideData inside the widget/worker refresh tick. Everything stays
 * on-device; rules are JSON-persisted in SharedPreferences.
 *
 * Types:
 *  - "tide_above"/"tide_below" — next high/low inside the lead window
 *    crosses a height threshold (meters)
 *  - "swell_above"/"wind_above" — any forecast period in the next 24h
 *    crosses a threshold (meters / kmh)
 *  - "solunar_major" — a major solunar window starts within ~30 min
 *  - "advisory" — an NWS/met alert exists for the location
 */
@Serializable
data class AlertRule(
    val id: String,
    val type: String,
    /** Meters for tide/swell, kmh for wind, null for solunar/advisory. */
    val threshold: Double? = null,
    val enabled: Boolean = true,
    /** When true the trigger only fires if the crossing time falls in
     *  daylight (sunrise→sunset at the station) — "low tide ≤0.5 ft during
     *  daylight" for tide-pooling, etc. Applies to tide/swell/wind rules;
     *  ignored by solunar/advisory types. */
    val daylightOnly: Boolean = false,
) {
    companion object {
        fun newId(): String =
            java.util.UUID.randomUUID().toString().take(8)

        val TYPES = linkedMapOf(
            "tide_above" to "High tide ≥",
            "tide_below" to "Low tide ≤",
            "swell_above" to "Swell ≥",
            "wind_above" to "Wind ≥",
            "solunar_major" to "Solunar major",
            "advisory" to "Weather advisory",
        )

        fun needsThreshold(type: String) = type in setOf(
            "tide_above", "tide_below", "swell_above", "wind_above")

        /** SI presets per type — UI converts for display. */
        fun thresholdPresets(type: String): List<Double> = when (type) {
            "tide_above" -> listOf(1.0, 1.5, 2.0, 2.5)
            "tide_below" -> listOf(0.15, 0.0, -0.15, -0.3)
            "swell_above" -> listOf(1.0, 1.5, 2.0, 3.0)
            "wind_above" -> listOf(25.0, 35.0, 50.0, 70.0)
            else -> emptyList()
        }
    }
}

/** Solunar major-window starts for a day — ±1h spans centered on the moon's
 *  upper and underfoot transits (same construction the Solunar tab uses). */
fun solunarMajorStarts(day: DayTides): List<Long> {
    val r = day.moonrise ?: return emptyList()
    val s = day.moonset ?: return emptyList()
    val dayMs = 24 * 3600_000L
    val upSpan = ((s - r) % dayMs + dayMs) % dayMs
    val overhead = r + upSpan / 2
    val underfoot = overhead + 12 * 3600_000L + 25 * 60_000L
    return listOf(overhead - 3600_000L, underfoot - 3600_000L)
}
