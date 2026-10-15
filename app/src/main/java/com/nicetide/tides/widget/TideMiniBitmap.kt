package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min

/**
 * Minimal-tier renderer — the smallest family member. Just the live height,
 * the tide's direction, and the next event; the bitmap is transparent so the
 * Glance surface shows the themed (possibly translucent) background.
 *
 * Layout adapts to height: roomy cells get a location line on top, tiny cells
 * drop straight to the number so a 1x1 widget still reads.
 */
object TideMiniBitmap {

    fun render(
        data: TideData,
        widthPx: Int,
        heightPx: Int,
        units: String,
        timeFormat: String,
        offset: ZoneId,
        config: WidgetConfig,
        now: Long = System.currentTimeMillis(),
        stale: Boolean = false,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(
            widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val events = data.allEvents
        if (events.isEmpty() || widthPx <= 0 || heightPx <= 0) {
            if (!data.hasTides && widthPx > 0 && heightPx > 0)
                drawNoTideLabel(c, widthPx.toFloat(), heightPx.toFloat(),
                    config.resolvedText.toInt())
            return bmp
        }

        val W = widthPx.toFloat()
        val H = heightPx.toFloat()
        val textC = config.resolvedText.toInt()
        val graphC = config.resolvedGraph.toInt()
        val fs = config.fontScale
        val subC = if (stale) TideTokens.WARNING.toInt()
            else withAlpha(textC, 0.72f)

        val height = TideMath.heightAt(events, now)
        val next = TideMath.nextEvent(events, now)
        val rising = TideMath.isRising(events, now)
        val hourFmt = if (timeFormat == "24")
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h:mm a", Locale.US)

        // layout budget — three optional bands share the height
        val pad = H * 0.10f
        val showName = H >= 150f && W >= 420f
        val showCountdown = W >= 560f
        val bodyTop = if (showName) pad + H * 0.17f else pad

        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = px * fs; this.color = color
                isFakeBoldText = bold; textAlign = align
            }

        // ---- location (roomy cells only) ----
        if (showName) {
            c.drawText(data.locationName.substringBefore(","),
                pad, pad + H * 0.10f, paint(H * 0.115f, subC))
        }

        // ---- hero: big height + direction mark ----
        // heightAt is meters — convert before stamping the ft/m suffix
        val num = height?.let {
            val v = if (units == "ft") it * 3.28084 else it
            String.format(Locale.US, if (units == "ft") "%.1f" else "%.2f", v)
        } ?: "—"
        val bigPx = (min(H * 0.42f, W * 0.17f)).coerceAtLeast(H * 0.2f)
        val pBig = paint(bigPx, textC, bold = true)
        val numW = pBig.measureText(num)
        val baseline = bodyTop + bigPx * 0.78f
        c.drawText(num, pad, baseline, pBig)

        var tx = pad + numW
        val pUnit = paint(bigPx * 0.42f, subC)
        val unitTxt = if (units == "ft") " ft" else " m"
        c.drawText(unitTxt, tx, baseline, pUnit)
        tx += pUnit.measureText(unitTxt)

        // direction triangle — the app's rising/falling glyph, drawn not typed
        val tw = bigPx * 0.24f; val th = bigPx * 0.21f
        val cy = baseline - bigPx * 0.30f
        val tri = Path()
        val triX = tx + bigPx * 0.16f
        if (rising) {
            tri.moveTo(triX, cy + th / 2f)
            tri.lineTo(triX + tw, cy + th / 2f)
            tri.lineTo(triX + tw / 2f, cy - th / 2f)
        } else {
            tri.moveTo(triX, cy - th / 2f)
            tri.lineTo(triX + tw, cy - th / 2f)
            tri.lineTo(triX + tw / 2f, cy + th / 2f)
        }
        tri.close()
        c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = graphC })

        // ---- next event line ----
        if (next != null) {
            val kind = if (next.type == TideType.HIGH) "High" else "Low"
            val t = Instant.ofEpochMilli(next.epochMillis).atZone(offset)
                .format(hourFmt)
            val nextTxt = if (showCountdown)
                "$kind $t · in ${TideMath.formatCountdown(TideMath.countdownTo(next, now))}"
            else "$kind $t"
            val pNext = paint((H * 0.13f).coerceAtLeast(10f * fs * 2f), subC)
            val ny = min(baseline + pNext.textSize * 1.15f, H - pad * 0.4f)
            // when the hero row is short the next line hugs the number,
            // otherwise it lands on the widget's bottom edge
            val base = if (showName || H < 120f) ny else H - pad * 0.55f
            c.drawText(nextTxt, pad, base, pNext)
        }
        return bmp
    }

    private fun withAlpha(color: Int, a: Float): Int {
        val alpha = (android.graphics.Color.alpha(color) * a).toInt()
            .coerceIn(0, 255)
        return android.graphics.Color.argb(alpha,
            android.graphics.Color.red(color),
            android.graphics.Color.green(color),
            android.graphics.Color.blue(color))
    }
}
