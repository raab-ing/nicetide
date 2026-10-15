package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.nicetide.tides.data.Quake
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.ui.CelestialIcons
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Stat-tile renderer — one canvas pass for every stat the widget family
 * exposes (moon, sun, wind, temps, waves, swell, cloud, UV, AQI, pressure,
 * conditions, earthquakes). Transparent background like the mini tide tile;
 * the Glance surface carries the themed card.
 *
 * Two layouts by aspect: wide cells get a left text column + right glyph;
 * near-square cells (1x1/2x2) stack label → glyph → value centered.
 */
object StatWidgetBitmap {

    /** per-kind signature accent (ARGB) */
    private val ACCENTS = mapOf(
        "moon" to 0xFFC7D0FF, "sun" to 0xFFFFC86B, "wind" to 0xFF6EE7CE,
        "air" to 0xFFFF9E80, "sea" to 0xFF4FC8E8, "waves" to 0xFF63C7B8,
        "swell" to 0xFF7EA8E8, "cloud" to 0xFFB0BEC5, "uv" to 0xFFFFA726,
        "aqi" to 0xFFA5D6A7, "pressure" to 0xFFB39DDB, "quake" to 0xFFFF7043,
        "conditions" to 0xFF4FC3F7,
    )

    private fun fmtTemp(c: Double, units: String, tempUnit: String) =
        com.nicetide.tides.ui.Format.temp(c, units, tempUnit)
    private fun fmtSpeed(kmh: Double, units: String, windUnit: String) =
        com.nicetide.tides.ui.Format.windSpeed(kmh, units, windUnit)
    /** Wave/swell heights follow the height pref (ft/m) — they're vertical
     *  measurements, not horizontal distance. */
    private fun fmtDist(m: Double, units: String) = if (units == "ft")
        String.format(Locale.US, "%.1f ft", m * 3.28084)
        else String.format(Locale.US, "%.1f m", m)

    private fun compass(deg: Double?): String {
        if (deg == null) return "—"
        val dirs = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        return dirs[((deg / 22.5) + 0.5).toInt() and 15]
    }

    private fun withAlpha(color: Int, a: Float) = android.graphics.Color.argb(
        (android.graphics.Color.alpha(color) * a).toInt().coerceIn(0, 255),
        android.graphics.Color.red(color),
        android.graphics.Color.green(color),
        android.graphics.Color.blue(color))

    fun render(
        kind: String,
        data: TideData,
        weather: WeatherReport?,
        quake: Quake?,
        widthPx: Int, heightPx: Int,
        units: String, timeFormat: String, offset: ZoneId,
        windUnit: String = "auto", tempUnit: String = "auto",
        distUnit: String = "auto", pressureUnit: String = "auto",
        config: WidgetConfig,
        now: Long = System.currentTimeMillis(),
        stale: Boolean = false,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(1),
            heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (widthPx <= 0 || heightPx <= 0) return bmp

        val W = widthPx.toFloat(); val H = heightPx.toFloat()
        val textC = config.resolvedText.toInt()
        val fs = config.fontScale
        val accent = ACCENTS[kind]?.toInt() ?: config.resolvedGraph.toInt()
        val subC = if (stale) TideTokens.WARNING.toInt()
            else withAlpha(textC, 0.72f)
        val hourFmt = DateTimeFormatter.ofPattern(
            if (timeFormat == "24") "HH:mm" else "h:mm a", Locale.US)
        fun hr(millis: Long) =
            Instant.ofEpochMilli(millis).atZone(offset).format(hourFmt)

        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = px * fs; this.color = color
                isFakeBoldText = bold; textAlign = align
            }

        // ---------- compose content per kind ----------
        val label: String
        var value = "—"
        var sub = ""
        var sub2 = ""
        val day = data.days.firstOrNull {
            it.date == java.time.LocalDate.now(offset).toString()
        } ?: data.days.firstOrNull()

