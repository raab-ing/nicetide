package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZoneId

/**
 * Optional timeline lanes rendered under the tide chart. Each lane draws in
 * the same x-space as the chart above — [wStart]/[wLen] are broadcast by
 * TideChart as the user pans and zooms, so the lanes always show the same
 * slice of time.
 */

private val LaneHeight = 32.dp
private val LanePadLeft = 2.dp   // mirrors TideChart's padLeftPx

val CHART_LANES = listOf(
    "sun" to "Sun", "moon" to "Moon", "wind" to "Wind",
    "swell" to "Swell", "temp" to "Temp", "humidity" to "Humidity",
    "gauge" to "Gauge",
)

@Composable
private fun Lane(
    label: String,
    description: String,
    value: String? = null,
    content: DrawScope.(w: Float, h: Float) -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(LaneHeight)
        .semantics(mergeDescendants = true) {
            contentDescription = "$label timeline. $description" }) {
        Canvas(Modifier.fillMaxSize()) {
            if (size.width <= LanePadLeft.toPx() * 2) return@Canvas
            content(size.width, size.height)
        }
        Text(label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            modifier = Modifier.align(Alignment.TopStart)
                .padding(start = 4.dp, top = 1.dp))
        if (value != null) Text(value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.TopEnd)
                .padding(end = 4.dp, top = 1.dp))
    }
}

/** x(t) — the same affine map TideChart uses (2dp left pad, full width). */
private fun laneX(t: Long, wStart: Long, wLen: Long, w: Float, padPx: Float): Float =
    padPx + ((t - wStart).toDouble() / wLen * (w - padPx)).toFloat()

