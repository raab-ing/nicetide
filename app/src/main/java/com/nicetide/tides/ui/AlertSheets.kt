package com.nicetide.tides.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cyclone
import androidx.compose.material.icons.outlined.Landslide
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.Advisory
import com.nicetide.tides.data.Quake
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideSpace
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** True when an advisory carries enough body text to be worth a sheet —
 *  otherwise the tap falls back to the external report link. */
internal fun Advisory.hasDetail(): Boolean =
    description.isNotBlank() || instruction.isNotBlank() ||
        headline.isNotBlank() || areaDesc.isNotBlank()

internal fun Advisory.isSevere(): Boolean =
    severity.equals("Extreme", true) || severity.equals("Severe", true) ||
        severity.equals("Red", true) || severity.equals("Orange", true)

internal val Advisory.tint: Color
    get() = if (isSevere()) Color(TideTokens.NOW) else Color(TideTokens.WARNING)

/**
 * In-app advisory detail — renders the issuing agency's bulletin natively
 * instead of punting to their (often dated) web page. The official report
 * stays reachable via the footer link for provenance.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvisorySheet(
    advisory: Advisory,
    offset: ZoneId,
    timeFormat: String,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .navigationBarsPadding()
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Warning, contentDescription = null,
                    tint = advisory.tint, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(advisory.event, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }

            // provenance + classification chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())) {
                SheetChip(sourceLabel(advisory.source), advisory.tint)
                if (advisory.severity.isNotBlank())
                    SheetChip(advisory.severity, advisory.tint)
                if (advisory.certainty.isNotBlank())
                    SheetChip(advisory.certainty, MaterialTheme.colorScheme.primary)
                if (advisory.urgency.isNotBlank())
                    SheetChip(advisory.urgency, MaterialTheme.colorScheme.primary)
            }

            if (advisory.headline.isNotBlank()) Text(
                advisory.headline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )

            val window = alertWindow(advisory, offset, timeFormat)
            if (window != null || advisory.areaDesc.isNotBlank() ||
                advisory.senderName.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                if (window != null) FactRow("Active", window)
                if (advisory.areaDesc.isNotBlank())
                    FactRow("Area", advisory.areaDesc.replace(';', '·'))
                if (advisory.senderName.isNotBlank())
                    FactRow("Issued by", advisory.senderName)
            }

            val sections = bulletinSections(advisory.description)
            if (sections.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                sections.forEach { (head, body) ->
                    if (head.isNotBlank()) Text(head,
                        style = MaterialTheme.typography.labelLarge,
                        color = advisory.tint)
                    Text(body, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.85f))
                    Spacer(Modifier.height(2.dp))
                }
            }
            if (advisory.instruction.isNotBlank()) {
                Text("PRECAUTIONARY ACTIONS",
                    style = MaterialTheme.typography.labelLarge,
                    color = advisory.tint)
                Text(advisory.instruction.lines()
                    .joinToString(" ") { it.trim() }.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.85f))
            }

            if (advisory.url.isNotBlank()) {
                val context = LocalContext.current
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Data: ${sourceLabel(advisory.source)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.45f))
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse(advisory.url)))
                        }
                    }) {
                        Text("Official report")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null,
                            modifier = Modifier.size(14.dp))
                    }
                }
            } else Text("Data: ${sourceLabel(advisory.source)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
    }
}

/** Earthquake detail — the tile's tap target. Footer keeps the USGS event
 *  page one tap away (shakemaps/DYFI live there, not in the summary feed). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuakeSheet(
    quake: Quake,
    distKm: Double?,
    units: String = "m",
    distUnit: String = "auto",
    offset: ZoneId,
    timeFormat: String,
    others: List<Quake> = emptyList(),
    onSelectOther: ((Quake) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .navigationBarsPadding()
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Landslide, contentDescription = null,
                    tint = Color(TideTokens.SUNSET),
                    modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("M${"%.1f".format(quake.mag)}",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold)
                    Text(quake.magType.ifBlank { "earthquake" } +
                        " magnitude earthquake",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.6f))
                }
            }
            Text(quake.place, style = MaterialTheme.typography.titleMedium)

            if (quake.tsunami == 1) Row(
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Warning, contentDescription = null,
                    tint = Color(TideTokens.NOW), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("USGS issued a tsunami flag for this event",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(TideTokens.NOW))
            }

            if (quake.alert.isNotBlank()) Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetChip("PAGER ${quake.alert.uppercase(Locale.US)}",
                    pagerColor(quake.alert))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                .copy(alpha = 0.12f))
            FactRow("Occurred",
                fmtWhen(quake.timeMillis, offset, timeFormat) +
                    " · " + relAgo(quake.timeMillis))
            FactRow("Depth", "${quake.depthKm.roundToInt()} km")
            distKm?.let { FactRow("Distance",
                "${Format.distance(it, units, distUnit)} away") }
            FactRow("Epicenter",
                "${"%.2f".format(kotlin.math.abs(quake.lat))}°" +
                    (if (quake.lat < 0) "S" else "N") + ", " +
                    "${"%.2f".format(kotlin.math.abs(quake.lon))}°" +
                    (if (quake.lon < 0) "W" else "E"))
            if (quake.sig > 0) FactRow("Significance", "${quake.sig}")
            quake.felt?.let { FactRow("Felt reports", "$it") }
            quake.mmi?.let { FactRow("Max intensity", mmiRoman(it)) }

            // the rest of this week's nearby M4+ set — context for the
            // headline event, tappable to inspect each
            if (others.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                Text("ALSO NEARBY THIS WEEK",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                        .copy(alpha = 0.55f))
                others.take(5).forEach { q ->
                    Row(Modifier.fillMaxWidth()
                        .clip(androidx.compose.foundation.shape
                            .RoundedCornerShape(8.dp))
                        .let { m -> if (onSelectOther != null)
                            m.clickable { onSelectOther(q) } else m }
                        .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("M${"%.1f".format(q.mag)}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(TideTokens.SUNSET),
                            modifier = Modifier.width(52.dp))
                        Column(Modifier.weight(1f)) {
                            Text(q.place,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.85f))
                            Text(
                                listOfNotNull(
                                    relAgo(q.timeMillis),
                                    "${q.depthKm.roundToInt()} km deep",
                                    if (q.tsunami == 1) "tsunami flagged"
                                    else null,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.5f))
                        }
                    }
                }
            }

            if (quake.url.isNotBlank()) {
                val context = LocalContext.current
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Data: USGS", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.45f))
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse(quake.url)))
                        }
                    }) {
                        Text("Full USGS report")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null,
                            modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

/**
 * Tropical-system detail — one active NHC storm. Facts row + the official
 * public advisory linked in the footer (track graphics live on nhc.noaa.gov;
 * the advisory text is the authoritative product).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StormSheet(
    storm: com.nicetide.tides.data.Storm,
    distKm: Double?,
    units: String,
    windUnit: String,
    distUnit: String = "auto",
    pressureUnit: String = "auto",
    offset: ZoneId,
    timeFormat: String,
    onLocate: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val tint = if (storm.isMajor) Color(TideTokens.NOW) else Color(TideTokens.SUN)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .navigationBarsPadding()
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Cyclone, contentDescription = null,
                    tint = tint, modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(storm.name,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold)
                    Text(storm.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.6f))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())) {
                SheetChip(
                    if (storm.basin == "ep") "East Pacific" else "Atlantic",
                    MaterialTheme.colorScheme.primary)
                if (storm.hasWatches)
                    SheetChip("Watches in effect", Color(TideTokens.NOW))
                if (storm.advisoryNum.isNotBlank())
                    SheetChip("Advisory #${storm.advisoryNum}",
                        MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                .copy(alpha = 0.12f))
            if (storm.windKt > 0) {
                val kmh = storm.windKt * 1.852
                FactRow("Sustained wind",
                    "${Format.windSpeed(kmh, units, windUnit)} (${storm.windKt} kt)")
            }
            if (storm.pressureMb > 0)
                FactRow("Pressure",
                    Format.pressure(storm.pressureMb.toDouble(), units, pressureUnit))
            if (storm.moveDirDeg != null) {
                val spd = storm.moveSpeedMph?.let {
                    Format.windSpeed(it * 1.60934, units, windUnit) }
                FactRow("Movement",
                    compass16(storm.moveDirDeg.toDouble()) +
                        (spd?.let { " at $it" } ?: ""))
            }
            FactRow("Position",
                "${"%.1f".format(kotlin.math.abs(storm.lat))}°" +
                    (if (storm.lat < 0) "S" else "N") + ", " +
                    "${"%.1f".format(kotlin.math.abs(storm.lon))}°" +
                    (if (storm.lon < 0) "W" else "E"))
            distKm?.let { FactRow("Distance",
                "${Format.distance(it, units, distUnit)} away") }
            if (storm.updatedMillis > 0)
                FactRow("Advisory issued", relAgo(storm.updatedMillis))

            if (onLocate != null || storm.advisoryUrl.isNotBlank()) {
                val context = LocalContext.current
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = 0.12f))
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Data: NOAA NHC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                            .copy(alpha = 0.45f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onLocate != null) TextButton(onClick = onLocate) {
                            Text("Show on map")
                        }
                        if (storm.advisoryUrl.isNotBlank())
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW,
                                    Uri.parse(storm.advisoryUrl)))
                            }
                    }) {
                        Text("Official advisory")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null,
                            modifier = Modifier.size(14.dp))
                    }
                    }
                }
            }
        }
    }
}

// ---------------- helpers ----------------

internal fun compass16(deg: Double): String = Format.compass16(deg)

@Composable
private fun SheetChip(text: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(TideRadius.Pill),
    ) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = tint,
            maxLines = 1, softWrap = false)
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.width(96.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
        Text(value, Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f))
    }
}

private fun sourceLabel(source: String) = when (source) {
    "NWS" -> "NWS · National Weather Service"
    "MET" -> "MET Norway"
    "GDACS" -> "GDACS · UN/EU"
    else -> source.ifBlank { "Alert source" }
}

private fun pagerColor(level: String) = when (level.lowercase(Locale.US)) {
    "red" -> Color(TideTokens.NOW)
    "orange" -> Color(TideTokens.WARNING)
    "yellow" -> Color(TideTokens.SUN)
    else -> Color(0xFF66BB6A)
}

private val ROMAN = listOf("", "I", "II", "III", "IV", "V", "VI",
    "VII", "VIII", "IX", "X")

private fun mmiRoman(mmi: Double): String {
    val i = mmi.roundToInt().coerceIn(1, 10)
    return "${ROMAN[i]}${if (mmi >= 10.0) "+" else ""} (${
        "%.1f".format(mmi)})"
}

private fun fmtWhen(millis: Long, offset: ZoneId, tf: String): String {
    if (millis <= 0) return "—"
    val t = Instant.ofEpochMilli(millis).atZone(offset)
    val date = LocalDate.ofInstant(t.toInstant(), offset)
        .format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
    val time = if (tf == "24")
        t.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
    else t.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
    return "$date · $time"
}

private fun relAgo(t: Long): String {
    val h = (System.currentTimeMillis() - t) / 3_600_000L
    return when {
        h < 1 -> "<1h ago"
        h < 48 -> "${h}h ago"
        else -> "${h / 24}d ago"
    }
}

/** "Oct 13, 2:04 AM → 2:00 PM" (plus "expired" when past ends). */
private fun alertWindow(a: Advisory, offset: ZoneId, tf: String): String? {
    if (a.onsetMillis <= 0 && a.expiresMillis <= 0) return null
    val start = fmtWhen(a.onsetMillis, offset, tf)
    val end = fmtWhen(a.expiresMillis, offset, tf)
    val now = System.currentTimeMillis()
    val suffix = when {
        a.expiresMillis in 1 until now -> " · expired"
        a.expiresMillis > now ->
            " · ends ${relUntil(a.expiresMillis)}"
        else -> ""
    }
    return "$start → $end$suffix"
}

