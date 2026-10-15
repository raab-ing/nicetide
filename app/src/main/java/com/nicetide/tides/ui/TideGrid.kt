package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.ui.theme.LocalTidePalette
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * "Grid" — a carpet-plot of the tide over the forecast window. Rows are
 * days, columns are hours, cell depth encodes water height. The ebb/flood
 * pattern reads instantly as a texture: bright ridges are high water,
 * dark troughs are low. Alternative to the curve for spotting "when this
 * week gets shallow" patterns.
 *
 * Drag pans through the days, pinch zooms the hour axis (24h → 6h), tap a
 * cell for a precise readout.
 */
@Composable
fun TideGrid(
    data: TideData,
    units: String,
    timeFormat: String,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    val events = remember(data) { data.allEvents }
    if (events.isEmpty()) return
    val offset = remember(data) { Format.stationZone(data) }
    val unitFactor = if (units == "ft") 3.28084 else 1.0
    val unitLabel = if (units == "ft") "ft" else "m"

    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePalette.current
    val hiColor = palette.curve ?: cs.primary
    val loColor = cs.surface
    val midColor = hiColor.copy(alpha = 0.5f)
    fun heightColor(f: Float): Color = when {
        f < 0.5f -> lerpColor(loColor, midColor, f * 2f)
        else -> lerpColor(midColor, hiColor, (f - 0.5f) * 2f)
    }

    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.LEFT
        }
    }
    labelPaint.color = cs.onSurface.copy(alpha = 0.7f).toArgb()
    labelPaint.textSize = with(density) { 11.sp.toPx() }
    val selPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.LEFT
            isFakeBoldText = true
        }
    }
    selPaint.color = cs.onSurface.toArgb()
    selPaint.textSize = with(density) { 14.sp.toPx() }

    // day rows over the fetched window
    val dayList = remember(data) {
        data.days.mapNotNull {
            runCatching { LocalDate.parse(it.date) }.getOrNull()
        }.distinct().sorted()
    }
    val totalDays = dayList.size
    if (totalDays == 0) return
    val dayStartMs = remember(dayList) {
        dayList.map { it.atStartOfDay().atZone(offset).toInstant().toEpochMilli() }
    }

    val sampler = remember(events) { TideMath.sampler(events) }
    var hi = Double.NEGATIVE_INFINITY
    var lo = Double.POSITIVE_INFINITY
    for (e in events) { hi = max(hi, e.heightMeters); lo = min(lo, e.heightMeters) }
    val span = (hi - lo).coerceAtLeast(0.05)

    // hour-window (x) + day-window (y)
    var visibleHours by remember { mutableFloatStateOf(24f) }
    var hourStartF by remember { mutableFloatStateOf(0f) }
    var rowStartF by remember { mutableFloatStateOf(0f) }
    var sel by remember { mutableStateOf<Pair<Int, Int>?>(null) } // day, hour

    // grid scroll redraws at 60fps — formatters and the dash effect are
    // remembered, not recompiled per row per frame
    val rowFmt = remember { DateTimeFormatter.ofPattern("EEE d", Locale.US) }
    val selFmt = remember { DateTimeFormatter.ofPattern("EEE MMM d", Locale.US) }
    val nowFx = remember {
        androidx.compose.ui.graphics.PathEffect.dashPathEffect(
            floatArrayOf(6f, 6f)) }

    val hourMarks = if (timeFormat == "24")
        intArrayOf(0, 6, 12, 18, 24) else intArrayOf(0, 6, 12, 18, 24)
    val hourLabel = { hh: Int ->
        if (timeFormat == "24") "%02d".format(hh)
        else when (hh) { 0 -> "12a"; 6 -> "6a"; 12 -> "12p"; 18 -> "6p"; else -> "${hh}p" }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription =
                    "Tide grid — days by hours, brightness shows water height. " +
                    "Drag to move, pinch to zoom hours, tap a cell for its height."
            }
            .pointerInput(data) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val w = size.width; val h = size.height
                    val padL = with(density) { 58.dp.toPx() }
                    val cellW = (w - padL) / visibleHours
                    val cellH = (h - with(density) { 26.dp.toPx() }) /
                        totalDays.coerceAtLeast(1)
                    if (zoom != 1f) {
                        val anchor = hourStartF +
                            (centroid.x - padL) / cellW
                        visibleHours = (visibleHours / zoom)
                            .coerceIn(6f, 24f)
                        hourStartF = anchor - (centroid.x - padL) /
                            ((w - padL) / visibleHours)
                    }
                    hourStartF -= pan.x / cellW
                    hourStartF = hourStartF.coerceIn(0f, 24f - visibleHours)
                    rowStartF -= pan.y / cellH
                    rowStartF = rowStartF.coerceIn(0f,
                        max(0f, totalDays - (h / cellH)))
                }
            }
            .pointerInput(data) {
                detectTapGestures { pos ->
                    val w = size.width; val h = size.height
                    val padL = with(density) { 58.dp.toPx() }
                    val padB = with(density) { 26.dp.toPx() }
                    val cellW = (w - padL) / visibleHours
                    val cellH = (h - padB) / totalDays.coerceAtLeast(1)
                    val hr = (hourStartF + (pos.x - padL) / cellW).toInt()
                    val di = (rowStartF + pos.y / cellH).toInt()
                    sel = if (hr in 0..23 && di in 0 until totalDays) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        di to hr
                    } else null
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val padL = with(density) { 58.dp.toPx() }
        val padB = with(density) { 26.dp.toPx() }
        val gridW = w - padL
        val gridH = h - padB
        if (gridW <= 0 || gridH <= 0) return@Canvas
        val cellW = gridW / visibleHours
        val cellH = gridH / totalDays

        val nowRow = Instant.ofEpochMilli(nowMillis).atZone(offset).toLocalDate()
        val nowRowIdx = dayList.indexOf(nowRow)
        val nowHourF = (nowMillis - (nowRow.atStartOfDay()
            .atZone(offset).toInstant().toEpochMilli())) / 3600_000f

        // ---- cells ----
        val r0 = rowStartF.toInt().coerceAtLeast(0)
        val r1 = min(totalDays - 1,
            (rowStartF + h / cellH).toInt() + 1)
        for (di in r0..r1) {
            val ds = dayStartMs[di]
            val rowY = (di - rowStartF) * cellH
            var hx = hourStartF.toInt().coerceAtLeast(0)
            while (hx * cellW - hourStartF * cellW < gridW && hx < 24) {
                val v = (sampler.at(ds + hx * 3600_000L) ?: continue)
                val f = ((v - lo) / span).toFloat()
                val cx = padL + (hx - hourStartF) * cellW
                drawRoundRect(
                    color = heightColor(f.coerceIn(0f, 1f)),
                    topLeft = Offset(cx, rowY),
                    size = Size(cellW - 1f, cellH - 1f),
                    cornerRadius = CornerRadius(min(3.dp.toPx(), cellH / 4f)),
                )
                hx++
            }
            // day label — left gutter
            val d = dayList[di]
            drawContext.canvas.nativeCanvas.drawText(
                d.format(rowFmt),
                4.dp.toPx(), rowY + cellH / 2f + 4.dp.toPx(), labelPaint)
            // today row outline
            if (di == nowRowIdx) {
                drawRoundRect(
                    Color(TideTokens.NOW),
                    topLeft = Offset(padL, rowY),
                    size = Size(gridW, cellH - 1f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        // now column tick
        if (nowHourF in hourStartF..(hourStartF + visibleHours)) {
            val nx = padL + (nowHourF - hourStartF) * cellW
            drawLine(Color(TideTokens.NOW), Offset(nx, 0f),
                Offset(nx, gridH), 1f,
                pathEffect = nowFx)
        }

        // ---- hour labels along the bottom ----
        for (hh in hourMarks) {
            if (hh >= 24) continue
            if (hh < hourStartF || hh > hourStartF + visibleHours) continue
            val tx = padL + (hh - hourStartF) * cellW + cellW / 2f
            drawContext.canvas.nativeCanvas.drawText(
                hourLabel(hh), tx - 8.dp.toPx(), h - 6.dp.toPx(), labelPaint)
        }

        // ---- selection readout ----
        sel?.let { (di, hr) ->
            val t = dayStartMs[di] + hr * 3600_000L
            val v = sampler.at(t) ?: return@let
            val d = dayList[di]
            val txt = "${d.format(selFmt)}  " +
                "${hourLabel(hr)}:00  ·  ${Format.height(v, units)}"
            val tw = selPaint.measureText(txt) + 16.dp.toPx()
            val bh = 26.dp.toPx()
            drawRoundRect(cs.surface.copy(alpha = 0.95f),
                topLeft = Offset(padL, 2.dp.toPx()),
                size = Size(tw, bh),
                cornerRadius = CornerRadius(bh / 2f))
            drawContext.canvas.nativeCanvas.drawText(txt,
                padL + 8.dp.toPx(), 2.dp.toPx() + 18.dp.toPx(), selPaint)
            // crosshair on the tapped cell
            val cx = padL + (hr - hourStartF) * cellW
            val rowY = (di - rowStartF) * cellH
            drawRect(cs.onSurface.copy(alpha = 0.55f),
                topLeft = Offset(cx, rowY),
                size = Size(cellW - 1f, cellH - 1f),
                style = Stroke(1.5.dp.toPx()))
        }

        // legend — top-right pill so it never collides with the hour
        // labels that share the bottom edge
        val legendTxt = "low ${Format.height(lo, units)} dark · " +
            "high ${Format.height(hi, units)} bright"
        val legendW = labelPaint.measureText(legendTxt) + 16.dp.toPx()
        val legendH = 22.dp.toPx()
        drawRoundRect(cs.surface.copy(alpha = 0.85f),
            topLeft = Offset(w - legendW - 4.dp.toPx(), 2.dp.toPx()),
            size = Size(legendW, legendH),
            cornerRadius = CornerRadius(legendH / 2f))
        drawContext.canvas.nativeCanvas.drawText(legendTxt,
            w - legendW - 4.dp.toPx() + 8.dp.toPx(),
            2.dp.toPx() + 15.dp.toPx(), labelPaint)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)
