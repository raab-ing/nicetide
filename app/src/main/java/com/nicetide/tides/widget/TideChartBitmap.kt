package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.CelestialIcons
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Renders the tide curve to a Bitmap for the home-screen widget
 * (Glance can't draw on a canvas directly, so we hand it a bitmap).
 * Colors/labels are driven by [WidgetConfig].
 */
object TideChartBitmap {

    private const val COL_NIGHT = 0x33000000
    private val COL_NOW = TideTokens.NOW
    private val COL_SUN = TideTokens.SUN
    private val COL_SUNSET = TideTokens.SUNSET
    private val COL_MOON = TideTokens.MOON
    private val COL_MOON_DARK = TideTokens.MOON_DARK

    /**
     * Renders a tide curve covering [fromMillis]..[toMillis].
     * Transparent background — the widget supplies the card color.
     * The curve starts at the very left edge; axis labels are drawn inside it.
     */
    fun render(
        data: TideData,
        fromMillis: Long,
        toMillis: Long,
        widthPx: Int,
        heightPx: Int,
        units: String,
        timeFormat: String,
        offset: ZoneId,
        config: WidgetConfig,
        dateFormat: String = "us",
        labels: Boolean = true,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val events = data.allEvents
        if (events.isEmpty() || widthPx <= 0 || heightPx <= 0) {
            if (!data.hasTides && widthPx > 0 && heightPx > 0)
                drawNoTideLabel(c, widthPx.toFloat(), heightPx.toFloat(),
                    config.resolvedText.toInt())
            return bmp
        }

        val unitFactor = if (units == "ft") 3.28084 else 1.0
        val dp = widthPx / 400f // rough density scale for labels
        val fs = config.fontScale

        val graphColor = config.resolvedGraph.toInt()
        val labelColor = config.resolvedText.toInt()

        val padL = 2f * dp
        // label-free renders (the notification's collapsed wave) reclaim the
        // text margins so the curve fills nearly the whole strip height
        val padB = if (labels)
            (15f * dp * fs).coerceAtMost(heightPx * 0.16f) else 4f * dp
        val padT = if (labels)
            (22f * dp * fs).coerceAtMost(heightPx * 0.22f) else 4f * dp
        val chartW = widthPx - padL
        val chartH = heightPx - padT - padB
        if (chartW <= 0 || chartH <= 0) return bmp

        val span = toMillis - fromMillis
        // y-range over the visible window — keeps waves tall on short widgets
        val (minH, maxH) = TideMath.heightRange(events, fromMillis, toMillis).let {
            (it.first * unitFactor) to (it.second * unitFactor)
        }
        val hSpan = (maxH - minH).coerceAtLeast(0.1)

        fun x(t: Long) = padL + ((t - fromMillis).toDouble() / span * chartW).toFloat()
        fun y(hv: Double) = padT + ((maxH - hv) / hSpan * chartH).toFloat()

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor; textSize = 9f * dp * fs
            textAlign = Paint.Align.CENTER
            alpha = 0xCC
        }
        val extPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor; textSize = 9.5f * dp * fs
            textAlign = Paint.Align.CENTER; isFakeBoldText = true
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, padT, 0f, padT + chartH,
                withAlpha(graphColor, 0.85f), withAlpha(graphColor, 0.15f),
                Shader.TileMode.CLAMP
            )
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = graphColor; strokeWidth = 2.2f * dp; style = Paint.Style.STROKE
        }
        val gridPaint = Paint().apply {
            color = withAlpha(labelColor, 0.08f); strokeWidth = 1f
        }
        val dayDivPaint = Paint().apply {
            color = withAlpha(labelColor, 0.22f); strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(4f, 8f), 0f)
        }
        val hourFmt = if (timeFormat == "24")
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h a", Locale.US)
        val dayFmt = DateTimeFormatter.ofPattern(
            if (dateFormat == "intl") "d EEE" else "EEE d", Locale.US)

        // night shading — edge-to-top, feathered twilight edges
        for (r in TideMath.nightIntervals(
            data.days, fromMillis, toMillis, offset)) {
            val x0 = x(r.first); val x1 = x(r.last)
            val bw = x1 - x0
            if (bw <= 0f) continue
            val f = (14f * dp / bw).coerceIn(0.02f, 0.33f)
            val nightPaint = Paint().apply {
                shader = LinearGradient(
                    x0, 0f, x1, 0f,
                    intArrayOf(0x00000000, COL_NIGHT, COL_NIGHT, 0x00000000),
                    floatArrayOf(0f, f, 1f - f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRect(x0, 0f, x1, padT + chartH, nightPaint)
        }

        // day boundaries + labels
        var d = Instant.ofEpochMilli(fromMillis).atZone(offset).toLocalDate()
        val lastDay = Instant.ofEpochMilli(toMillis).atZone(offset).toLocalDate()
        while (!d.isAfter(lastDay)) {
            val t0 = d.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
            val x0 = x(t0)
            if (t0 >= fromMillis && x0 <= widthPx) {
                c.drawLine(x0, padT, x0, padT + chartH, dayDivPaint)
            }
            if (labels && t0 + 24 * 3600_000 > fromMillis && t0 < toMillis) {
                val cx = (x(maxOf(t0, fromMillis)) + x(minOf(t0 + 24 * 3600_000, toMillis))) / 2
                val label = d.format(dayFmt)
                // bottom-corner labels must clear the widget's rounded corners
                val half = labelPaint.measureText(label) / 2 + 16f * dp
                if (cx > padL) c.drawText(label, cx.coerceIn(padL + half, widthPx - half), heightPx - 4f * dp, labelPaint)
            }
            d = d.plusDays(1)
        }

        // y ticks — labels drawn inside the chart's left edge
        val step = Format.niceStep(hSpan / 3)
        labelPaint.textAlign = Paint.Align.LEFT
        var tv = floor(minH / step) * step
        val topTick = floor(maxH / step) * step
        while (tv <= maxH + 0.0001) {
            val ty = y(tv)
            if (ty in padT..(padT + chartH)) {
                c.drawLine(padL, ty, widthPx.toFloat(), ty, gridPaint)
                if (labels) {
                    var txt = if (kotlin.math.abs(tv) < 0.005) "0"
                    else String.format(Locale.US, "%.1f", tv)
                    // unit on the topmost tick so the axis reads "16.1 ft" etc.
                    if (kotlin.math.abs(tv - topTick) < 0.0001)
                        txt += if (units == "ft") " ft" else " m"
                    c.drawText(txt, padL + 3f * dp, ty - 1.5f * dp, labelPaint)
                }
            }
            tv += step
        }
        labelPaint.textAlign = Paint.Align.CENTER

        // curve — cursor sampler avoids a sort+scan per pixel
        val sampler = TideMath.sampler(events)
        val line = Path()
        val fill = Path()
        var px = padL
        var first = true
        while (px <= widthPx) {
            val t = fromMillis + ((px - padL) / chartW * span).toLong()
            val hv = (sampler.at(t) ?: minH) * unitFactor
            val py = y(hv).coerceIn(0f, heightPx.toFloat())
            if (first) { line.moveTo(px, py); fill.moveTo(px, py); first = false }
            else { line.lineTo(px, py); fill.lineTo(px, py) }
            px += 2f
        }
        fill.lineTo(widthPx.toFloat(), padT + chartH)
        fill.lineTo(padL, padT + chartH)
        fill.close()
        c.drawPath(fill, fillPaint)
        c.drawPath(line, linePaint)

        // extrema labels (only when the window is small enough to stay readable).
        // Clamped inside the plot, dodging the Now line, and never entering the
        // day-label band at the bottom edge.
        val now = System.currentTimeMillis()
        val nx = if (now in fromMillis..toMillis) x(now) else Float.NaN
        if (span <= 4L * 24 * 3600_000) {
            for (e in events) {
                if (e.epochMillis < fromMillis || e.epochMillis > toMillis) continue
                val ex = x(e.epochMillis)
                val ey = y(e.heightMeters * unitFactor)
                if (labels) {
                    val tStr = Instant.ofEpochMilli(e.epochMillis).atZone(offset).format(hourFmt)
                    val hStr = String.format(Locale.US, "%.1f", e.heightMeters * unitFactor)
                    // clamp on the WIDER of the two label lines — the
                    // height line ("16.4") can out-reach the time line at
                    // the right edge
                    val halfW = maxOf(extPaint.measureText(tStr),
                        labelPaint.measureText(hStr)) / 2 + 6f * dp
                    var lx = ex.coerceIn(padL + halfW, widthPx - halfW)
                    if (!nx.isNaN() && kotlin.math.abs(lx - nx) < halfW + 6f * dp) {
                        lx = if (lx >= nx) nx + halfW + 6f * dp else nx - halfW - 6f * dp
                        lx = lx.coerceIn(padL + halfW, widthPx - halfW)
                    }
                    var ty = if (e.type == TideType.HIGH) ey - 10f * dp else ey + 18f * dp
                    // keep the two-line label above the day-label band
                    val maxBaseline = padT + chartH - 10f * dp * fs - 2f * dp
                    if (ty > maxBaseline) {
                        ty = ey - 10f * dp // flip above the point like a high label
                        if (ty - 8f * dp < padT) ty = maxBaseline
                    }
                    // and never clip off the top of the bitmap
                    ty = ty.coerceAtLeast(9f * dp * fs)
                    c.drawText(tStr, lx, ty, extPaint)
                    c.drawText(hStr, lx, ty + 10f * dp * fs, labelPaint)
                }
                c.drawCircle(ex, ey, 2.5f * dp, extPaint)
            }
        }

        // sun/moon markers on the curve — shared CelestialIcons so widget and
        // app render the same glyphs (sun disc+rays, phase-shaped moon)
        for (day in data.days) {
            day.sunrise?.let { t ->
                if (t in fromMillis..toMillis)
                    CelestialIcons.drawSun(c, x(t), y((sampler.at(t) ?: 0.0) * unitFactor),
                        4f * dp, COL_SUN, null)
            }
            day.sunset?.let { t ->
                if (t in fromMillis..toMillis)
                    CelestialIcons.drawSun(c, x(t), y((sampler.at(t) ?: 0.0) * unitFactor),
                        4f * dp, COL_SUNSET, null)
            }
            day.moonrise?.let { t ->
                if (t in fromMillis..toMillis)
                    CelestialIcons.drawMoon(c, x(t), y((sampler.at(t) ?: 0.0) * unitFactor),
                        3.6f * dp, day.moonPhase, day.moonIllumination, COL_MOON, COL_MOON_DARK, null)
            }
            day.moonset?.let { t ->
                if (t in fromMillis..toMillis)
                    CelestialIcons.drawMoon(c, x(t), y((sampler.at(t) ?: 0.0) * unitFactor),
                        3.6f * dp, day.moonPhase, day.moonIllumination, COL_MOON, COL_MOON_DARK, null)
            }
        }

        // now line
        if (now in fromMillis..toMillis) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COL_NOW; strokeWidth = 1.4f * dp
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            c.drawLine(x(now), padT, x(now), padT + chartH, p)
        }

        return bmp
    }

}