/** Dashed vertical continuing the chart's tap crosshair through the lane. */
private fun DrawScope.drawLaneCursor(
    t: Long, wStart: Long, wLen: Long, w: Float, h: Float, padPx: Float, color: Color,
) {
    val cx = laneX(t, wStart, wLen, w, padPx)
    drawLine(color.copy(alpha = 0.6f), Offset(cx, 0f), Offset(cx, h),
        1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
}

/** Thin coral continuation of the chart's Now line. */
private fun DrawScope.drawLaneNow(
    t: Long, wStart: Long, wLen: Long, w: Float, h: Float, padPx: Float,
) {
    val cx = laneX(t, wStart, wLen, w, padPx)
    drawLine(Color(TideTokens.NOW).copy(alpha = 0.45f), Offset(cx, 0f), Offset(cx, h),
        1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
}

/** Linear interpolation of a time series at [t] — the same straight-line
 *  value the sparkline is already drawing at that x. Clamps at the ends.
 *  [points] must be time-ascending — every caller builds from chronological
 *  API lists, so no defensive sort happens on the hot path. */
private fun valueAt(points: List<Pair<Long, Double>>, t: Long): Double? {
    if (points.isEmpty()) return null
    if (t <= points.first().first) return points.first().second
    for (i in 1 until points.size) {
        if (points[i].first >= t) {
            val a = points[i - 1]; val b = points[i]
            val span = (b.first - a.first).toDouble()
            if (span <= 0) return b.second
            val f = (t - a.first) / span
            return a.second + (b.second - a.second) * f
        }
    }
    return points.last().second
}

/** Daylight band per day plus boundary ticks — sun up = warm band. */
@Composable
fun SunLane(
    data: TideData, wStart: Long, wLen: Long, offset: ZoneId,
    cursorMillis: Long?, nowMillis: Long, timeFormat: String,
) {
    val sun = Color(TideTokens.SUN)
    val tick = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val cursor = MaterialTheme.colorScheme.onSurface
    val padPx = with(LocalDensity.current) { LanePadLeft.toPx() }
    val wEnd = wStart + wLen
    val cursorT = cursorMillis?.takeIf { it in wStart..wEnd }
    val readoutT = cursorT ?: nowMillis.takeIf { it in wStart..wEnd }
    // rise/set for the day under the crosshair (or today when now is visible)
    val value = readoutT?.let { t ->
        val date = Instant.ofEpochMilli(t).atZone(offset).toLocalDate().toString()
        data.days.firstOrNull { it.date == date }?.let { d ->
            val sr = d.sunrise?.let { Format.time(it, offset, timeFormat) }
            val ss = d.sunset?.let { Format.time(it, offset, timeFormat) }
            if (sr == null && ss == null) null
            else "↑${sr ?: "—"}  ↓${ss ?: "—"}"
        }
    }
    Lane("Sun", "Daylight bands across the visible days — dim edges are " +
        "civil twilight (first/last light), bright caps the golden hour.",
        value) { w, h ->
        fun x(t: Long) = laneX(t, wStart, wLen, w, padPx)
        val yMid = h * 0.62f
        drawLine(track, Offset(padPx, yMid), Offset(w, yMid), 1.dp.toPx())
        val bandTop = yMid - 4.dp.toPx(); val bandH = 8.dp.toPx()
        fun band(t0: Long, t1: Long, c: Color) {
            if (t1 <= t0) return
            val x0 = x(t0).coerceIn(padPx, w); val x1 = x(t1).coerceIn(padPx, w)
            if (x1 <= padPx || x0 >= w || x1 - x0 < 1f) return
            drawRect(c, Offset(x0, bandTop),
                androidx.compose.ui.geometry.Size(x1 - x0, bandH))
        }
        for (d in data.days) {
            val sr = d.sunrise ?: continue
            val ss = d.sunset ?: continue
            val date = runCatching {
                java.time.LocalDate.parse(d.date) }.getOrNull() ?: continue
            // civil twilight + golden hour computed at their real zeniths —
            // golden ≈ sun between horizon and ~6° altitude
            val lat = data.latitude; val lon = data.longitude
            // the math returns a station-local wall time for THIS offset —
            // convert back with the same ZoneOffset or DST edges shift an hour
            val dayOff = offset.rules.getOffset(
                date.atTime(12, 0).atZone(offset).toInstant())
            fun sun(zen: Double, rising: Boolean): Long? =
                if (lat == null || lon == null) null
                else com.nicetide.tides.data.SolarMath.sunTime(
                    date, lat, lon, zen, rising, dayOff)
                    ?.let { lt ->
                        java.time.LocalDateTime.of(date, lt)
                            .toInstant(dayOff).toEpochMilli() }
            val dawn = sun(com.nicetide.tides.data.SolarMath.ZENITH_CIVIL,
                rising = true)
            val dusk = sun(com.nicetide.tides.data.SolarMath.ZENITH_CIVIL,
                rising = false)
            val goldAM = sun(84.0, rising = true)
            val goldPM = sun(84.0, rising = false)
            if (dawn != null) band(dawn, sr, sun.copy(alpha = 0.15f))
            if (goldAM != null)
                band(sr, goldAM, Color(TideTokens.SUNSET).copy(alpha = 0.55f))
            band(sr, ss, sun.copy(alpha = 0.30f))
            if (goldPM != null)
                band(goldPM, ss, Color(TideTokens.SUNSET).copy(alpha = 0.55f))
            if (dusk != null) band(ss, dusk, sun.copy(alpha = 0.15f))
            drawCircle(sun, 2.2f.dp.toPx(), Offset(x(sr).coerceIn(padPx, w), yMid))
            drawCircle(tick, 2.2f.dp.toPx(), Offset(x(ss).coerceIn(padPx, w), yMid))
        }
        if (nowMillis in wStart..wEnd)
            drawLaneNow(nowMillis, wStart, wLen, w, h, padPx)
        cursorT?.let { drawLaneCursor(it, wStart, wLen, w, h, padPx, cursor) }
    }
}

/** Moonrise/moonset ticks + a phase disc at each day's midday. */
@Composable
fun MoonLane(
    data: TideData, wStart: Long, wLen: Long, offset: ZoneId,
    cursorMillis: Long?, nowMillis: Long, timeFormat: String,
) {
    val moon = Color(TideTokens.MOON)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val cursor = MaterialTheme.colorScheme.onSurface
    val padPx = with(LocalDensity.current) { LanePadLeft.toPx() }
    val wEnd = wStart + wLen
    val cursorT = cursorMillis?.takeIf { it in wStart..wEnd }
    val readoutT = cursorT ?: nowMillis.takeIf { it in wStart..wEnd }
    val value = readoutT?.let { t ->
        val date = Instant.ofEpochMilli(t).atZone(offset).toLocalDate().toString()
        data.days.firstOrNull { it.date == date }?.let { d ->
            val mr = d.moonrise?.let { Format.time(it, offset, timeFormat) }
            val ms = d.moonset?.let { Format.time(it, offset, timeFormat) }
            if (mr == null && ms == null) null
            else "↑${mr ?: "—"}  ↓${ms ?: "—"}"
        }
    }
    Lane("Moon", "Moonrise, moonset, and phase for each day.", value) { w, h ->
        fun x(t: Long) = laneX(t, wStart, wLen, w, padPx)
        val yMid = h * 0.62f
        drawLine(track, Offset(padPx, yMid), Offset(w, yMid), 1.dp.toPx())
        for (d in data.days) {
            d.moonrise?.let { drawCircle(moon, 2.2f.dp.toPx(), Offset(x(it), yMid)) }
            d.moonset?.let {
                drawCircle(moon.copy(alpha = 0.45f), 2.2f.dp.toPx(), Offset(x(it), yMid)) }
            // phase disc at noon of the day
            val noon = runCatching {
                LocalDate.parse(d.date).atTime(12, 0).atZone(offset)
                    .toEpochSecond() * 1000
            }.getOrNull() ?: continue
            val cx = x(noon)
            if (cx < padPx || cx > w) continue
            val r = 4.dp.toPx()
            drawCircle(moon.copy(alpha = 0.25f), r, Offset(cx, yMid))
            val illum = (d.moonIllumination ?: 0.0).coerceIn(0.0, 1.0)
            if (illum > 0.02) drawArc(moon, 0f, 360f * illum.toFloat(), true,
                Offset(cx - r, yMid - r), androidx.compose.ui.geometry.Size(r * 2, r * 2))
        }
        if (nowMillis in wStart..wEnd)
            drawLaneNow(nowMillis, wStart, wLen, w, h, padPx)
        cursorT?.let { drawLaneCursor(it, wStart, wLen, w, h, padPx, cursor) }
    }
}

/** Sparkline scaffold shared by the numeric lanes — normalized to the
 *  visible window's own range so every zoom level stays legible. */
@Composable
private fun SparkLane(
    label: String,
    description: String,
    points: List<Pair<Long, Double>>,
    wStart: Long,
    wLen: Long,
    color: Color,
    value: String? = null,
    cursorMillis: Long? = null,
    nowMillis: Long = 0L,
) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val cursor = MaterialTheme.colorScheme.onSurface
    val padPx = with(LocalDensity.current) { LanePadLeft.toPx() }
    val wEnd = wStart + wLen
    Lane(label, description, value) { w, h ->
        fun x(t: Long) = laneX(t, wStart, wLen, w, padPx)
        val top = h * 0.34f; val bottom = h - 3.dp.toPx()
        drawLine(track, Offset(padPx, bottom), Offset(w, bottom), 1.dp.toPx())
        val vis = points.filter { it.first in (wStart - 3 * 3600_000L)..(wStart + wLen + 3 * 3600_000L) }
        if (vis.size >= 2) {
            val lo = vis.minOf { it.second }; val hi = vis.maxOf { it.second }
            val span = (hi - lo).coerceAtLeast(0.01)
            fun y(v: Double) = bottom - ((v - lo) / span * (bottom - top)).toFloat()
            val area = Path(); val line = Path()
            vis.forEachIndexed { i, p ->
                val px = x(p.first).coerceIn(padPx, w); val py = y(p.second)
                if (i == 0) { line.moveTo(px, py); area.moveTo(px, bottom); area.lineTo(px, py) }
                else { line.lineTo(px, py); area.lineTo(px, py) }
            }
            val lastX = x(vis.last().first).coerceIn(padPx, w)
            area.lineTo(lastX, bottom); area.close()
            drawPath(area, color.copy(alpha = 0.18f))
            drawPath(line, color, style = Stroke(1.6f.dp.toPx()))
        }
        if (nowMillis in wStart..wEnd)
            drawLaneNow(nowMillis, wStart, wLen, w, h, padPx)
        cursorMillis?.takeIf { it in wStart..wEnd }
            ?.let { drawLaneCursor(it, wStart, wLen, w, h, padPx, cursor) }
    }
}

@Composable
fun WindLane(
    data: TideData, wStart: Long, wLen: Long,
    units: String, windUnit: String,
    cursorMillis: Long?, nowMillis: Long,
) {
    // rebuilt only when the weather series changes — not on every pan frame
    val pts = androidx.compose.runtime.remember(data.weather) {
        data.weather.mapNotNull { p ->
            p.windSpeedKmh?.let { p.startMillis to it } } }
    val wEnd = wStart + wLen
    val t = cursorMillis?.takeIf { it in wStart..wEnd }
        ?: nowMillis.takeIf { it in wStart..wEnd }
    SparkLane("Wind", "Wind speed over the visible hours.", pts,
        wStart, wLen, MaterialTheme.colorScheme.secondary,
        value = t?.let { valueAt(pts, it)?.let { v -> Format.windSpeed(v, units, windUnit) } },
        cursorMillis = cursorMillis, nowMillis = nowMillis)
}

@Composable
fun SwellLane(
    data: TideData, wStart: Long, wLen: Long,
    units: String,
    cursorMillis: Long?, nowMillis: Long,
) {
    val pts = androidx.compose.runtime.remember(data.weather) {
        data.weather.mapNotNull { p ->
            p.swellHeightM?.let { p.startMillis to it } } }
    val wEnd = wStart + wLen
    val t = cursorMillis?.takeIf { it in wStart..wEnd }
        ?: nowMillis.takeIf { it in wStart..wEnd }
    SparkLane("Swell", "Swell height over the visible hours.", pts,
        wStart, wLen, MaterialTheme.colorScheme.primary,
        value = t?.let { valueAt(pts, it)?.let { v -> Format.heightWithUnit(v, units) } },
        cursorMillis = cursorMillis, nowMillis = nowMillis)
}

@Composable
fun TempLane(
    report: WeatherReport?, wStart: Long, wLen: Long,
    units: String, tempUnit: String,
    cursorMillis: Long?, nowMillis: Long,
) {
    val pts = androidx.compose.runtime.remember(report) {
        (report?.hourly ?: emptyList())
            .mapNotNull { h -> h.tempC?.let { h.millis to it } } }
    val wEnd = wStart + wLen
    val t = cursorMillis?.takeIf { it in wStart..wEnd }
        ?: nowMillis.takeIf { it in wStart..wEnd }
    SparkLane("Temp", "Air temperature over the visible hours.", pts,
        wStart, wLen, Color(TideTokens.SUNSET),
        value = t?.let { valueAt(pts, it)?.let { v -> Format.temp(v, units, tempUnit) } },
        cursorMillis = cursorMillis, nowMillis = nowMillis)
}

/**
 * Relative humidity — a fixed 0–100% scale (not normalized like the spark
 * lanes) with labeled 100/50/0 gridlines on the left so the curve reads as
 * an absolute percentage against time.
 */
@Composable
fun HumidityLane(
    report: WeatherReport?, wStart: Long, wLen: Long,
    cursorMillis: Long?, nowMillis: Long,
) {
    val points = androidx.compose.runtime.remember(report) {
        (report?.hourly ?: emptyList()).mapNotNull { h ->
            h.humidityPct?.let { h.millis to it.toDouble().coerceIn(0.0, 100.0) }
        }
    }
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val scrim = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
    val labelArgb = MaterialTheme.colorScheme.onSurface
        .copy(alpha = 0.55f).toArgb()
    val cursor = MaterialTheme.colorScheme.onSurface
    val padPx = with(LocalDensity.current) { LanePadLeft.toPx() }
    val wEnd = wStart + wLen
    val t = cursorMillis?.takeIf { it in wStart..wEnd }
        ?: nowMillis.takeIf { it in wStart..wEnd }
    val value = t?.let { valueAt(points, it)?.let { v -> "${v.toInt()}%" } }
    Lane("Humidity",
        "Relative humidity percent over the visible hours, " +
            "fixed zero to one hundred scale.", value) { w, h ->
        fun x(t: Long) = laneX(t, wStart, wLen, w, padPx)
        val top = h * 0.30f; val bottom = h - 3.dp.toPx()
        fun y(v: Double) = bottom - (v / 100f * (bottom - top)).toFloat()
        // labeled 100/50/0 gridlines — the absolute scale anchor
        val paint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = labelArgb
            textSize = 8.5f * density
            textAlign = android.graphics.Paint.Align.LEFT
        }
        for (v in listOf(100.0, 50.0, 0.0)) {
            val gy = y(v)
            drawLine(track, Offset(padPx, gy), Offset(w, gy), 1.dp.toPx())
            val label = v.toInt().toString()
            val tw = paint.measureText(label)
            val fm = paint.fontMetrics
            val th = fm.bottom - fm.top
            val cy = (gy - th / 2f).coerceIn(0f, h - th)
            drawRect(scrim, Offset(padPx, cy - 1f),
                androidx.compose.ui.geometry.Size(tw + 5f, th + 2f))
            drawContext.canvas.nativeCanvas.drawText(
                label, padPx + 2.5f, cy - fm.top, paint)
        }
        val vis = points.filter {
            it.first in (wStart - 3 * 3600_000L)..(wStart + wLen + 3 * 3600_000L) }
        if (vis.size >= 2) {
            val color = Color(TideTokens.PRIMARY)
            val area = Path(); val line = Path()
            vis.forEachIndexed { i, p ->
                val px = x(p.first).coerceIn(padPx, w); val py = y(p.second)
                if (i == 0) { line.moveTo(px, py); area.moveTo(px, bottom)
                    area.lineTo(px, py) }
                else { line.lineTo(px, py); area.lineTo(px, py) }
            }
            val lastX = x(vis.last().first).coerceIn(padPx, w)
            area.lineTo(lastX, bottom); area.close()
            drawPath(area, color.copy(alpha = 0.16f))
            drawPath(line, color, style = Stroke(1.6f.dp.toPx()))
        }
        if (nowMillis in wStart..wEnd)
            drawLaneNow(nowMillis, wStart, wLen, w, h, padPx)
        cursorMillis?.takeIf { it in wStart..wEnd }
            ?.let { drawLaneCursor(it, wStart, wLen, w, h, padPx, cursor) }
    }
}