        when (kind) {
            "moon" -> {
                label = "MOON"
                val illum = day?.moonIllumination
                value = illum?.let {
                    "${Math.round(it * if (it <= 1.0) 100 else 1)}%"
                } ?: "—"
                sub = day?.moonPhase?.displayName ?: "Phase unknown"
                day?.moonAgeDays?.let { sub += " · Day $it" }
                if (day?.moonrise != null || day?.moonset != null)
                    sub2 = listOfNotNull(
                        day.moonrise?.let { "Rise ${hr(it)}" },
                        day.moonset?.let { "Set ${hr(it)}" })
                        .joinToString("  ")
            }
            "sun" -> {
                label = "SUN"
                val len = if (day?.sunrise != null && day.sunset != null) {
                    val mins = (day.sunset - day.sunrise) / 60_000
                    "${mins / 60}h ${mins % 60}m"
                } else "—"
                value = len
                sub = listOfNotNull(
                    day?.sunrise?.let { "Rise ${hr(it)}" },
                    day?.sunset?.let { "Set ${hr(it)}" })
                    .joinToString("   ").ifEmpty { "Polar window" }
            }
            "wind" -> {
                label = "WIND"
                value = weather?.windKmh?.let { fmtSpeed(it, units, windUnit) } ?: "—"
                sub = listOfNotNull(
                    weather?.windDirDeg?.let { compass(it) },
                    weather?.gustKmh?.let { "gusts ${fmtSpeed(it, units, windUnit)}" })
                    .joinToString(" · ")
            }
            "air" -> {
                label = "AIR TEMP"
                value = weather?.airTempC?.let { fmtTemp(it, units, tempUnit) } ?: "—"
                sub = listOfNotNull(
                    weather?.feelsLikeC?.let { "feels ${fmtTemp(it, units, tempUnit)}" },
                    weather?.humidityPct?.let { "$it% humidity" })
                    .joinToString(" · ")
            }
            "sea" -> {
                label = "SEA TEMP"
                value = weather?.waterTempC?.let { fmtTemp(it, units, tempUnit) } ?: "—"
                sub = weather?.waveHeightM?.let {
                    "waves ${fmtDist(it, units)}" } ?: ""
            }
            "waves" -> {
                label = "WAVES"
                value = weather?.waveHeightM?.let { fmtDist(it, units) } ?: "—"
                sub = listOfNotNull(
                    weather?.waveDirDeg?.let { compass(it) },
                    weather?.wavePeriodS?.let { "${Math.round(it)}s" })
                    .joinToString(" · ")
            }
            "swell" -> {
                label = "SWELL"
                value = weather?.swellHeightM?.let { fmtDist(it, units) } ?: "—"
                sub = weather?.swellDirDeg?.let { "from ${compass(it)}" } ?: ""
            }
            "cloud" -> {
                label = "CLOUDS"
                value = weather?.cloudCover?.let { "$it%" } ?: "—"
                sub = weather?.cloudCover?.let {
                    when {
                        it < 15 -> "Clear sky"; it < 40 -> "Mostly clear"
                        it < 70 -> "Broken"; it < 90 -> "Mostly cloudy"
                        else -> "Overcast"
                    }
                } ?: ""
            }
            "uv" -> {
                label = "UV INDEX"
                value = weather?.uvIndex?.let {
                    if (it < 10) String.format(Locale.US, "%.0f", it)
                    else "11" } ?: "—"
                sub = weather?.uvIndex?.let {
                    when {
                        it < 3 -> "Low"; it < 6 -> "Moderate"; it < 8 -> "High"
                        it < 11 -> "Very high"; else -> "Extreme"
                    }
                } ?: ""
            }
            "aqi" -> {
                label = "AIR QUALITY"
                value = weather?.usAqi?.let { "${Math.round(it)}" } ?: "—"
                sub = weather?.usAqi?.let {
                    when {
                        it <= 50 -> "Good"; it <= 100 -> "Moderate"
                        it <= 150 -> "Unhealthy (sensitive)"
                        it <= 200 -> "Unhealthy"
                        it <= 300 -> "Very unhealthy"; else -> "Hazardous"
                    }
                } ?: ""
                weather?.pm25UgM3?.let {
                    sub2 = "PM2.5 ${Math.round(it)} µg/m³" }
            }
            "pressure" -> {
                label = "PRESSURE"
                value = weather?.pressureMsl?.let {
                    com.nicetide.tides.ui.Format.pressure(
                        it, units, pressureUnit) } ?: "—"
                sub = "Sea level"
            }
            "conditions" -> {
                label = "CONDITIONS"
                val period = data.weather.minByOrNull {
                    kotlin.math.abs(it.startMillis - now) }
                value = weather?.airTempC?.let { fmtTemp(it, units, tempUnit) }
                    ?: period?.summary ?: "—"
                sub = if (weather?.airTempC != null)
                    period?.summary ?: "Fair"
                else ""
            }
            "quake" -> {
                label = "EARTHQUAKES"
                if (quake != null) {
                    value = String.format(Locale.US, "M%.1f", quake.mag)
                    sub = quake.place
                    val hrs = (now - quake.timeMillis) / 3_600_000
                    sub2 = (if (hrs < 1) "just now"
                        else if (hrs < 24) "${hrs}h ago"
                        else "${hrs / 24}d ago") + " · " +
                        String.format(Locale.US, "%.0f km deep",
                            quake.depthKm)
                } else {
                    value = "Quiet"
                    sub = "No M4+ within " +
                        com.nicetide.tides.ui.Format.distance(800.0, units, distUnit)
                    sub2 = "past 7 days"
                }
            }
            else -> { label = "STAT"; }
        }

