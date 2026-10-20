package com.nicetide.tides.data

import kotlinx.serialization.Serializable

enum class TideType { HIGH, LOW }

/** Daily moon phase as published by tide-forecast.com's 30-day table. */
enum class MoonPhase(val displayName: String, val shortName: String) {
    NEW_MOON("New Moon", "New Moon"),
    WAXING_CRESCENT("Waxing Crescent", "Crescent"),
    FIRST_QUARTER("First Quarter", "1st Quarter"),
    WAXING_GIBBOUS("Waxing Gibbous", "Gibbous"),
    FULL_MOON("Full Moon", "Full Moon"),
    WANING_GIBBOUS("Waning Gibbous", "Gibbous"),
    LAST_QUARTER("Last Quarter", "3rd Quarter"),
    WANING_CRESCENT("Waning Crescent", "Crescent"),
    ;

    companion object {
        /**
         * Spring tides cluster around new and full moons; neap tides around
         * the quarters. [age] is lunar days (0 = new, ~14.8 = full).
         * Null when the day isn't close to either extreme.
         */
        fun tideStage(age: Int?): String? = when {
            age == null -> null
            age <= 2 || age in 13..17 || age >= 27 -> "Spring"
            age in 6..9 || age in 21..24 -> "Neap"
            else -> null
        }

        fun fromLabel(label: String): MoonPhase? = when (label.trim().lowercase()) {
            "new moon" -> NEW_MOON
            "waxing crescent" -> WAXING_CRESCENT
            "first quarter" -> FIRST_QUARTER
            "waxing gibbous" -> WAXING_GIBBOUS
            "full moon" -> FULL_MOON
            "waning gibbous" -> WANING_GIBBOUS
            "last quarter", "third quarter" -> LAST_QUARTER
            "waning crescent" -> WANING_CRESCENT
            else -> null
        }

        /** Estimated phase from lunar age (0–29.53) — used only by the
         *  offline estimate tier when the source's moon table is unavailable. */
        fun fromAge(age: Double): MoonPhase = when {
            age < 1.84 -> NEW_MOON
            age < 5.53 -> WAXING_CRESCENT
            age < 9.22 -> FIRST_QUARTER
            age < 12.91 -> WAXING_GIBBOUS
            age < 16.61 -> FULL_MOON
            age < 20.30 -> WANING_GIBBOUS
            age < 23.99 -> LAST_QUARTER
            age < 27.68 -> WANING_CRESCENT
            else -> NEW_MOON
        }

        /** Estimated illumination fraction from lunar age. */
        fun illumFromAge(age: Double): Double =
            (1 - kotlin.math.cos(2 * kotlin.math.PI * age / 29.53)) / 2
    }
}

@Serializable
data class TideEvent(
    val type: TideType,
    val epochMillis: Long,
    val heightMeters: Double,
)

/** What the water is doing at a NOAA current-prediction station. */
enum class CurrentType { SLACK, FLOOD, EBB }

/** One predicted current event — a slack (still water) or a max-flood /
 *  max-ebb with its speed. Velocity_Major is knots; negative on ebb. */
data class CurrentEvent(
    val type: CurrentType,
    val epochMillis: Long,
    /** Max current speed in knots — always 0 for slack. */
    val speedKn: Double,
    /** Direction the current runs toward, degrees true — flood dir on a
     *  flood event, ebb dir on ebb, null on slack. */
    val dirDeg: Int?,
)

@Serializable
data class DayTides(
    /** Local date at the station, ISO yyyy-MM-dd. */
    val date: String,
    val events: List<TideEvent>,
    /** Epoch millis in station-local time; null when the page does not list one. */
    val sunrise: Long? = null,
    val sunset: Long? = null,
    val moonrise: Long? = null,
    val moonset: Long? = null,
    /** Daily phase from the source table; null when absent or unparseable. */
    val moonPhase: MoonPhase? = null,
    /** Fraction of the lunar disc lit, 0..1; null when the page omits it. */
    val moonIllumination: Double? = null,
    /** Lunar age in days (0 = new moon); null when the page omits it. */
    val moonAgeDays: Int? = null,
)

/** One day's low→high envelope for the year view. */
data class YearDay(
    val date: String,
    val minM: Double,
    val maxM: Double,
    /** true = served by a prediction source; false = harmonic estimate. */
    val real: Boolean,
)

/** A year of daily ranges for the Year chart and the Tables 1-Year view. */
data class YearSeries(
    val days: List<YearDay>,
    val source: String,
    val estimated: Boolean,
)