/**
 * Measured-vs-predicted overlay — the "storm surge" lane. Plots the nearest
 * CO-OPS gauge's hourly water level (bold dots/line) against the predicted
 * curve (thin track) in the *predicted* visible height range, so a storm
 * pushing extra water shows as the dots riding above the curve. The readout
 * is the residual (observed − predicted) — positive = surge/setup.
 */
@Composable
fun GaugeLane(
    data: TideData,
    observed: List<Pair<Long, Double>>,
    wStart: Long,
    wLen: Long,
    units: String,
    cursorMillis: Long?, nowMillis: Long,
) {
    val sampler = androidx.compose.runtime.remember(data.allEvents) {
        com.nicetide.tides.data.TideMath.sampler(data.allEvents)
    }
    val wEnd = wStart + wLen
    val t = cursorMillis?.takeIf { it in wStart..wEnd }
        ?: nowMillis.takeIf { it in wStart..wEnd }
    val value = t?.let { tt ->
        val obs = valueAt(observed, tt)
        val pred = sampler.at(tt)
        if (obs != null && pred != null) {
            val d = obs - pred
            (if (d >= 0) "+" else "") + Format.heightWithUnit(d, units) +
                " vs pred"
        } else null
    }
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val predC = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val obsC = Color(TideTokens.NOW)
    val cursor = MaterialTheme.colorScheme.onSurface
    val padPx = with(LocalDensity.current) { LanePadLeft.toPx() }
    Lane("Gauge",
        "Measured water level dots against the predicted curve; " +
            "the readout is the residual, positive meaning surge.", value) { w, h ->
        fun x(t: Long) = laneX(t, wStart, wLen, w, padPx)
        val top = h * 0.34f; val bottom = h - 3.dp.toPx()
        drawLine(track, Offset(padPx, bottom), Offset(w, bottom), 1.dp.toPx())
        // normalize to the *predicted* range in the window — same scale as
        // the curve above, so vertical separation reads as real surplus
        val (lo, hi) = com.nicetide.tides.data.TideMath
            .heightRange(data.allEvents, wStart, wEnd)
        val span = (hi - lo).coerceAtLeast(0.05)
        fun y(v: Double) = bottom -
            (((v - lo) / span).toFloat().coerceIn(-0.15f, 1.15f)) * (bottom - top)
        // predicted curve — the baseline the dots are judged against
        val step = (wLen / 64).coerceAtLeast(60_000L)
        var px: Float? = null; var py: Float? = null
        var tt = wStart
        while (tt <= wEnd) {
            sampler.at(tt)?.let { v ->
                val cx = x(tt).coerceIn(padPx, w); val cy = y(v)
                if (px != null)
                    drawLine(predC, Offset(px!!, py!!), Offset(cx, cy),
                        1.dp.toPx())
                px = cx; py = cy
            }
            tt += step
        }
        // observed series — points joined when consecutive samples are <2h apart
        val vis = observed.filter {
            it.first in (wStart - 3 * 3600_000L)..(wEnd + 3 * 3600_000L) }
        var ox: Float? = null; var oy: Float? = null; var ot: Long? = null
        for (p in vis) {
            val cx = x(p.first).coerceIn(padPx, w); val cy = y(p.second)
            if (ox != null && ot != null &&
                p.first - ot!! < 2 * 3600_000L)
                drawLine(obsC.copy(alpha = 0.7f), Offset(ox!!, oy!!),
                    Offset(cx, cy), 1.4f.dp.toPx())
            drawCircle(obsC, 1.8f.dp.toPx(), Offset(cx, cy))
            ox = cx; oy = cy; ot = p.first
        }
        if (nowMillis in wStart..wEnd)
            drawLaneNow(nowMillis, wStart, wLen, w, h, padPx)
        cursorMillis?.takeIf { it in wStart..wEnd }
            ?.let { drawLaneCursor(it, wStart, wLen, w, h, padPx, cursor) }
    }
}