private fun relUntil(t: Long): String {
    val h = (t - System.currentTimeMillis()) / 3_600_000L
    return when {
        h < 1 -> "in <1h"
        h < 48 -> "in ${h}h"
        else -> "in ${h / 24}d"
    }
}

/**
 * Split an agency bulletin into labeled blocks. NWS bodies use
 * `* WHAT...`/`* WHERE...` headers and `&&` terminators; anything without
 * `*` sections comes back as one unlabeled block (MET prose, GDACS text).
 */
private fun bulletinSections(desc: String): List<Pair<String, String>> {
    if (desc.isBlank()) return emptyList()
    val heads = Regex("""\*\s*([A-Z][A-Z0-9 /&'—-]+)\.\.\.""")
        .findAll(desc).toList()
    if (heads.isEmpty())
        return listOf("" to desc.lines().joinToString(" ") { it.trim() }.trim())
    val out = mutableListOf<Pair<String, String>>()
    heads.forEachIndexed { i, m ->
        val end = heads.getOrNull(i + 1)?.range?.first ?: desc.length
        var body = desc.substring(m.range.last + 1, end)
        body = body.substringBefore("&&")
            .lines().joinToString(" ") { it.trim() }.trim()
        if (body.isNotBlank()) out += m.groupValues[1].trim() to body
    }
    return out
}