        // ---------- layout ----------
        val pad = H * 0.09f
        val labelPx = (H * 0.11f * fs).coerceAtLeast(10f)
        val pLabel = paint(labelPx, subC, bold = true)
        val squareMode = W < H * 1.55f

        val hasGlyph = kind in setOf("moon", "sun", "wind", "sea", "air",
            "waves", "swell", "cloud", "uv", "aqi", "pressure", "quake",
            "conditions")
        val showSub2 = sub2.isNotEmpty() && H >= 300f

        if (squareMode) {
            // label top-left · glyph centered in the free zone · value+subs
            // pinned to the bottom edge — no overlap at any cell shape
            c.drawText(label, pad, pad + labelPx * 0.9f, pLabel)
            val valuePx = (H * (if (showSub2) 0.19f else 0.24f))
            val pVal = paint(fitPx(valuePx, value, W - pad * 2), textC,
                bold = true, align = Paint.Align.CENTER)
            var subPx = (H * 0.105f * fs).coerceAtLeast(10f)
            subPx = fitPx(subPx, if (showSub2 && sub2.length > sub.length) sub2
                else sub, W - pad * 2)
            val vy = H - pad - (subPx * (if (sub.isNotEmpty()) 1.15f else 0f)) -
                (if (showSub2) subPx * 1.15f else 0f)
            val zoneTop = pad + labelPx * 1.2f
            val zoneBot = vy - valuePx * 0.95f
            val glyphR = min(H * (if (showSub2) 0.19f else 0.23f),
                (zoneBot - zoneTop) / 3f)
            val gcx = W / 2f
            val gcy = (zoneTop + zoneBot) / 2f
            if (hasGlyph) drawGlyph(c, kind, gcx, gcy, glyphR, accent,
                textC, day?.moonIllumination, day?.moonPhase,
                weather?.windDirDeg)
            c.drawText(value, W / 2f, vy, pVal)
            if (sub.isNotEmpty())
                c.drawText(sub, W / 2f, vy + subPx * 1.15f,
                    paint(subPx, subC, align = Paint.Align.CENTER))
            if (showSub2)
                c.drawText(sub2, W / 2f, vy + subPx * 2.3f,
                    paint(subPx * 0.92f, subC, align = Paint.Align.CENTER))
        } else {
            // label top-left · value + subs left column · glyph right
            c.drawText(label, pad, pad + labelPx * 0.9f, pLabel)
            val glyphR = H * 0.24f
            val gcx = W - pad - glyphR
            val gcy = pad + labelPx * 0.9f + (H - pad - labelPx) / 2f
            if (hasGlyph) drawGlyph(c, kind, gcx, gcy, glyphR, accent,
                textC, day?.moonIllumination, day?.moonPhase,
                weather?.windDirDeg)
            val availW = gcx - glyphR - pad * 1.6f
            var valuePx = min(H * 0.30f, availW * 0.55f / maxOf(1f,
                value.length * 0.55f))
            valuePx = fitPx(valuePx.coerceIn(H * 0.16f, H * 0.34f), value,
                availW)
            val pVal = paint(valuePx, textC, bold = true)
            var subPx = (H * 0.13f * fs).coerceAtLeast(10f)
            subPx = fitPx(subPx, if (showSub2 && sub2.length > sub.length) sub2
                else sub, availW)
            val vy = pad + labelPx + valuePx * 1.05f
            c.drawText(value, pad, vy, pVal)
            if (sub.isNotEmpty())
                c.drawText(sub, pad, vy + subPx * 1.2f,
                    paint(subPx, subC))
            if (showSub2)
                c.drawText(sub2, pad, vy + subPx * 2.4f,
                    paint(subPx * 0.92f, subC))
        }
        return bmp
    }

    /** Shrink a text size until [s] fits [maxW] at that paint size. */
    private fun fitPx(px: Float, s: String, maxW: Float): Float {
        if (s.isEmpty()) return px
        val probe = Paint(Paint.ANTI_ALIAS_FLAG)
        var p = px
        probe.textSize = p
        while (p > 9f && probe.measureText(s) > maxW) {
            p *= 0.9f; probe.textSize = p
        }
        return p
    }

    // ---------- glyphs ----------

    private fun drawGlyph(
        c: Canvas, kind: String, cx: Float, cy: Float, r: Float,
        accent: Int, textC: Int,
        illumination: Double?, phase: com.nicetide.tides.data.MoonPhase?,
        windDirDeg: Double?,
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent; style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent; style = Paint.Style.STROKE
            strokeWidth = r * 0.12f; strokeCap = Paint.Cap.ROUND
        }
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accent, 0.16f); style = Paint.Style.FILL
        }

        when (kind) {
            "moon" -> {
                c.drawCircle(cx, cy, r * 1.5f, halo)
                CelestialIcons.drawMoon(c, cx, cy, r, phase, illumination,
                    litColor = accent,
                    darkColor = withAlpha(textC, 0.14f))
            }
            "sun" -> {
                c.drawCircle(cx, cy, r * 1.5f, halo)
                // semi-sun cresting a horizon baseline — the app's modern mark
                val horizon = cy + r * 0.62f
                val rect = RectF(cx - r, cy - r, cx + r, cy + r)
                c.save(); c.clipRect(cx - r * 1.6f, cy - r * 1.6f,
                    cx + r * 1.6f, horizon)
                c.drawCircle(cx, cy + r * 0.12f, r * 0.72f, fill)
                c.restore()
                for (i in -1..1) {
                    val a = -PI / 2 + i * PI / 4
                    c.drawLine(
                        cx + cos(a).toFloat() * r * 1.02f,
                        cy + r * 0.12f + sin(a).toFloat() * r * 1.02f,
                        cx + cos(a).toFloat() * r * 1.30f,
                        cy + r * 0.12f + sin(a).toFloat() * r * 1.30f, stroke)
                }
                val hz = Paint(stroke).apply { strokeWidth = r * 0.10f }
                c.drawLine(cx - r * 1.45f, horizon, cx + r * 1.45f, horizon, hz)
            }
            "wind" -> {
                // compass ring + needle pointing where the wind blows TO
                val ring = Paint(stroke).apply {
                    strokeWidth = r * 0.09f; color = withAlpha(accent, 0.85f) }
                c.drawCircle(cx, cy, r * 1.05f, ring)
                // N tick
                c.drawLine(cx, cy - r * 1.05f, cx, cy - r * 0.88f, stroke)
                val deg = windDirDeg ?: 0.0
                val a = Math.toRadians(deg + 180.0)
                val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
                // needle — arrow tip + tail
                val arrow = Path().apply {
                    moveTo(cx + dx * r * 0.95f, cy + dy * r * 0.95f)
                    lineTo(cx + dx * r * 0.18f - dy * r * 0.24f,
                        cy + dy * r * 0.18f + dx * r * 0.24f)
                    lineTo(cx - dx * r * 0.55f, cy - dy * r * 0.55f)
                    lineTo(cx + dx * r * 0.18f + dy * r * 0.24f,
                        cy + dy * r * 0.18f - dx * r * 0.24f)
                    close()
                }
                c.drawPath(arrow, fill)
            }
            "sea" -> {
                // droplet over a wave line
                val drop = Path().apply {
                    moveTo(cx, cy - r * 0.85f)
                    cubicTo(cx + r * 0.62f, cy - r * 0.05f,
                        cx + r * 0.55f, cy + r * 0.28f,
                        cx, cy + r * 0.28f)
                    cubicTo(cx - r * 0.55f, cy + r * 0.28f,
                        cx - r * 0.62f, cy - r * 0.05f,
                        cx, cy - r * 0.85f)
                    close()
                }
                c.drawPath(drop, fill)
                c.drawCircle(cx, cy, r * 1.5f, halo)
                c.drawArc(RectF(cx - r * 1.1f, cy + r * 0.5f,
                    cx + r * 1.1f, cy + r * 0.9f), 0f, 180f, false, stroke)
            }
            "air" -> {
                // thermometer: bulb + stem + tick
                c.drawCircle(cx, cy + r * 0.55f, r * 0.42f, fill)
                val stem = Paint(stroke).apply { strokeWidth = r * 0.30f }
                c.drawLine(cx, cy + r * 0.55f, cx, cy - r * 0.75f, stem)
                val tick = Paint(stroke).apply { strokeWidth = r * 0.09f }
                c.drawLine(cx + r * 0.28f, cy - r * 0.45f,
                    cx + r * 0.55f, cy - r * 0.45f, tick)
                c.drawLine(cx + r * 0.28f, cy - r * 0.05f,
                    cx + r * 0.55f, cy - r * 0.05f, tick)
            }
            "waves", "swell" -> {
                // stacked arcs — swell draws fewer, longer crests
                val rows = if (kind == "swell") 2 else 3
                val w = if (kind == "swell") r * 1.15f else r * 0.62f
                for (i in 0 until rows) {
                    val y = cy - r * 0.55f + i * r * 0.5f
                    val n = if (kind == "swell") 1 else 2
                    for (j in 0 until n) {
                        val x0 = cx - w * n + j * w * 2 + w * 0.1f
                        c.drawArc(RectF(x0, y - r * 0.22f, x0 + w, y + r * 0.22f),
                            180f, 180f, false, stroke)
                    }
                }
            }
            "cloud" -> {
                val puff = Path().apply {
                    moveTo(cx - r * 0.95f, cy + r * 0.45f)
                    lineTo(cx + r * 0.95f, cy + r * 0.45f)
                }
                c.drawPath(puff, Paint(stroke).apply { strokeWidth = r * 0.14f })
                c.drawArc(RectF(cx - r * 0.9f, cy - r * 0.5f, cx - r * 0.05f,
                    cy + r * 0.45f), 90f, 180f, false, stroke)
                c.drawArc(RectF(cx - r * 0.45f, cy - r * 0.85f, cx + r * 0.55f,
                    cy + r * 0.45f), 180f, 180f, false, stroke)
                c.drawArc(RectF(cx + r * 0.15f, cy - r * 0.4f, cx + r * 0.95f,
                    cy + r * 0.45f), 270f, 90f, false, stroke)
            }
            "uv" -> {
                CelestialIcons.drawSun(c, cx, cy, r * 0.66f, accent, null)
                c.drawCircle(cx, cy, r * 1.35f,
                    Paint(stroke).apply { strokeWidth = r * 0.07f })
            }
            "aqi" -> {
                // three rounded bars — a tiny air gauge
                for (i in 0 until 3) {
                    val x0 = cx - r * 0.85f + i * r * 0.62f
                    val h = r * (0.5f + i * 0.3f)
                    c.drawRoundRect(RectF(x0, cy + r * 0.7f - h,
                        x0 + r * 0.38f, cy + r * 0.7f),
                        r * 0.15f, r * 0.15f, fill)
                }
            }
            "pressure" -> {
                // gauge arc + needle at ~2 o'clock
                c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r),
                    150f, 240f, false, stroke)
                val a = Math.toRadians(-30.0)
                c.drawLine(cx, cy,
                    cx + cos(a).toFloat() * r * 0.8f,
                    cy + sin(a).toFloat() * r * 0.8f,
                    Paint(stroke).apply { strokeWidth = r * 0.10f })
                c.drawCircle(cx, cy, r * 0.14f, fill)
            }
            "quake" -> {
                // zigzag crack across a faint ring
                c.drawCircle(cx, cy, r * 1.05f,
                    Paint(stroke).apply {
                        strokeWidth = r * 0.08f
                        color = withAlpha(accent, 0.5f) })
                val crack = Path().apply {
                    moveTo(cx - r * 0.9f, cy - r * 0.25f)
                    lineTo(cx - r * 0.35f, cy + r * 0.05f)
                    lineTo(cx - r * 0.15f, cy - r * 0.35f)
                    lineTo(cx + r * 0.15f, cy + r * 0.35f)
                    lineTo(cx + r * 0.4f, cy - r * 0.05f)
                    lineTo(cx + r * 0.9f, cy + r * 0.2f)
                }
                c.drawPath(crack, Paint(stroke).apply {
                    strokeWidth = r * 0.13f })
            }
            "conditions" -> {
                // sun peeking over a small cloud
                CelestialIcons.drawSun(c, cx - r * 0.3f, cy - r * 0.3f,
                    r * 0.5f, accent, null)
                val puff = Paint(fill).apply { color = withAlpha(textC, 0.75f) }
                c.drawRoundRect(RectF(cx - r * 0.35f, cy + r * 0.05f,
                    cx + r * 0.95f, cy + r * 0.55f), r * 0.25f, r * 0.25f, puff)
                c.drawCircle(cx + r * 0.1f, cy + r * 0.08f, r * 0.3f, puff)
            }
        }
    }
}