/** The enabled lanes stacked under the chart, aligned to its window. When the
 *  chart's tap cursor is set, each lane continues the crosshair and reads out
 *  its value at that exact time; otherwise the readout follows "now". */
@Composable
fun ChartLanes(
    lanes: Set<String>,
    data: TideData,
    report: WeatherReport?,
    observed: List<Pair<Long, Double>> = emptyList(),
    wStart: Long,
    wLen: Long,
    offset: ZoneId,
    cursorMillis: Long?,
    nowMillis: Long,
    units: String,
    windUnit: String,
    tempUnit: String,
    timeFormat: String,
    modifier: Modifier = Modifier,
) {
    if (lanes.isEmpty() || wLen <= 0) return
    Column(modifier.fillMaxWidth().padding(top = 2.dp)) {
        for (lane in CHART_LANES) {
            if (lane.first !in lanes) continue
            when (lane.first) {
                "sun" -> SunLane(data, wStart, wLen, offset,
                    cursorMillis, nowMillis, timeFormat)
                "moon" -> MoonLane(data, wStart, wLen, offset,
                    cursorMillis, nowMillis, timeFormat)
                "wind" -> WindLane(data, wStart, wLen, units, windUnit,
                    cursorMillis, nowMillis)
                "swell" -> SwellLane(data, wStart, wLen, units,
                    cursorMillis, nowMillis)
                "temp" -> TempLane(report, wStart, wLen, units, tempUnit,
                    cursorMillis, nowMillis)
                "humidity" -> HumidityLane(report, wStart, wLen,
                    cursorMillis, nowMillis)
                "gauge" -> if (observed.isNotEmpty())
                    GaugeLane(data, observed, wStart, wLen, units,
                        cursorMillis, nowMillis)
            }
        }
    }
}
