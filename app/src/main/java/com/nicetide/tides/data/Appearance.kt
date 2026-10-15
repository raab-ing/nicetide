package com.nicetide.tides.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * User color overrides layered on top of the selected theme. Any non-null
 * field replaces the theme's value; null fields fall through to the theme.
 * ARGB Longs so they serialize cleanly and feed android.graphics.Paint.
 *
 * The model doubles as the safety boundary for saved settings: unknown keys
 * are ignored, corrupt JSON decodes to DEFAULT, and every field is optional
 * so older saves upgrade in place.
 */
@Serializable
data class Appearance(
    /** primary accent — pills, active states, default curve tint */
    val accent: Long? = null,
    /** secondary accent — secondary text highlights, container tints */
    val accent2: Long? = null,
    /** canvas base — the gradient derives its three stops from this */
    val background: Long? = null,
    /** surface/surfaceVariant anchor — tints cards and glass */
    val surface: Long? = null,
    /** tide curve stroke */
    val curve: Long? = null,
    /** water fill under the curve */
    val fill: Long? = null,
    /** high-tide marker */
    val markerHigh: Long? = null,
    /** low-tide marker */
    val markerLow: Long? = null,
    /** primary text */
    val text: Long? = null,
    /** secondary/dim text */
    val textSecondary: Long? = null,
) {
    val hasOverrides: Boolean get() = listOfNotNull(
        accent, accent2, background, surface, curve, fill,
        markerHigh, markerLow, text, textSecondary).isNotEmpty()

    companion object {
        val DEFAULT = Appearance()
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(raw: String?): Appearance =
            raw?.let {
                runCatching { json.decodeFromString(serializer(), it) }.getOrNull()
            } ?: DEFAULT

        fun encode(a: Appearance): String =
            json.encodeToString(serializer(), a)
    }
}
