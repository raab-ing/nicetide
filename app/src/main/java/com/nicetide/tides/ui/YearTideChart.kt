package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import com.nicetide.tides.data.YearSeries
import com.nicetide.tides.ui.theme.LocalTidePalette
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Whole-year tide envelope — daily low→high slivers over 365 days, sourced
 * from real predictions where the station has coverage (NOAA year feed,
 * Slackwater constituents) and clearly dimmed/labelled when the span beyond
 * the source window is synthesized on-device.
 *
 * Interactions mirror the curve chart: drag pans across the year, pinch
 * zooms from 14 days out to the full year, tap a sliver for that day's range.
 */
@Composable
fun YearTideChart(
    data: TideData,
    series: YearSeries?,
    units: String,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    val offset = Format.stationZone(data)
    val unitFactor = if (units == "ft") 3.28084 else 1.0
    val unitLabel = if (units == "ft") "ft" else "m"

    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePalette.current
    val barColor = palette.curve ?: cs.primary
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val labelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    labelPaint.color = cs.onSurface.copy(alpha = 0.7f).toArgb()
    labelPaint.textSize = with(density) { 13.sp.toPx() }
    val badgePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }
    badgePaint.color = cs.onSurface.copy(alpha = 0.55f).toArgb()
    badgePaint.textSize = with(density) { 13.sp.toPx() }

    val days: List<com.nicetide.tides.data.YearDay> =
        series?.days ?: emptyList()
    val total = days.size

    // window: index into days + how many are on screen — like the curve's
    // windowStart/visibleMillis, but the unit is a day
    var visibleDays by remember { mutableFloatStateOf(365f) }
    var startIdxF by remember { mutableFloatStateOf(0f) }
    var cursorIdx by remember { mutableStateOf<Int?>(null) }

    val startOfYear: LocalDate? = remember(series) {
        days.firstOrNull()?.let { LocalDate.parse(it.date) }
    }
    // pan/zoom redraws at 60fps — formatters, paths, dash effects and the
    // real→estimated boundary are remembered, not rebuilt per frame
    val monthFmt = remember { DateTimeFormatter.ofPattern("MMM", Locale.US) }
    val dayFmt = remember { DateTimeFormatter.ofPattern("MMM d", Locale.US) }
    val topLine = remember { Path() }
    val botLine = remember { Path() }
    val dividerFx = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f)) }
    val nowFx = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) }
    val selPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.LEFT
            isFakeBoldText = true
        }
    }
    val realDays = remember(days) {
        days.indexOfFirst { !it.real }.let { if (it < 0) days.size else it }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Yearly tide range chart. " +
                    "Drag to move through the year, pinch to zoom, " +
                    "tap a day for its tide range."
            }
            .pointerInput(series) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    if (total == 0) return@detectTransformGestures
                    val daysPerPx = visibleDays / size.width
                    if (zoom != 1f) {
                        val anchor = startIdxF + centroid.x * daysPerPx
                        visibleDays = (visibleDays / zoom)
                            .coerceIn(14f, total.toFloat())
                        startIdxF = anchor - centroid.x *
                            (visibleDays / size.width)
                    }
                    startIdxF -= pan.x * daysPerPx
                    startIdxF = startIdxF.coerceIn(
                        0f, max(0f, total - visibleDays))
                }
            }
            .pointerInput(series) {
                detectTapGestures(
                    // double-tap zooms in on that day — an accessible path
                    // to zoom for users who can't pinch (and a quick drill-in)
                    onDoubleTap = { pos ->
                        if (total == 0) return@detectTapGestures
                        if (visibleDays > 14f) {
                            val daysPerPx = visibleDays / size.width
                            val anchor = startIdxF + pos.x * daysPerPx
                            visibleDays = (visibleDays / 2.5f)
                                .coerceIn(14f, total.toFloat())
                            startIdxF = (anchor - pos.x *
                                (visibleDays / size.width))
                                .coerceIn(0f, max(0f, total - visibleDays))
                        } else visibleDays = total.toFloat()
                            .also { startIdxF = 0f }
                        haptics.performHapticFeedback(
                            HapticFeedbackType.LongPress)
                    },
                ) { pos ->
                    if (total == 0) return@detectTapGestures
                    val idx = (startIdxF +
                        pos.x * visibleDays / size.width).toInt()
                    if (idx in 0 until total) {
                        if (cursorIdx != idx)
                            haptics.performHapticFeedback(
                                HapticFeedbackType.TextHandleMove)
                        cursorIdx = idx
                    } else cursorIdx = null
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val padTop = with(density) { 30.dp.toPx() }
        val padBottom = with(density) { 22.dp.toPx() }
        val chartH = h - padTop - padBottom
        if (chartH <= 0) return@Canvas

        if (series == null) {
            labelPaint.textAlign = android.graphics.Paint.Align.CENTER
            drawContext.canvas.nativeCanvas.drawText(
                "Loading year…", w / 2f, padTop + chartH / 2, labelPaint)
            return@Canvas
        }
        if (total == 0) return@Canvas
        val first = startOfYear ?: return@Canvas

        // global y-range over the visible window — spring/neap shows as a
        // real vertical modulation rather than a per-window renormalization
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (d in days) { lo = min(lo, d.minM); hi = max(hi, d.maxM) }
        lo *= unitFactor; hi *= unitFactor
        val span = (hi - lo).coerceAtLeast(0.1)
        fun y(v: Double) = padTop + ((hi - v) / span * chartH).toFloat()
        fun x(idx: Int) = (idx - startIdxF) * (w / visibleDays)
        val dayW = w / visibleDays
        val barW = (dayW * 0.62f).coerceAtLeast(1.5f)

        // real data span (bright) vs estimated (dim) — boundary precomputed
        // at composition so pan/zoom frames don't rescan the year

        // ---- dividers + labels — months at far zoom, weeks when close ----
        val last = first.plusDays(total.toLong())
        var d = first
        while (!d.isAfter(last)) {
            val i = java.time.temporal.ChronoUnit.DAYS.between(first, d).toInt()
            val mx = x(i) + dayW / 2f
            val showLabel = when {
                visibleDays <= 35f -> d.dayOfMonth % 7 == 1 || i == 0
                else -> d.dayOfMonth == 1
            }
            if (showLabel && mx in 0f..w) {
                drawLine(cs.onSurface.copy(alpha = 0.18f), Offset(mx, padTop),
                    Offset(mx, padTop + chartH), 1f,
                    pathEffect = dividerFx)
                drawContext.canvas.nativeCanvas.drawText(
                    d.format(if (visibleDays <= 35f) dayFmt else monthFmt),
                    (mx + dayW * 12).coerceIn(30f, w - 30f), h - 4f, labelPaint)
            }
            d = d.plusDays(1)
        }

        // ---- slivers + envelope outlines ----
        topLine.rewind(); botLine.rewind()
        var lineStarted = false
        val i0 = startIdxF.toInt().coerceAtLeast(0)
        val i1 = min(total - 1, (startIdxF + visibleDays).toInt() + 1)
        for (i in i0..i1) {
            val dd = days[i]
            if (dd.maxM - dd.minM < 0.001) continue  // gap day (no events)
            val cx = x(i) + dayW / 2f
            drawRoundRect(
                color = barColor.copy(alpha = if (dd.real) 0.85f else 0.34f),
                topLeft = Offset(cx - barW / 2f, y(dd.maxM * unitFactor)),
                size = Size(barW,
                    (y(dd.minM * unitFactor) - y(dd.maxM * unitFactor))
                        .coerceAtLeast(1.5f)),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
            val ty = y(dd.maxM * unitFactor); val by = y(dd.minM * unitFactor)
            if (!lineStarted) { topLine.moveTo(cx, ty); botLine.moveTo(cx, by)
                lineStarted = true }
            else { topLine.lineTo(cx, ty); botLine.lineTo(cx, by) }
        }
        drawPath(topLine, barColor.copy(alpha = 0.45f),
            style = Stroke(with(density) { 1.dp.toPx() }))
        drawPath(botLine, barColor.copy(alpha = 0.45f),
            style = Stroke(with(density) { 1.dp.toPx() }))

        // ---- now marker ----
        val nowIdx = java.time.temporal.ChronoUnit.DAYS
            .between(first, Instant.ofEpochMilli(nowMillis)
                .atZone(offset).toLocalDate()).toInt()
        val nx = x(nowIdx) + dayW / 2f
        if (nx in 0f..w) {
            drawLine(androidx.compose.ui.graphics.Color(TideTokens.NOW),
                Offset(nx, padTop), Offset(nx, padTop + chartH),
                with(density) { 1.5.dp.toPx() },
                pathEffect = nowFx)
        }

        // ---- tapped-day readout, pinned top-left ----
        cursorIdx?.takeIf { it in 0 until total }?.let { i ->
            val dd = days[i]
            val txt = "${LocalDate.parse(dd.date).format(dayFmt)}  ·  " +
                "${Format.height(dd.minM, units)} – " +
                Format.height(dd.maxM, units) +
                if (!dd.real) "  ·  est." else ""
            selPaint.color = cs.onSurface.toArgb()
            selPaint.textSize = with(density) { 14.sp.toPx() }
            drawContext.canvas.nativeCanvas.drawText(txt,
                with(density) { 10.dp.toPx() },
                padTop - with(density) { 8.dp.toPx() }, selPaint)
            val cx = x(i) + dayW / 2f
            drawLine(cs.onSurface.copy(alpha = 0.5f), Offset(cx, padTop),
                Offset(cx, padTop + chartH), 1.5f)
        }

        // ---- provenance ----
        val src = if (series.estimated)
            "Estimated — harmonic fit of ${data.days.size}-day data"
        else "via ${series.source}"
        drawContext.canvas.nativeCanvas.drawText(src,
            w - with(density) { 8.dp.toPx() },
            padTop + chartH - with(density) { 8.dp.toPx() }, badgePaint)
        if (realDays < total) {
            drawContext.canvas.nativeCanvas.drawText(
                "real → dim past ${
                    first.plusDays(realDays.toLong()).format(dayFmt)}",
                w - with(density) { 8.dp.toPx() },
                padTop + with(density) { 12.dp.toPx() }, badgePaint)
        }
    }
}
