package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Circular tide-clock dial. The ring sweeps a full turn between the previous
 * and next extrema: the accent arc marks elapsed time, the leading dot is
 * "now". Center shows current height, direction arrow, and next event.
 */
object TideClockBitmap {

    fun render(
        data: TideData,
        widthPx: Int,
        heightPx: Int,
        units: String,
        timeFormat: String,
        offset: ZoneId,
        config: WidgetConfig,
        now: Long = System.currentTimeMillis(),
    ): Bitmap {
        val bmp = Bitmap.createBitmap(
            widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val events = data.allEvents
        if (events.isEmpty()) {
            if (!data.hasTides)
                drawNoTideLabel(c, widthPx.toFloat(), heightPx.toFloat(),
                    config.resolvedText.toInt())
            return bmp
        }

        val W = widthPx.toFloat(); val H = heightPx.toFloat()
        val textC = config.resolvedText.toInt()
        val graphC = config.resolvedGraph.toInt()
        val bgC = config.resolvedBg.toInt()
        val subC = withAlpha(textC, 0.72f)
        val fs = config.fontScale
        val unit = if (units == "m") 1.0 else 3.28084
        val hourFmt = if (timeFormat == "24")
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h:mm a", Locale.US)

        c.drawColor(bgC)

        val prev = TideMath.prevEvent(events, now)
        val next = TideMath.nextEvent(events, now)

        val cx = W / 2f
        val cy = H / 2f
        val side = min(W, H)
        val ringR = side * 0.36f
        val strokeW = side * 0.055f
        val ring = RectF(cx - ringR, cy - ringR, cx + ringR, cy + ringR)

        // ---- ring track ----
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(textC, 0.14f)
            style = Paint.Style.STROKE; strokeWidth = strokeW
        }
        c.drawArc(ring, 0f, 360f, false, track)

        if (prev != null && next != null) {
            val span = (next.epochMillis - prev.epochMillis).toFloat()
            val frac = ((now - prev.epochMillis) / span).coerceIn(0f, 1f)

            // hour ticks between prev and next — truthful spacing
            val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(textC, 0.30f)
                style = Paint.Style.STROKE; strokeWidth = side * 0.012f
            }
            var t = (prev.epochMillis / 3_600_000L + 1) * 3_600_000L
            while (t < next.epochMillis) {
                val a = (t - prev.epochMillis) / span
                val ang = Math.toRadians((a * 360f - 90f).toDouble())
                val ix = cx + cos(ang).toFloat() * (ringR - strokeW * 0.8f)
                val iy = cy + sin(ang).toFloat() * (ringR - strokeW * 0.8f)
                val ox = cx + cos(ang).toFloat() * (ringR + strokeW * 0.8f)
                val oy = cy + sin(ang).toFloat() * (ringR + strokeW * 0.8f)
                c.drawLine(ix, iy, ox, oy, tick)
                t += 3_600_000L
            }

            // elapsed arc
            val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = graphC
                style = Paint.Style.STROKE
                strokeWidth = strokeW
                strokeCap = Paint.Cap.ROUND
            }
            c.drawArc(ring, -90f, frac * 360f, false, arc)

            // now-dot at the arc's leading edge
            val nowAng = Math.toRadians((frac * 360f - 90f).toDouble())
            val dx = cx + cos(nowAng).toFloat() * ringR
            val dy = cy + sin(nowAng).toFloat() * ringR
            c.drawCircle(dx, dy, strokeW * 0.85f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = graphC })
            c.drawCircle(dx, dy, strokeW * 0.45f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgC })
        }

        // ---- center readout ----
        val height = TideMath.heightAt(events, now)
        val rising = TideMath.isRising(events, now)
        val pBig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textC; textAlign = Paint.Align.CENTER
            isFakeBoldText = true; textSize = side * 0.16f * fs
        }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subC; textAlign = Paint.Align.CENTER; textSize = side * 0.062f * fs
        }
        val arrow = if (rising) "▲" else "▼"
        val hTxt = height?.let {
            if (units == "ft") "%.1f".format(it * unit) else "%.2f".format(it * unit)
        } ?: "—"
        c.drawText("$arrow $hTxt ${if (units == "ft") "ft" else "m"}",
            cx, cy - side * 0.01f, pBig)
        if (next != null) {
            val cd = TideMath.formatCountdown(TideMath.countdownTo(next, now))
            val nt = "${if (next.type == TideType.HIGH) "High" else "Low"} " +
                Instant.ofEpochMilli(next.epochMillis).atZone(offset).format(hourFmt) +
                " · $cd"
            c.drawText(nt, cx, cy + side * 0.11f, pSub)
        }
        // location under everything, dim
        val pLoc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(textC, 0.5f); textAlign = Paint.Align.CENTER
            textSize = side * 0.05f * fs
        }
        c.drawText(data.locationName.substringBefore(","), cx, cy + side * 0.20f, pLoc)

        // destination label just inside the ring top: where the arc is heading
        if (next != null) {
            val pDest = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = graphC; textAlign = Paint.Align.CENTER
                isFakeBoldText = true; textSize = side * 0.055f * fs
            }
            c.drawText(if (next.type == TideType.HIGH) "HIGH" else "LOW",
                cx, cy - ringR + strokeW * 1.4f, pDest)
        }
        return bmp
    }

    private fun withAlpha(color: Int, a: Float): Int =
        Color.argb((a * 255).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))
}
