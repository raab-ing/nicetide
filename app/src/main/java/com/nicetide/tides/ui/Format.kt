package com.nicetide.tides.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** Shared formatting helpers (station-local time, unit conversion). */
object Format {

    // DateTimeFormatter is immutable and thread-safe — keep the handful of
    // patterns the draw loops hit per frame instead of recompiling per call
    private val FMT_HM_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val FMT_HM_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val FMT_DAY_US = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)
    private val FMT_DAY_INTL = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
    private val FMT_DAY_LABEL = DateTimeFormatter.ofPattern("MMM.d, EEE", Locale.US)

    fun stationOffset(data: com.nicetide.tides.data.TideData): ZoneOffset =
        ZoneOffset.ofTotalSeconds((data.utcOffsetHours * 3600).roundToInt())

    /** Station zone with real DST rules when the source named one —
     *  geocoded/Slackwater places carry tzId, so "station" mode renders
     *  every instant under the zone that applies on that date. */
    fun stationZone(data: com.nicetide.tides.data.TideData): ZoneId =
        data.tzId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
            ?: stationOffset(data)

    /** Display zone per the "station" | "device" time-zone preference.
     *  Device mode returns the real ZoneId so DST transitions resolve
     *  per-instant — a fixed offset-at-now would render times an hour off
     *  for dates on the far side of a boundary. */
    fun displayOffset(data: com.nicetide.tides.data.TideData, tz: String): ZoneId =
        if (tz == "device") java.time.ZoneId.systemDefault()
        else stationZone(data)

    fun metersTo(meters: Double, units: String): Double =
        if (units == "ft") meters * 3.28084 else meters

    fun height(meters: Double, units: String): String =
        if (units == "ft") String.format(Locale.US, "%.2f", meters * 3.28084)
        else String.format(Locale.US, "%.2f", meters)

    fun heightWithUnit(meters: Double, units: String): String =
        height(meters, units) + if (units == "ft") " ft" else " m"

    /** "64°" — Celsius source rendered per the temperature pref; "auto"
     *  follows the height pref (ft → °F) for backward compatibility. */
    fun temp(celsius: Double, units: String, tempUnit: String = "auto"): String {
        val fahrenheit = if (tempUnit == "auto") units == "ft" else tempUnit == "f"
        return if (fahrenheit) "${(celsius * 9 / 5 + 32).roundToInt()}°"
        else "${celsius.roundToInt()}°"
    }

    /** Wind speed — km/h source. "auto" follows the height pref. */
    fun windSpeed(kmh: Double, units: String, windUnit: String): String =
        when (if (windUnit == "auto") (if (units == "ft") "mph" else "kmh") else windUnit) {
            "mph" -> "${(kmh * 0.621371).roundToInt()} mph"
            "kn" -> "${(kmh * 0.539957).roundToInt()} kn"
            else -> "${kmh.roundToInt()} km/h"
        }

    /** Wind without the number — just the resolved unit label. */
    fun windUnitLabel(units: String, windUnit: String): String =
        when (if (windUnit == "auto") (if (units == "ft") "mph" else "kmh") else windUnit) {
            "mph" -> "mph"; "kn" -> "kn"; else -> "km/h"
        }

    /** Long-range distance — km source. "auto" follows the height pref;
     *  "nmi" gives the nautical-mile convention used in marine forecasts. */
    fun distance(km: Double, units: String, distUnit: String = "auto"): String =
        when (if (distUnit == "auto") (if (units == "ft") "mi" else "km") else distUnit) {
            "nmi" -> "${(km * 0.539957).roundToInt()} nmi"
            "mi" -> "${(km * 0.621371).roundToInt()} mi"
            else -> "${km.roundToInt()} km"
        }

    /** Visibility — meter source. Follows the distance pref; small values
     *  fall to the fine unit (ft/m) under auto, m under nmi. */
    fun visibility(m: Double, units: String, distUnit: String = "auto"): String =
        when (if (distUnit == "auto") (if (units == "ft") "mi" else "km") else distUnit) {
            "nmi" -> {
                val nmi = m * 0.000539957
                if (nmi >= 0.5) "%.1f nmi".format(Locale.US, nmi)
                else "${m.roundToInt()} m"
            }
            "mi" -> {
                val mi = m / 1609.34
                if (mi >= 0.6) "%.1f mi".format(Locale.US, mi)
                else "${(m * 3.28084).roundToInt()} ft"
            }
            else -> {
                val km = m / 1000.0
                if (km >= 1) "%.1f km".format(Locale.US, km)
                else "${m.roundToInt()} m"
            }
        }

    /** Precipitation — mm source. Follows the height pref like "auto" does
     *  everywhere else: ft → inches, m → millimeters. */
    fun precip(mm: Double, units: String): String =
        if (units == "ft") "%.2f in".format(Locale.US, mm / 25.4)
        else "%.1f mm".format(Locale.US, mm)

    /** Sea-level pressure — hPa source. "auto" follows the height pref
     *  (ft → inHg, m → hPa). mb ≈ hPa, labeled hPa. */
    fun pressure(hPa: Double, units: String, pressureUnit: String = "auto"): String =
        when (if (pressureUnit == "auto") (if (units == "ft") "inhg" else "hpa") else pressureUnit) {
            "inhg" -> "%.2f inHg".format(Locale.US, hPa * 0.02953)
            else -> "${hPa.roundToInt()} hPa"
        }

    /** 16-point compass abbreviation for a meteorological direction
     *  (degrees the flow comes FROM). */
    fun compass16(deg: Double): String {
        val dirs = arrayOf("N","NNE","NE","ENE","E","ESE","SE","SSE",
            "S","SSW","SW","WSW","W","WNW","NW","NNW")
        return dirs[(((deg % 360) + 360) % 360 / 22.5).roundToInt() % 16]
    }

    /** Round [raw] up to a 1/2/5×10ⁿ "nice" axis step — shared by the
     *  Compose tide chart and the widget bitmap renderers. */
    fun niceStep(raw: Double): Double {
        if (raw <= 0) return 1.0
        val mag = 10.0.pow(kotlin.math.floor(kotlin.math.log10(raw)))
        val n = raw / mag
        return when {
            n < 1.5 -> 1.0 * mag
            n < 3.5 -> 2.0 * mag
            n < 7.5 -> 5.0 * mag
            else -> 10.0 * mag
        }
    }

    fun time(millis: Long, offset: ZoneId, fmt: String): String {
        val t = Instant.ofEpochMilli(millis).atZone(offset)
        return t.format(if (fmt == "24") FMT_HM_24 else FMT_HM_12)
    }

    /** "Tue Oct 14" (us) or "Tue 14 Oct" (intl) — day ordering pref. */
    fun dayDate(date: LocalDate, fmt: String): String =
        date.format(if (fmt == "intl") FMT_DAY_INTL else FMT_DAY_US)

    fun dayLabel(date: LocalDate, offset: ZoneId): String {
        val today = LocalDate.now(offset)
        val suffix = when (date) {
            today -> ", Today"
            today.plusDays(1) -> ", Tomorrow"
            else -> ""
        }
        return date.format(FMT_DAY_LABEL) + suffix
    }

    fun nowInZone(offset: ZoneId): ZonedDateTime =
        ZonedDateTime.now(offset)

    /** "just now" / "12m ago" / "3h 5m ago" — staleness label for feeds.
     *  NBSP before "ago" so the value+unit never wraps apart. */
    fun relTime(t: Long): String {
        val mins = (System.currentTimeMillis() - t) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "${mins}m ago"
            else -> "${mins / 60}h ${mins % 60}m ago"
        }
    }

    /** "Updated 20m ago · via NOAA" — the provenance tail shared by the
     *  location pill and the ocean masthead. Only worth showing the source
     *  when a fallback served the data, or heights are model-synthesized;
     *  diacritic-insensitive compare drops a source that merely repeats the
     *  place name ("via Puerto…" beside "Puerto Peñasco"). */
    fun provenance(d: com.nicetide.tides.data.TideData, stale: Boolean,
                   placeName: String): String {
        fun strip(s: String) =
            java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replace("\\p{M}".toRegex(), "")
        return listOfNotNull(
            (if (stale) "Offline · updated " else "Updated ") + relTime(d.fetchedAt),
            when {
                d.estimated -> "Estimated tides"
                d.source != "tide-forecast.com" -> {
                    val src = if (strip(d.source)
                            .contains(strip(placeName), ignoreCase = true))
                        d.source.substringBefore(" ") else d.source
                    "via $src"
                }
                else -> null
            },
        ).joinToString(" · ")
    }
}
