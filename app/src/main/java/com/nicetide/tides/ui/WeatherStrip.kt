package com.nicetide.tides.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.WeatherPeriod
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact strip of the 3-hourly wind/swell periods parsed from the source
 * page — sits between the summary card and the chart. Hidden when the page
 * carried no weather data.
 */
@Composable
fun WeatherStrip(
    data: TideData,
    units: String,
    windUnit: String = "auto",
    tempUnit: String = "auto",
    timeFormat: String,
    offset: ZoneId,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    /** Whole-cell scale — the charts-page grab bar grows the strip. */
    scale: Float = 1f,
) {
    val periods = remember(data, nowMillis) {
        data.weather.filter { it.startMillis + it.durationSeconds * 1000 > nowMillis }
            .take(16)
    }
    if (periods.isEmpty()) return

    // uniform row structure — a cell without swell still renders its slot
    // ("—"), so every card in the strip is the same height and the row
    // doesn't reflow as taller cards scroll in
    val showSummary = periods.any { it.summary.isNotBlank() }
    val showWind = periods.any { it.windSpeedKmh != null }
    val showSwell = periods.any { (it.swellHeightM ?: 0.0) > 0.0 }

    val hourFmt = if (timeFormat == "24")
        DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    else DateTimeFormatter.ofPattern("h a", Locale.US)

    LazyRow(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp * scale),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        items(periods) { p -> WeatherCell(p, hourFmt, offset, units, windUnit,
            scale, showSummary, showWind, showSwell) }
    }
}

@Composable
private fun WeatherCell(p: WeatherPeriod, hourFmt: DateTimeFormatter, offset: ZoneId,
    units: String, windUnit: String, scale: Float,
    showSummary: Boolean, showWind: Boolean, showSwell: Boolean) {
    val sub = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    // scale the density, not the widgets — every dp and sp inside grows
    // together so the cell stays proportioned
    val d = androidx.compose.ui.platform.LocalDensity.current
    val scaled = remember(scale) {
        androidx.compose.ui.unit.Density(d.density * scale, d.fontScale)
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides scaled
    ) {
    Surface(
        color = glassColor(),
        border = glassBorder(),
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                Instant.ofEpochMilli(p.startMillis).atZone(offset).format(hourFmt),
                style = MaterialTheme.typography.labelMedium,
                color = dim,
            )
            if (showSummary) {
                Text(
                    if (p.summary.isNotBlank()) weatherLabel(p.summary) else "—",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (p.summary.isNotBlank())
                        MaterialTheme.colorScheme.onSurface else dim,
                    maxLines = 1,
                )
            }
            if (showWind) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // source angle is "from" (meteorological) — show "to" instead
                    if (p.windAngleDeg != null) Icon(
                        Icons.Outlined.ArrowUpward,
                        contentDescription = null,
                        tint = sub,
                        modifier = Modifier.size(15.dp)
                            .rotate(p.windAngleDeg.toFloat() + 180f),
                    )
                    Text(
                        p.windSpeedKmh?.let {
                            windText(it, units, windUnit) +
                                (p.windAngleDeg?.let { d ->
                                    " ${Format.compass16(d)}" } ?: "")
                        } ?: "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = sub,
                    )
                }
            }
            if (showSwell) {
                Text(
                    if ((p.swellHeightM ?: 0.0) > 0.0) swellText(p, units) else "—",
                    style = MaterialTheme.typography.labelMedium,
                    color = dim,
                    maxLines = 1,
                )
            }
        }
    }
    }
}

/** The source uses telegraphic abbreviations — map the common ones to
 * readable labels and capitalize the rest. */
internal fun weatherLabel(summary: String): String = when (summary.trim().lowercase(Locale.US)) {
    "risk tstorm", "tstorm", "t-storm", "thunderstorms" -> "T-storm risk"
    "rain shwrs", "shwrs", "rain showers" -> "Rain showers"
    "ltng tstorm", "lgt tstorm" -> "T-storms likely"
    "risk rain", "chc rain", "chance rain" -> "Chance of rain"
    "mod rain" -> "Moderate rain"
    "lt rain", "lt rain shwrs" -> "Light rain"
    else -> summary.replaceFirstChar { it.uppercase(Locale.US) }
}

private fun windText(kmh: Double, units: String, windUnit: String): String =
    Format.windSpeed(kmh, units, windUnit)

private fun swellText(p: WeatherPeriod, units: String): String {
    val h = if (units == "ft")
            "${((p.swellHeightM ?: 0.0) * 3.28084).roundToInt()} ft"
        else "%.1f m".format(p.swellHeightM ?: 0.0)
    val dir = if (p.swellDirection.isNotBlank()) " ${p.swellDirection}" else ""
    val per = if (p.swellPeriodS > 0) " · ${p.swellPeriodS.roundToInt()}s" else ""
    return "Swell $h$dir$per"
}
