package com.nicetide.tides.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.content.FileProvider
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.theme.TideTokens
import com.nicetide.tides.widget.TideChartBitmap
import com.nicetide.tides.widget.WidgetConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One-tap share cards — a self-contained PNG of the location's tide story
 * (curve, next extrema, sun/moon, provenance) rendered by the same bitmap
 * pipeline the home-screen widgets use, then handed to the share sheet.
 *
 * Tide-less locations get an honest card: no curve, no fabricated heights —
 * just the sun/moon day and weather.
 */
object ShareCard {

    private const val W = 1080
    private const val H = 1220
    private const val PAD = 56f

    fun render(
        data: TideData,
        units: String,
        timeFormat: String,
        offset: ZoneId,
        now: Long = System.currentTimeMillis(),
    ): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val hourFmt = DateTimeFormatter.ofPattern(
            if (timeFormat == "24") "HH:mm" else "h:mm a", Locale.US)
        fun hr(ms: Long) = Instant.ofEpochMilli(ms).atZone(offset).format(hourFmt)

        // ---- background: deep-ocean gradient, subtle horizon glow ----
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, H.toFloat(),
                0xFF0A1E2E.toInt(), 0xFF04121E.toInt(), Shader.TileMode.CLAMP)
        })

        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = px; this.color = color
                isFakeBoldText = bold; textAlign = align
            }
        val textC = 0xFFE8F2FA.toInt()
        val dimC = 0xFF9FB4C4.toInt()
        val accent = TideTokens.PRIMARY.toInt()

        // ---- brand + provenance ----
        c.drawText("NICETIDE", PAD, PAD + 20f,
            paint(26f, dimC, bold = true))
        c.drawText("Station-local times", W - PAD, PAD + 20f,
            paint(24f, dimC, align = Paint.Align.RIGHT))

        // ---- location ----
        var y = PAD + 96f
        val nameP = paint(58f, textC, bold = true)
        c.drawText(data.locationName.substringBefore(","),
            PAD, y, nameP)
        y += 40f
        val region = data.locationName.substringAfter(",", "").trim()
        val dateStr = Instant.ofEpochMilli(now).atZone(offset)
            .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
        c.drawText(listOf(region, dateStr).filter { it.isNotEmpty() }
            .joinToString("  ·  "), PAD, y, paint(30f, dimC))
        y += 44f

        if (data.hasTides) {
            // ---- tide curve (48h window via the widget pipeline) ----
            val chartH = 430
            val chartBmp = TideChartBitmap.render(
                data = data,
                fromMillis = now - 5 * 3600_000L,
                toMillis = now + 43 * 3600_000L,
                widthPx = (W - 2 * PAD).toInt(),
                heightPx = chartH,
                units = units,
                timeFormat = timeFormat,
                offset = offset,
                config = WidgetConfig.DEFAULT.copy(fontScale = 1.15f),
            )
            c.drawBitmap(chartBmp, PAD, y, null)
            y += chartH + 34f

            // ---- next extrema chips ----
            data.allEvents.filter { it.epochMillis > now }
                .sortedBy { it.epochMillis }.take(3).forEach { e ->
                    val label = (if (e.type == TideType.HIGH) "High "
                        else "Low ") + hr(e.epochMillis) +
                        " · " + Format.heightWithUnit(e.heightMeters, units)
                    val chipP = paint(30f, textC, bold = true)
                    val tw = chipP.measureText(label) + 56f
                    val chipH = 60f
                    c.drawRoundRect(
                        RectF(PAD, y - chipH + 14f, PAD + tw, y + 14f),
                        chipH / 2f, chipH / 2f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = (accent and 0x00FFFFFF) or 0x33000000
                        })
                    c.drawText(label, PAD + 28f, y, chipP)
                    y += 78f
                }
            // current height + trend
            TideMath.heightAt(data.allEvents, now)?.let { h ->
                c.drawText(
                    "Now ${Format.heightWithUnit(h, units)}  " +
                        if (TideMath.isRising(data.allEvents, now))
                            "rising" else "falling",
                    PAD, y + 16f, paint(30f, accent, bold = true))
            }
        } else {
            // ---- tide-less place: honest empty tide area + astro ----
            val boxTop = y
            c.drawRoundRect(RectF(PAD, boxTop, W - PAD, boxTop + 200f),
                28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x14FFFFFF })
            c.drawText("No tide coverage", W / 2f, boxTop + 92f,
                paint(38f, dimC, bold = true, align = Paint.Align.CENTER))
            c.drawText("weather · astronomy · forecasts still live",
                W / 2f, boxTop + 148f,
                paint(28f, dimC, align = Paint.Align.CENTER))
            y += 236f
        }

        // ---- sun & moon strip (synthesized or scraped — real data only) ----
        val today = data.days.firstOrNull {
            it.sunrise != null && it.sunrise > now - 14 * 3600_000L ||
                it.sunset != null && it.sunset > now
        } ?: data.days.firstOrNull()
        val astro = buildList {
            today?.sunrise?.let { add("☀ " + hr(it)) }
            today?.sunset?.let { add("☾ " + hr(it)) }
            today?.moonPhase?.let { p ->
                add(p.displayName + (today.moonIllumination?.let {
                    " · ${(it * 100).roundToInt()}%" } ?: ""))
            }
            data.weather.firstOrNull { it.windSpeedKmh != null }
                ?.let { p -> add(Format.windSpeed(p.windSpeedKmh!!, units, "auto")) }
        }
        if (astro.isNotEmpty()) {
            c.drawText(astro.joinToString("    "), PAD, H - 118f,
                paint(30f, dimC))
        }

        // ---- footer: provenance, always ----
        c.drawText("Source: ${data.source}", PAD, H - 56f,
            paint(26f, dimC))
        c.drawText("nicetide", W - PAD, H - 56f,
            paint(26f, dimC, align = Paint.Align.RIGHT))

        return bmp
    }

    /** Renders, writes to the shared cache dir, returns the share intent. */
    suspend fun shareIntent(
        context: Context, data: TideData,
        units: String, timeFormat: String, offset: ZoneId,
    ): Intent = withContext(Dispatchers.Default) {
        val bmp = render(data, units, timeFormat, offset)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val f = File(dir, "nicetide_${data.locationSlug}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.sharefile", f)
        Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Tides at ${data.locationName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