@Serializable
data class TideData(
    val locationSlug: String,
    val locationName: String,
    val utcOffsetHours: Double,
    val fetchedAt: Long,
    val days: List<DayTides>,
    val weather: List<WeatherPeriod> = emptyList(),
    /** Station coordinates parsed from the page JSON-LD; null when absent. */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Active weather/disaster alerts at the station — NWS (US), MET
     *  Norway (Europe), GDACS (worldwide disaster-level). */
    val advisories: List<Advisory> = emptyList(),
    /** Latest NOAA observations for US stations; null elsewhere. Celsius. */
    val airTempC: Double? = null,
    val waterTempC: Double? = null,
    /** Which provider served this data — "tide-forecast.com" (primary),
     *  "Slackwater" (openwaters.io constituents), or "Estimate" (on-device
     *  harmonic re-synthesis of the last cached series). */
    val source: String = "tide-forecast.com",
    /** True when heights are model-synthesized rather than published
     *  predictions — the UI must label these clearly. */
    val estimated: Boolean = false,
    /** Latest measured water level (meters, MLLW) from the nearest NOAA
     *  CO-OPS gauge — US coverage only; null elsewhere or on failure.
     *  Datum matches NOAA predictions exactly, so the residual vs the
     *  predicted curve is meaningful (surge/setup signal). */
    val observedLevelM: Double? = null,
    /** Epoch millis of [observedLevelM]; 0 when absent. */
    val observedAt: Long = 0,
    /** Reporting gauge name for [observedLevelM]. */
    val observedStation: String? = null,
    /** IANA zone id when the source names one (Slackwater stations,
     *  geocoded no-tide places) — display paths prefer it over the fixed
     *  [utcOffsetHours] so station-local rendering survives DST edges. */
    val tzId: String? = null,
) {
    val allEvents: List<TideEvent> by lazy {
        days.flatMap { it.events }.sortedBy { it.epochMillis }
    }

    /** False for geocoded places with no tide coverage — the UI hides tide
     *  modules (hero, curve, Charts, Tables) rather than rendering empty
     *  shells; weather/astro/forecast surfaces keep working off the days'
     *  synthesized sun/moon fields and station coordinates. */
    val hasTides: Boolean get() = days.any { it.events.isNotEmpty() }
}

/** One active alert: display name, severity band, issuing body, the full
 *  bulletin text (rendered in-app in a detail sheet), and a link to the
 *  source's public report page ("" when the source gives none). */
@Serializable
data class Advisory(
    val event: String,
    val severity: String = "",
    val url: String = "",
    val source: String = "",
    /** One-line summary from the issuing agency (NWS headline, etc). */
    val headline: String = "",
    /** Full alert body — NWS uses `* WHAT...`/`* WHERE...` sections,
     *  MET/GDACS give prose or stripped HTML. "" when absent. */
    val description: String = "",
    /** Precautionary/preparedness actions (NWS `instruction`). */
    val instruction: String = "",
    /** Human-readable affected area list (NWS `areaDesc`, MET `area`). */
    val areaDesc: String = "",
    /** Issuing office/agency name (NWS `senderName`). */
    val senderName: String = "",
    /** Alert window, epoch millis; 0 when the source doesn't publish it. */
    val onsetMillis: Long = 0,
    val expiresMillis: Long = 0,
    /** NWS certainty/urgency bands ("Likely", "Expected"…). */
    val certainty: String = "",
    val urgency: String = "",
)

@Serializable
data class WeatherPeriod(
    val startMillis: Long,
    val durationSeconds: Long,
    val summary: String,
    /** Null wind/summary when the atmosphere model didn't answer —
     *  consumers must omit rather than render "0 mph" or "Clear". */
    val windSpeedKmh: Double?,
    val windAngleDeg: Double?,
    /** Null when no marine model covers the point (inland rivers) —
     *  consumers must not fabricate a calm-sea reading from it. */
    val swellHeightM: Double?,
    val swellPeriodS: Double,
    val swellDirection: String,
)

@Serializable
data class TideLocation(
    val slug: String,
    val name: String,
    val country: String,
    /** Geocoded places carry their own coordinates — tide-forecast slugs
     *  leave these null (the page's JSON-LD supplies them at fetch time). */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** True for places with no tide coverage — loads weather/astronomy
     *  while every tide surface is hidden. */
    val noTides: Boolean = false,
    /** IANA zone the geocoder reported (e.g. "America/Phoenix"). */
    val timeZoneId: String? = null,
) {
    val url: String get() = "https://www.tide-forecast.com/locations/$slug/tides/latest"
}

/** A country in the browse tree, grouped under its source-page continent. */
data class CountryEntry(
    val name: String,
    val path: String,
    val continent: String = "",
)

/** One autocomplete row from /locations/ac_location_name — [id, name, country].
 *  The id is server-side only; taps resolve the name through /locations/catch. */
data class PlaceSuggestion(
    val name: String,
    val country: String,
)
