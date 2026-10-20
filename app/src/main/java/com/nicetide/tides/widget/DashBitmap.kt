package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.nicetide.tides.data.Quake
import com.nicetide.tides.data.RocketLaunch
import com.nicetide.tides.data.SpaceWeather
import com.nicetide.tides.data.Storm
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideType
import com.nicetide.tides.data.NoaaCoOps
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.theme.TideTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared renderer for the dashboard widget family. One engine, many
 * templates: each template contributes an ordered list of stat cells
 * (drawn from the same [cellValue] source the custom dashboard uses)
 * plus optional sections — sparklines, event rows, hour strips,
 * compass dials, moon strips. Fixed templates are presets; the custom
 * dashboard is the same engine driven by the user's field selection.
 */
object DashBitmap {

    /** Optional data a template may need beyond tides+weather. */
    class Extra(
        val quakes: List<Quake> = emptyList(),
        val storms: List<Storm> = emptyList(),
        val launches: List<RocketLaunch> = emptyList(),
        val swx: SpaceWeather? = null,
    )

    /** Everything a renderer needs, resolved once by the widget. */
    class Ctx(
        val data: TideData,
        val weather: WeatherReport?,
        val extra: Extra,
        val w: Int, val h: Int,
        val units: String, val timeFormat: String, val offset: ZoneId,
        val windUnit: String, val tempUnit: String,
        val distUnit: String, val pressureUnit: String,
        val config: WidgetConfig,
        val now: Long,
        val stale: Boolean,
        /** Bitmap px per widget-dp — 2.6 on device (see DashWidget); the
         *  config preview renders larger bitmaps but passes the ratio of
         *  the emulated tile size so dp-derived bounds stay honest. */
        val scale: Float = 2.6f,
    ) {
        val textC = config.resolvedText.toInt()
        val accentC = config.resolvedGraph.toInt()
        val subC = if (stale) TideTokens.WARNING.toInt() else dim(0.68f)
        val fs = config.fontScale
        val day = data.days.firstOrNull {
            it.date == LocalDate.now(offset).toString()
        } ?: data.days.firstOrNull()
        val events = data.allEvents
        val heightNow = TideMath.heightAt(events, now)
        val next = TideMath.nextEvent(events, now)
        val rising = TideMath.isRising(events, now)
        val hourFmt = DateTimeFormatter.ofPattern(
            if (timeFormat == "24") "HH:mm" else "h:mm a", Locale.US)
        fun hr(millis: Long) =
            Instant.ofEpochMilli(millis).atZone(offset).format(hourFmt)
        fun dim(a: Float) = withAlpha(textC, a)
        fun temp(c: Double?) = c?.let { Format.temp(it, units, tempUnit) }
        fun speed(kmh: Double?) = kmh?.let { Format.windSpeed(it, units, windUnit) }
        fun distM(m: Double?) = m?.let { Format.height(it, units) +
            if (units == "ft") " ft" else " m" }
    }

    data class Cell(val label: String, val value: String,
                    val sub: String = "", val accent: Boolean = false)

    private fun compass(deg: Double?) = deg?.let { Format.compass16(it) }

    // ==================================================================
    // Field catalogue — single source for fixed templates AND the
    // custom dashboard's user-picked fields. Never returns a fake
    // value: unknown data renders "—".
    // ==================================================================
    fun cellValue(kind: String, x: Ctx): Cell {
        val w = x.weather
        return when (kind) {
            "air" -> Cell("AIR", x.temp(w?.airTempC) ?: "—",
                w?.feelsLikeC?.let { "feels ${x.temp(it)}" } ?: "")
            "feels" -> Cell("FEELS LIKE", x.temp(w?.feelsLikeC) ?: "—")
            "sea" -> Cell("SEA", x.temp(w?.waterTempC) ?: "—")
            "wind" -> Cell("WIND", x.speed(w?.windKmh) ?: "—",
                listOfNotNull(compass(w?.windDirDeg),
                    w?.gustKmh?.let { "gusts ${x.speed(it)}" })
                    .joinToString(" · "))
            "gust" -> Cell("GUSTS", x.speed(w?.gustKmh) ?: "—")
            "waves" -> Cell("WAVES", x.distM(w?.waveHeightM) ?: "—",
                listOfNotNull(compass(w?.waveDirDeg),
                    w?.wavePeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "))
            "swell" -> Cell("SWELL", x.distM(w?.swellHeightM) ?: "—",
                listOfNotNull(compass(w?.swellDirDeg),
                    w?.swellPeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "))
            "windwave" -> Cell("WIND WAVES", x.distM(w?.windWaveHeightM) ?: "—",
                listOfNotNull(compass(w?.windWaveDirDeg),
                    w?.windWavePeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "))
            "tide" -> Cell("TIDE", x.heightNow?.let { x.distM(it) } ?: "—",
                if (x.rising) "Rising" else "Falling", accent = true)
            "nexttide" -> Cell("NEXT", x.next?.let {
                (if (it.type == TideType.HIGH) "High" else "Low") +
                    " ${x.hr(it.epochMillis)}" } ?: "—",
                x.next?.let { "in ${
                    TideMath.formatCountdown(TideMath.countdownTo(it, x.now))}" }
                    ?: "")
            "cloud" -> Cell("CLOUD", w?.cloudCover?.let { "$it%" } ?: "—",
                w?.cloudCover?.let {
                    when { it < 15 -> "Clear"; it < 40 -> "Mostly clear"
                        it < 70 -> "Broken"; it < 90 -> "Mostly cloudy"
                        else -> "Overcast" } } ?: "")
            "uv" -> Cell("UV", w?.uvIndex?.let {
                if (it < 10) "${it.roundToInt()}" else "11" } ?: "—",
                w?.uvIndex?.let {
                    when { it < 3 -> "Low"; it < 6 -> "Moderate"
                        it < 8 -> "High"; it < 11 -> "Very high"
                        else -> "Extreme" } } ?: "")
            "aqi" -> Cell("AIR QUALITY", w?.usAqi?.let { "${it.roundToInt()}" }
                ?: "—", w?.usAqi?.let {
                    when { it < 51 -> "Good"; it < 101 -> "Moderate"
                        it < 151 -> "Sensitive"; else -> "Unhealthy" } } ?: "")
            "humidity" -> Cell("HUMIDITY", w?.humidityPct?.let { "$it%" } ?: "—")
            "vis" -> Cell("VISIBILITY", w?.visibilityM?.let {
                Format.visibility(it, x.units, x.distUnit) } ?: "—")
            "pressure" -> Cell("PRESSURE", w?.pressureMsl?.let {
                Format.pressure(it, x.units, x.pressureUnit) } ?: "—")
            "rain" -> Cell("RAIN", w?.precipProbPct?.let { "$it%" } ?: "—",
                w?.precipMm?.let { if (it > 0) "%.1f mm".format(it) else "" } ?: "")
            "sunrise" -> Cell("SUNRISE", x.day?.sunrise?.let { x.hr(it) } ?: "—")
            "sunset" -> Cell("SUNSET", x.day?.sunset?.let { x.hr(it) } ?: "—")
            "moon" -> Cell("MOON", x.day?.moonIllumination?.let {
                "${(it * 100).roundToInt()}%" } ?: "—",
                x.day?.moonPhase?.displayName ?: "")
            "moonrise" -> Cell("MOONRISE", x.day?.moonrise?.let { x.hr(it) } ?: "—")
            "quake" -> Cell("EARTHQUAKES", x.extra.quakes.firstOrNull()?.let {
                "M%.1f".format(it.mag) } ?: "None",
                x.extra.quakes.firstOrNull()?.let {
                    "${qDist(it, x)} · ${ago(it.timeMillis, x.now)}" }
                    ?: "nearby · 7 days")
            "sky" -> Cell("SKY EVENT", x.day?.let { d ->
                com.nicetide.tides.data.SkyEvents.upcoming(
                    LocalDate.parse(d.date), 1).firstOrNull()?.name } ?: "—",
                x.day?.let { d ->
                    com.nicetide.tides.data.SkyEvents.upcoming(
                        LocalDate.parse(d.date), 1).firstOrNull()?.let { e ->
                            e.date.format(DateTimeFormatter.ofPattern(
                                "MMM d", Locale.US)) } } ?: "")
            "launch" -> Cell("NEXT LAUNCH",
                x.extra.launches.firstOrNull()?.name?.substringAfter(" | ")
                    ?: "—",
                x.extra.launches.firstOrNull()?.let {
                    "${it.siteLabel} · ${relUntil(it.netMillis, x.now)}" } ?: "")
            "kp" -> Cell("GEOMAGNETIC", x.extra.swx?.let {
                "Kp %.1f".format(Locale.US, it.kp) } ?: "—",
                x.extra.swx?.gScale ?: "")
            else -> Cell(kind.uppercase(Locale.US), "—")
        }
    }

    private fun qDist(q: Quake, x: Ctx): String {
        val la = x.data.latitude; val lo = x.data.longitude
        return if (la != null && lo != null)
            Format.distance(NoaaCoOps.distanceKm(la, lo, q.lat, q.lon),
                x.units, x.distUnit)
        else "—"
    }

    /** Bitmaps are rendered at 2.6 px per widget-dp (see DashWidget), so a
     *  dp floor converts to px here. Without it, proportional sizing lets
     *  text collapse to ~2 dp on wide-short (4×1) widgets. */
    private fun mkPaint(x: Ctx, px: Float, color: Int, bold: Boolean,
                        align: Paint.Align) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (px * x.fs).coerceAtLeast(5.6f * x.scale)
            this.color = color
            isFakeBoldText = bold; textAlign = align
        }
    private fun ago(millis: Long, now: Long): String {
        val h = (now - millis) / 3600_000
        return when {
            h < 1 -> "<1h ago"; h < 24 -> "${h}h ago"
            else -> "${h / 24}d ago"
        }
    }

    private fun relUntil(millis: Long, now: Long): String {
        val s = (millis - now) / 1000
        return when {
            s < 0 -> "now"
            s < 3600 -> "in ${maxOf(s / 60, 1)}m"
            s < 86_400 -> "in ${s / 3600}h"
            else -> "in ${s / 86_400}d"
        }
    }

    // ==================================================================
    // Template catalogue — id → field list + section flags. The widget
    // provider entries map 1:1 onto these.
    // ==================================================================
    val TEMPLATES: Map<String, List<String>> = linkedMapOf(
        "conditions" to listOf("air", "sea", "wind", "waves", "tide", "nexttide"),
        "today" to listOf("tide", "air", "sea", "wind", "waves", "nexttide"),
        "weather" to listOf("air", "feels", "humidity", "cloud", "uv", "aqi",
            "vis", "pressure", "rain"),
        "marine" to listOf("waves", "swell", "windwave", "wind", "sea",
            "nexttide"),
        "wind" to listOf("wind", "gust", "waves", "tide"),
        "surf" to listOf("waves", "swell", "windwave", "wind", "sea"),
        "rain" to listOf("rain", "air", "cloud", "humidity", "wind"),
        "quake" to listOf("quake"),
        "mooncal" to emptyList(),     // custom section
        "astro" to emptyList(),       // custom section
        "table" to emptyList(),       // event rows
        "countdown" to emptyList(),   // hero countdown + sparkline
        "forecast" to emptyList(),    // hourly strip
        "week" to emptyList(),        // 6-day outlook strip
        "chartvar" to emptyList(),    // variable sparkline
        "events" to emptyList(),      // sky/launch/kp rows
        "env" to emptyList(),         // advisories+storms+quakes+events
        "custom" to emptyList(),      // user fields
    )

    val TEMPLATE_NAMES = linkedMapOf(
        "conditions" to "Coastal Conditions",
        "today" to "Today Dashboard",
        "weather" to "Weather & Atmosphere",
        "marine" to "Marine Conditions",
        "wind" to "Wind Monitor",
        "surf" to "Surf & Swell",
        "rain" to "Rain Outlook",
        "quake" to "Earthquake Monitor",
        "table" to "Tide Table",
        "countdown" to "Tide Countdown",
        "forecast" to "Hourly Forecast",
        "week" to "6-Day Outlook",
        "chartvar" to "Forecast Chart",
        "astro" to "Sun & Moon",
        "mooncal" to "Lunar Calendar",
        "events" to "Celestial Events",
        "env" to "Environmental Activity",
        "custom" to "Custom Dashboard",
    )

    // ==================================================================
    // Render
    // ==================================================================
    fun render(template: String, x: Ctx): Bitmap {
        val W = x.w.toFloat(); val H = x.h.toFloat()
        val bmp = Bitmap.createBitmap(x.w.coerceAtLeast(1),
            x.h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = px * x.fs; this.color = color
                isFakeBoldText = bold; textAlign = align
            }

        // Launchers clip a few dp inside each cell edge (One UI's widget
        // frame) — keep content inside a dp floor, not just proportional
        // padding, or narrow widgets lose their left/right characters
        val pad = maxOf(min(W, H) * 0.055f, 11f * x.scale)
        val bg = config_bg(x.config)
        val rr = RectF(0f, 0f, W, H)
        val radius = min(W, H) * 0.10f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, H,
                shade(bg, 1.12f), shade(bg, 0.86f), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(rr, radius, radius, bgPaint)

        // ---- header: location + freshness ----
        // short widgets (one launcher row) can't afford a big header —
        // keep it to a single line so content gets the space
        val shortAxis = min(W, H) <= 62f * x.scale
        var y = pad
        val locP = paint(min(W, H) * 0.052f, x.dim(0.8f), bold = true)
        val updP = paint(min(W, H) * 0.042f, x.subC)
        c.drawText(x.data.locationName.substringBefore(",").uppercase(Locale.US),
            pad, y + locP.textSize * 0.8f, locP)
        // the label must describe what this widget actually shows —
        // weather-driven templates stamp the weather report's fetch,
        // mixed dashboards the older of the two feeds, tide templates
        // the tide cache
        val weatherDriven = template in setOf("forecast", "week", "chartvar",
            "wind", "surf", "rain", "marine", "weather", "env")
        val updMillis = when {
            weatherDriven -> x.weather?.fetchedAt ?: x.data.fetchedAt
            template == "custom" || template == "conditions" ->
                min(x.data.fetchedAt, x.weather?.fetchedAt ?: x.data.fetchedAt)
            else -> x.data.fetchedAt
        }
        val upd = if (x.stale) "stale" else "updated ${ago(updMillis, x.now)}"
        c.drawText(upd, W - pad, y + updP.textSize * 0.8f,
            paint(updP.textSize, x.subC, align = Paint.Align.RIGHT))
        y += locP.textSize * (if (shortAxis) 1.3f else 1.9f)

        when (template) {
            "countdown" -> renderCountdown(c, x, y, W, H, pad)
            "table" -> renderTable(c, x, y, W, H, pad)
            "forecast" -> renderHourly(c, x, y, W, H, pad)
            "week" -> renderWeek(c, x, y, W, H, pad)
            "chartvar" -> renderVarChart(c, x, y, W, H, pad)
            "astro" -> renderAstro(c, x, y, W, H, pad)
            "mooncal" -> renderMoonCal(c, x, y, W, H, pad)
            "events" -> renderEvents(c, x, y, W, H, pad)
            "env" -> renderEnv(c, x, y, W, H, pad)
            "quake" -> renderQuake(c, x, y, W, H, pad)
            "wind" -> renderWind(c, x, y, W, H, pad)
            else -> {
                val fields = if (template == "custom")
                    x.config.fields.ifEmpty { WidgetConfig.DEFAULT_CUSTOM_FIELDS }
                else TEMPLATES[template] ?: TEMPLATES.getValue("conditions")
                renderCells(c, x, y, W, H, pad, fields.map { cellValue(it, x) })
            }
        }
        return bmp
    }

    private fun config_bg(config: WidgetConfig): Int = config.resolvedBg.toInt()

    private fun shade(color: Int, f: Float): Int =
        ((color ushr 24) shl 24) or
            ((((color shr 16) and 0xFF) * f).toInt().coerceIn(0, 255) shl 16) or
            ((((color shr 8) and 0xFF) * f).toInt().coerceIn(0, 255) shl 8) or
            (((color and 0xFF) * f).toInt().coerceIn(0, 255))

    // ---------- generic stat-cell grid ----------
    private fun renderCells(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
        cells: List<Cell>,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val avail = H - top - pad * 0.6f
        // never more columns than the widget can hold legibly — ~58 dp is
        // the narrowest cell that still fits a value like "Low 18:35"
        val maxCols = ((W - pad * 2) / (58f * x.scale)).toInt().coerceAtLeast(1)
        val cols = when {
            W / (H - top) > 2.2f -> 3
            W > H - top -> if (cells.size <= 2) cells.size else 3
            else -> if (cells.size <= 1) 1 else 2
        }.coerceAtMost(maxCols)
        val labProbe = paint(14f, x.dim(0.55f))
        val vProbe = paint(30f, x.textC)
        val minRow = labProbe.textSize + vProbe.textSize * 1.25f
        val maxRows = (avail / minRow).toInt().coerceAtLeast(1)
        val shown = cells.take(maxRows * cols)   // small widgets keep the first fields
        val rows = kotlin.math.ceil(shown.size / cols.toDouble()).toInt()
        val cellW = (W - pad * 2) / cols
        val cellH = avail / rows
        shown.forEachIndexed { i, cell ->
            val col = i % cols; val row = i / cols
            val cx = pad + col * cellW
            val cy = top + row * cellH
            val labFit = fitPaint(x, cell.label, min(cellW, cellH) * 0.16f,
                x.dim(0.55f), bold = false, maxW = cellW * 0.96f)
            c.drawText(ellipsize(cell.label, labFit, cellW * 0.96f),
                cx, cy + labFit.textSize, labFit)
            val vP = fitPaint(x, cell.value, min(cellW, cellH) * 0.34f,
                if (cell.accent) x.accentC else x.textC, bold = true,
                maxW = cellW * 0.96f)
            c.drawText(ellipsize(cell.value, vP, cellW * 0.96f), cx,
                cy + labFit.textSize + vP.textSize * 1.15f, vP)
            if (cell.sub.isNotEmpty() && cellH > labFit.textSize * 3.4f) {
                val subFit = fitPaint(x, cell.sub, min(cellW, cellH) * 0.16f,
                    x.subC, bold = false, maxW = cellW * 0.96f)
                c.drawText(ellipsize(cell.sub, subFit, cellW * 0.96f), cx,
                    cy + labFit.textSize + vP.textSize * 1.15f +
                        subFit.textSize * 1.35f, subFit)
            }
        }
    }

    /** Shrink [px] until [text] fits [maxW]; mkPaint's dp floor is the
     *  minimum, and callers still ellipsize whatever doesn't fit at the
     *  floor. Prevents cell values bleeding into the neighbouring cell. */
    private fun fitPaint(x: Ctx, text: String, px: Float, color: Int,
                         bold: Boolean, maxW: Float): Paint {
        var p = mkPaint(x, px, color, bold, Paint.Align.LEFT)
        while (p.textSize > 5.7f * x.scale && p.measureText(text) > maxW) {
            p = mkPaint(x, p.textSize * 0.88f, color, bold, Paint.Align.LEFT)
        }
        return p
    }

    private fun ellipsize(s: String, p: Paint, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return if (t.isEmpty()) s.take(1) + "…" else "$t…"
    }

    // ---------- countdown ----------
    private fun renderCountdown(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val next = x.next
        val heroH = (H - top) * 0.52f
        if (next != null) {
            val kind = if (next.type == TideType.HIGH) "HIGH TIDE" else "LOW TIDE"
            c.drawText(kind + " IN", pad, top + pad * 0.5f,
                paint(pad * 0.34f, x.dim(0.6f)))
            val cd = TideMath.countdownTo(next, x.now)
            val t = "%d:%02d".format(cd / 3600_000, (cd % 3600_000) / 60_000)
            val tp = paint(heroH * 0.72f, x.accentC, bold = true)
            c.drawText(t, pad, top + pad * 0.5f + tp.textSize * 1.05f, tp)
            val sub = "${x.hr(next.epochMillis)} · ${x.distM(next.heightMeters)}"
            c.drawText(sub, pad,
                top + pad * 0.5f + tp.textSize * 1.05f + paint(
                    pad * 0.32f, x.subC).textSize * 1.5f,
                paint(pad * 0.32f, x.subC))
        } else if (!x.data.hasTides) {
            c.drawText("No tide coverage", pad,
                top + pad * 0.5f + paint(heroH * 0.3f, x.subC).textSize,
                paint(heroH * 0.3f, x.subC, bold = true))
        }
        // sparkline of the next 12h under the hero
        sparkOfDay(c, x, pad, top + heroH + pad * 0.3f,
            W - pad * 2, H - top - heroH - pad * 0.7f)
    }

    private fun sparkOfDay(c: Canvas, x: Ctx, sx: Float, sy: Float,
                           sw: Float, sh: Float) {
        if (sh <= 4f) return
        val pts = mutableListOf<Pair<Float, Float>>()
        val from = x.now - 2 * 3600_000L
        val span = 14 * 3600_000L
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        val ys = (0..40).map { i ->
            val t = from + span * i / 40
            TideMath.heightAt(x.events, t) ?: Double.NaN
        }
        ys.filter { !it.isNaN() }.forEach {
            lo = minOf(lo, it); hi = maxOf(hi, it) }
        if (hi <= lo) return
        val path = Path(); val fill = Path()
        ys.forEachIndexed { i, v ->
            if (v.isNaN()) return@forEachIndexed
            val px = sx + sw * i / 40f
            val py = sy + sh - sh * ((v - lo) / (hi - lo)).toFloat() * 0.85f - sh * 0.07f
            pts += px to py
        }
        pts.forEachIndexed { i, (px, py) ->
            if (i == 0) { path.moveTo(px, py); fill.moveTo(px, sy + sh); fill.lineTo(px, py) }
            else { path.lineTo(px, py); fill.lineTo(px, py) }
        }
        pts.lastOrNull()?.let { fill.lineTo(it.first, sy + sh); fill.close() }
        c.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(x.accentC, 0.18f) })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.accentC; style = Paint.Style.STROKE
            strokeWidth = maxOf(2f, sh * 0.03f); strokeCap = Paint.Cap.ROUND })
        // now-dot
        x.heightNow?.let { v ->
            if (v in lo..hi) {
                val nx = sx + sw * (2 * 3600_000L) / span.toFloat()
                val ny = sy + sh - sh * ((v - lo) / (hi - lo)).toFloat() * 0.85f - sh * 0.07f
                c.drawCircle(nx, ny, sh * 0.06f + 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TideTokens.NOW.toInt() })
            }
        }
    }

    // ---------- tide table ----------
    private fun renderTable(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        // cap rows to what stays legible — a 1×1 widget shows only the
        // next event or two rather than 7 overlapping rows
        val maxRows = ((H - top - pad * 0.3f) / (pad * 0.9f)).toInt()
            .coerceAtLeast(1)
        val upcoming = x.events.filter { it.epochMillis > x.now }
            .take(min(7, maxRows))
        if (upcoming.isEmpty()) {
            c.drawText(
                if (x.data.hasTides) "No upcoming events" else "No tide coverage",
                pad, top + pad,
                paint(min(pad * 0.5f, (H - top) * 0.16f), x.subC))
            return
        }
        // rows fill the widget's height — the earlier pad cap parked
        // everything at the top on tall widgets, which read as "too small"
        val rowH = min((H - top - pad * 0.3f) / upcoming.size, pad * 3.2f)
        upcoming.forEachIndexed { i, e ->
            val ry = top + rowH * i
            val hi = e.type == TideType.HIGH
            val marker = if (hi) "▲" else "▼"
            val p = paint(rowH * 0.42f, x.textC)
            val whenTxt = x.hr(e.epochMillis)
            val date = Instant.ofEpochMilli(e.epochMillis).atZone(x.offset).toLocalDate()
            val today = LocalDate.now(x.offset)
            val dayTxt = when (date) {
                today -> ""; today.plusDays(1) -> " · tmrw"
                else -> " · " + date.format(
                    DateTimeFormatter.ofPattern("EEE", Locale.US))
            }
            val timeP = paint(rowH * 0.42f, x.textC)
            val hP = paint(rowH * 0.42f, x.dim(0.85f))
            val labelTxt = if (hi) "High" else "Low"
            val labW = p.measureText(labelTxt)
            val markerP = paint(rowH * 0.42f, x.accentC, bold = true)
            // narrow rows go compact: the word and the "·" separator
            // drop, the height keeps its digits but loses the unit suffix
            // (same configured units — still honest), the marker keeps
            // its edge slot, and digits ellipsize only as a last resort
            var timeStr = whenTxt + dayTxt
            var hTxt = x.distM(e.heightMeters) ?: "—"
            var timeW = timeP.measureText(timeStr)
            val roomy = pad + rowH * 0.48f + labW + hP.measureText(hTxt) +
                rowH * 0.7f < W - pad - timeW
            if (!roomy) {
                timeStr = whenTxt + dayTxt.replace(" · ", " ")
                timeW = timeP.measureText(timeStr)
                hTxt = hTxt.substringBeforeLast(" ")
            }
            c.drawText(marker, pad, ry + rowH * 0.62f, markerP)
            var hx = pad + rowH * 0.38f
            val timeX = W - pad - timeW
            if (roomy) {
                c.drawText(labelTxt, hx, ry + rowH * 0.62f, p)
                hx += labW + rowH * 0.25f
            }
            c.drawText(ellipsize(hTxt, hP, timeX - rowH * 0.2f - hx),
                hx, ry + rowH * 0.62f, hP)
            c.drawText(timeStr, timeX, ry + rowH * 0.62f, timeP)
            if (i < upcoming.size - 1) {
                c.drawLine(pad, ry + rowH * 0.82f, W - pad, ry + rowH * 0.82f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = x.dim(0.10f); strokeWidth = 1f })
            }
        }
    }

    // ---------- hourly forecast strip ----------
    private fun renderHourly(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        // column count bounded by width — a narrow widget shows fewer hours
        // rather than cramming 9 unreadable slivers
        val maxCols = ((W - pad * 2) / (30f * x.scale)).toInt().coerceAtLeast(1)
        val hours = x.weather?.hourly?.filter { it.millis > x.now - 3600_000 }
            ?.take(min(9, maxCols)) ?: emptyList()
        if (hours.isEmpty()) {
            c.drawText("No hourly forecast", pad, top + pad,
                paint(min(pad * 0.5f, (H - top) * 0.16f), x.subC))
            return
        }
        val colW = (W - pad * 2) / hours.size
        val labP = paint(min(colW * 0.34f, (H - top) * 0.13f), x.dim(0.55f))
        val varId = x.config.chartVar
        // condition glyph between the hour and the value when the strip
        // is tall enough — short strips keep the compact text-only layout
        val bodyH = H - top - pad * 0.4f
        val iconR = min(colW * 0.20f,
            (bodyH - labP.textSize * 3.2f) * 0.30f)
        val showIcon = iconR >= 5f * x.scale
        hours.forEachIndexed { i, h ->
            val cx = pad + i * colW + colW / 2
            val isNow = i == 0
            val t = Instant.ofEpochMilli(h.millis).atZone(x.offset).hour
            val tTxt = if (isNow) "Now" else if (x.timeFormat == "24")
                "%02d".format(t) else "${((t + 11) % 12) + 1}${if (t < 12) "a" else "p"}"
            c.drawText(tTxt, cx, top + labP.textSize,
                paint(labP.textSize, if (isNow) x.accentC else x.dim(0.55f),
                    bold = isNow, align = Paint.Align.CENTER))
            val iconY = top + labP.textSize * 1.25f + iconR
            if (showIcon)
                drawCondIcon(c, cx, iconY, iconR, h.code, h.precipProbPct, x)
            val (vTxt, sTxt) = hourVar(varId, h, x)
            val vP = paint(min(colW, (H - top) * 0.4f) * 0.34f, x.textC, bold = true,
                align = Paint.Align.CENTER)
            val vBase = if (showIcon) iconY + iconR + vP.textSize * 1.1f
                else top + labP.textSize + vP.textSize * 1.3f
            c.drawText(ellipsize(vTxt, vP, colW * 0.96f), cx, vBase, vP)
            if (sTxt.isNotEmpty()) {
                c.drawText(sTxt, cx, vBase + labP.textSize * 1.3f,
                    paint(labP.textSize, x.subC, align = Paint.Align.CENTER))
            }
        }
    }

    // ---------- 6-day outlook strip ----------
    /** Day name, condition glyph, hi°/lo° per column — the classic
     *  forecast-strip widget. Narrow widths show fewer days rather than
     *  unreadable slivers. */
    private fun renderWeek(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val days = x.weather?.daily ?: emptyList()
        val maxCols = ((W - pad * 2) / (56f * x.scale)).toInt().coerceAtLeast(3)
        val show = days.take(min(6, maxCols))
        if (show.isEmpty()) {
            c.drawText("No daily forecast", pad, top + pad,
                paint(min(pad * 0.5f, (H - top) * 0.16f), x.subC))
            return
        }
        val colW = (W - pad * 2) / show.size
        val bodyH = H - top - pad * 0.4f
        val dayP = paint(min(colW * 0.28f, bodyH * 0.15f), x.dim(0.7f),
            align = Paint.Align.CENTER)
        val hiP = paint(min(colW * 0.30f, bodyH * 0.18f), x.textC,
            bold = true, align = Paint.Align.CENTER)
        val loP = paint(hiP.textSize * 0.78f, x.dim(0.62f),
            align = Paint.Align.CENTER)
        // shrink both rows until the widest temp fits its column
        val temps = show.map {
            (it.hiC?.let { t -> Format.temp(t, x.units, x.tempUnit) } ?: "—") to
                (it.loC?.let { t -> Format.temp(t, x.units, x.tempUnit) } ?: "")
        }
        val need = temps.maxOf {
            kotlin.math.max(hiP.measureText(it.first),
                loP.measureText(it.second)) }
        if (need > colW * 0.9f) {
            val k = colW * 0.9f / need
            hiP.textSize *= k; loP.textSize *= k
        }
        val textH = dayP.textSize + hiP.textSize + loP.textSize
        val iconR = min(colW * 0.24f, (bodyH - textH) * 0.30f)
        val today = LocalDate.now(x.offset).toString()
        show.forEachIndexed { i, d ->
            val cx = pad + i * colW + colW / 2
            val label = if (d.date == today) "Today" else runCatching {
                LocalDate.parse(d.date).dayOfWeek.getDisplayName(
                    java.time.format.TextStyle.SHORT, Locale.US)
            }.getOrNull() ?: "—"
            c.drawText(label, cx, top + dayP.textSize, dayP)
            val icY = top + dayP.textSize * 1.35f + iconR
            drawCondIcon(c, cx, icY, iconR, d.code, d.precipProbPct, x)
            val (hi, lo) = temps[i]
            val hiBase = icY + iconR + hiP.textSize * 1.05f
            c.drawText(hi, cx, hiBase, hiP)
            c.drawText(lo, cx, hiBase + loP.textSize * 1.1f, loP)
        }
    }

    /** Weather-condition glyph — sun / partly / cloud / fog / rain / snow /
     *  storm. WMO `weather_code` first; precip probability is the honest
     *  fallback when the daily feed didn't ship a code. */
    private fun drawCondIcon(
        c: Canvas, cx: Float, cy: Float, r: Float,
        code: Int?, precipProbPct: Int?, x: Ctx,
    ) {
        val kind = when {
            code == null -> if ((precipProbPct ?: 0) >= 40) "rain" else "sun"
            code == 0 -> "sun"
            code <= 2 -> "partly"
            code == 3 -> "cloud"
            code in 45..48 -> "fog"
            code in 71..77 || code in 85..86 -> "snow"
            code >= 95 -> "storm"
            else -> "rain"     // 51–67 drizzle/rain, 80–82 showers
        }
        val cloudC = withAlpha(x.textC, 0.72f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        fun cloud(ccx: Float, ccy: Float, rr: Float) {
            fill.color = cloudC
            c.drawCircle(ccx - rr * 0.55f, ccy + rr * 0.12f, rr * 0.55f, fill)
            c.drawCircle(ccx, ccy - rr * 0.18f, rr * 0.72f, fill)
            c.drawCircle(ccx + rr * 0.55f, ccy + rr * 0.10f, rr * 0.5f, fill)
            c.drawRect(ccx - rr * 0.8f, ccy + rr * 0.1f,
                ccx + rr * 0.82f, ccy + rr * 0.55f, fill)
        }
        fun drops(ccx: Float, ccy: Float, rr: Float, n: Int = 3) {
            fill.color = TideTokens.PRIMARY
            for (k in 0 until n) {
                val dx = (k - (n - 1) / 2f) * rr * 0.52f
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = fill.color; style = Paint.Style.STROKE
                    strokeWidth = rr * 0.14f; strokeCap = Paint.Cap.ROUND
                }
                c.drawLine(ccx + dx, ccy + rr * 0.55f,
                    ccx + dx - rr * 0.12f, ccy + rr * 1.0f, p)
            }
        }
        when (kind) {
            "sun" -> com.nicetide.tides.ui.CelestialIcons.drawSun(
                c, cx, cy, r * 0.62f, TideTokens.SUN, null)
            "partly" -> {
                com.nicetide.tides.ui.CelestialIcons.drawSun(
                    c, cx - r * 0.35f, cy - r * 0.35f, r * 0.42f,
                    TideTokens.SUN, null)
                cloud(cx + r * 0.18f, cy + r * 0.18f, r * 0.75f)
            }
            "cloud" -> cloud(cx, cy, r * 0.9f)
            "fog" -> {
                cloud(cx, cy - r * 0.15f, r * 0.72f)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cloudC; style = Paint.Style.STROKE
                    strokeWidth = r * 0.12f; strokeCap = Paint.Cap.ROUND
                }
                for (k in 0..2) c.drawLine(cx - r * 0.7f,
                    cy + r * (0.45f + k * 0.28f),
                    cx + r * 0.7f, cy + r * (0.45f + k * 0.28f), p)
            }
            "rain" -> { cloud(cx, cy - r * 0.2f, r * 0.78f)
                drops(cx, cy - r * 0.2f, r * 0.78f) }
            "snow" -> {
                cloud(cx, cy - r * 0.2f, r * 0.78f)
                fill.color = x.dim(0.8f)
                for (k in 0 until 3) {
                    val dx = (k - 1) * r * 0.42f
                    c.drawCircle(cx + dx, cy - r * 0.2f + r * 0.8f,
                        r * 0.11f, fill)
                }
            }
            "storm" -> {
                cloud(cx, cy - r * 0.25f, r * 0.78f)
                fill.color = TideTokens.WARNING
                val bolt = Path().apply {
                    moveTo(cx + r * 0.08f, cy + r * 0.30f)
                    lineTo(cx - r * 0.25f, cy + r * 0.82f)
                    lineTo(cx - r * 0.02f, cy + r * 0.82f)
                    lineTo(cx - r * 0.14f, cy + r * 1.25f)
                    lineTo(cx + r * 0.28f, cy + r * 0.66f)
                    lineTo(cx + r * 0.05f, cy + r * 0.66f)
                    close()
                }
                c.drawPath(bolt, fill)
            }
        }
    }

    private fun hourVar(varId: String,
                        h: com.nicetide.tides.data.WeatherHour, x: Ctx): Pair<String, String> =
        when (varId) {
            "wind" -> (x.speed(h.windKmh) ?: "—") to compass(h.windDirDeg).orEmpty()
            "waves" -> (x.distM(h.waveHeightM) ?: "—") to ""
            "swell" -> (x.distM(h.swellHeightM) ?: "—") to ""
            "rain" -> (h.precipProbPct?.let { "$it%" } ?: "—") to ""
            "cloud" -> (h.cloudCover?.let { "$it%" } ?: "—") to ""
            "uv" -> (h.uvIndex?.let { "%.0f".format(it) } ?: "—") to ""
            "humidity" -> (h.humidityPct?.let { "$it%" } ?: "—") to ""
            "seatemp" -> (x.temp(h.seaTempC) ?: "—") to ""
            "vis" -> (h.visibilityM?.let {
                Format.visibility(it, x.units, x.distUnit) } ?: "—") to ""
            else -> (x.temp(h.tempC) ?: "—") to ""
        }

    // ---------- variable sparkline chart ----------
    private fun renderVarChart(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val varId = x.config.chartVar
        val rangeH = x.config.rangeH.coerceIn(6, 168)
        val hours = x.weather?.hourly?.filter {
            it.millis > x.now - 3600_000 && it.millis < x.now + rangeH * 3600_000L
        } ?: emptyList()
        val vals = hours.mapNotNull { h -> varValue(varId, h)?.let { h.millis to it } }
        if (vals.isEmpty()) {
            c.drawText("No ${WidgetConfig.CHART_VARS[varId] ?: varId} forecast",
                pad, top + pad, paint(pad * 0.4f, x.subC))
            return
        }
        val labP = paint(pad * 0.30f, x.dim(0.55f))
        c.drawText((WidgetConfig.CHART_VARS[varId] ?: varId).uppercase(Locale.US) +
            " · ${rangeH}H", pad, top + labP.textSize, labP)
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        vals.forEach { lo = minOf(lo, it.second); hi = maxOf(hi, it.second) }
        if (hi <= lo) hi = lo + 1
        val chartTop = top + labP.textSize * 2f
        val chartH = H - chartTop - pad * 0.9f
        val path = Path(); val fill = Path()
        val n = vals.size
        vals.forEachIndexed { i, (t, v) ->
            val px = pad + (W - pad * 2) *
                ((t - vals.first().first).toFloat() /
                    maxOf(1, vals.last().first - vals.first().first))
            val py = chartTop + chartH - chartH * ((v - lo) / (hi - lo)).toFloat()
            if (i == 0) { path.moveTo(px, py); fill.moveTo(px, chartTop + chartH); fill.lineTo(px, py) }
            else { path.lineTo(px, py); fill.lineTo(px, py) }
        }
        vals.lastOrNull()?.let { fill.lineTo(pad + (W - pad * 2), chartTop + chartH); fill.close() }
        c.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(x.accentC, 0.16f) })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.accentC; style = Paint.Style.STROKE
            strokeWidth = maxOf(2f, chartH * 0.02f); strokeCap = Paint.Cap.ROUND })
        // min/max labels
        val mmP = paint(labP.textSize, x.subC)
        c.drawText(fmtVar(varId, hi, x), W - pad, chartTop + mmP.textSize,
            paint(mmP.textSize, x.subC, align = Paint.Align.RIGHT))
        c.drawText(fmtVar(varId, lo, x), W - pad, chartTop + chartH,
            paint(mmP.textSize, x.subC, align = Paint.Align.RIGHT))
        c.drawText(fmtVar(varId, vals.last().second, x) + " now",
            pad, chartTop + chartH, mmP)
    }

    private fun varValue(varId: String,
                         h: com.nicetide.tides.data.WeatherHour): Double? = when (varId) {
        "wind" -> h.windKmh; "waves" -> h.waveHeightM; "swell" -> h.swellHeightM
        "rain" -> h.precipProbPct?.toDouble(); "cloud" -> h.cloudCover?.toDouble()
        "uv" -> h.uvIndex; "humidity" -> h.humidityPct?.toDouble()
        "seatemp" -> h.seaTempC; "vis" -> h.visibilityM
        else -> h.tempC
    }

    private fun fmtVar(varId: String, v: Double, x: Ctx): String = when (varId) {
        "wind" -> x.speed(v) ?: "—"
        "waves", "swell" -> x.distM(v) ?: "—"
        "rain", "cloud", "humidity" -> "${v.roundToInt()}%"
        "uv" -> "%.0f".format(v)
        "vis" -> Format.visibility(v, x.units, x.distUnit)
        else -> x.temp(v) ?: "—"
    }

    // ---------- astronomy ----------
    private fun renderAstro(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val half = (W - pad * 2) / 2
        val avail = H - top - pad * 0.4f
        // type scales with BOTH column width and available height — a
        // tall widget gets readable text instead of a top-parked strip
        val labP = paint(min(half * 0.15f, avail * 0.075f), x.dim(0.55f))
        val vP = fitPaint(x, "↑ 00:00", min(half * 0.24f, avail * 0.13f),
            x.textC, bold = true, maxW = half * 0.96f)
        val step = avail / 4.4f
        // Sun column
        c.drawText("SUN", pad, top + labP.textSize, labP)
        val d = x.day
        c.drawText(d?.sunrise?.let { "↑ ${x.hr(it)}" } ?: "—",
            pad, top + step * 1.05f + vP.textSize * 0.5f, vP)
        c.drawText(d?.sunset?.let { "↓ ${x.hr(it)}" } ?: "—",
            pad, top + step * 1.95f + vP.textSize * 0.5f, vP)
        val dayLen = if (d?.sunrise != null && d.sunset != null)
            "${(d.sunset - d.sunrise) / 3600_000}h ${((d.sunset - d.sunrise) % 3600_000) / 60_000}m"
        else "—"
        val dlP = fitPaint(x, "daylight $dayLen", labP.textSize * 1.05f,
            x.dim(0.55f), bold = false, maxW = half * 0.96f)
        c.drawText(ellipsize("daylight $dayLen", dlP, half * 0.96f),
            pad, top + step * 2.85f + dlP.textSize, dlP)
        // Moon column
        val mx = pad + half
        c.drawText("MOON", mx, top + labP.textSize, labP)
        c.drawText(d?.moonIllumination?.let { "${(it * 100).roundToInt()}%" }
            ?: "—", mx, top + step * 1.05f + vP.textSize * 0.5f, vP)
        val phP = fitPaint(x, d?.moonPhase?.displayName ?: "—",
            labP.textSize * 1.3f, x.textC, bold = false, maxW = half * 0.96f)
        c.drawText(ellipsize(d?.moonPhase?.displayName ?: "—",
            phP, half * 0.96f),
            mx, top + step * 1.95f + phP.textSize, phP)
        val moonTimes = listOfNotNull(
            d?.moonrise?.let { "↑ ${x.hr(it)}" },
            d?.moonset?.let { "↓ ${x.hr(it)}" }).joinToString("  ")
            .ifEmpty { "—" }
        val mtP = fitPaint(x, moonTimes, labP.textSize * 1.05f,
            x.dim(0.55f), bold = false, maxW = half * 0.96f)
        c.drawText(ellipsize(moonTimes, mtP, half * 0.96f),
            mx, top + step * 2.85f + mtP.textSize, mtP)
    }

    // ---------- lunar calendar strip ----------
    private fun renderMoonCal(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val days = x.data.days.filter { it.moonIllumination != null }
            .take(min(7, ((W - pad * 2) / (34f * x.scale)).toInt()
                .coerceAtLeast(1)))
        if (days.isEmpty()) {
            c.drawText("No lunar data", pad, top + pad,
                paint(min(pad * 0.5f, (H - top) * 0.16f), x.subC))
            return
        }
        val colW = (W - pad * 2) / days.size
        val labP = paint(min(colW * 0.30f, (H - top) * 0.14f), x.dim(0.55f))
        val r = min(colW, H - top - pad) * 0.20f
        days.forEachIndexed { i, d ->
            val cx = pad + i * colW + colW / 2
            val cy = top + (H - top) * 0.42f
            val illum = (d.moonIllumination ?: 0.0).coerceIn(0.0, 1.0)
            // moon disc: dark base + lit arc by illumination
            c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.dim(0.18f) })
            val lit = Path().apply {
                addArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 180f)
            }
            c.save(); c.clipPath(lit)
            c.drawRect(RectF(cx - r + (2 * r) * (1 - illum).toFloat(), cy - r,
                cx + r, cy + r), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.textC })
            c.restore()
            val dayName = LocalDate.parse(d.date).format(
                DateTimeFormatter.ofPattern("EEE", Locale.US))
            c.drawText(if (i == 0) "Now" else dayName, cx,
                top + labP.textSize, paint(labP.textSize,
                    if (i == 0) x.accentC else x.dim(0.55f), bold = i == 0,
                    align = Paint.Align.CENTER))
            c.drawText("${(illum * 100).roundToInt()}%", cx,
                cy + r + labP.textSize * 1.6f,
                paint(labP.textSize, x.subC, align = Paint.Align.CENTER))
        }
    }

    // ---------- celestial events ----------
    private fun renderEvents(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val rows = mutableListOf<Pair<String, String>>()
        x.day?.let { d ->
            com.nicetide.tides.data.SkyEvents.upcoming(
                LocalDate.parse(d.date), 3).forEach { e ->
                    rows += e.name to e.date.format(
                        DateTimeFormatter.ofPattern("MMM d", Locale.US))
                }
        }
        x.extra.launches.take(2).forEach { l ->
            rows += ("${l.name.substringAfter(" | ")} · ${l.siteLabel}") to
                relUntil(l.netMillis, x.now)
        }
        x.extra.swx?.let { sw ->
            if (sw.kp >= 5) rows += "Geomagnetic storm ${sw.gScale}" to "now"
            else if (sw.forecastMaxKp >= 5)
                rows += "Storm watch Kp ${"%.0f".format(sw.forecastMaxKp)}" to "3-day"
        }
        if (rows.isEmpty()) {
            c.drawText("No upcoming events", pad, top + pad,
                paint(min(pad * 0.5f, (H - top) * 0.16f), x.subC))
            return
        }
        val maxRows = ((H - top - pad * 0.3f) / (pad * 0.85f)).toInt()
            .coerceAtLeast(1)
        val rowH = min((H - top - pad * 0.3f) / rows.size, pad * 3.0f)
        rows.take(min(6, maxRows)).forEachIndexed { i, (name, when_) ->
            val ry = top + rowH * i
            c.drawText(ellipsize(name, paint(rowH * 0.40f, x.textC), W * 0.72f),
                pad, ry + rowH * 0.62f, paint(rowH * 0.40f, x.textC))
            c.drawText(when_, W - pad, ry + rowH * 0.62f,
                paint(rowH * 0.40f, x.accentC, bold = true,
                    align = Paint.Align.RIGHT))
        }
    }

    // ---------- environmental activity ----------
    private fun renderEnv(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val rows = mutableListOf<Triple<String, String, Int>>()
        x.data.advisories.take(2).forEach { a ->
            rows += Triple(a.event, "alert",
                TideTokens.WARNING.toInt())
        }
        x.extra.storms.take(2).forEach { s ->
            rows += Triple("${s.label} ${s.name}",
                "${s.windKt} kt", TideTokens.WARNING.toInt())
        }
        x.extra.quakes.take(2).forEach { q ->
            rows += Triple("M%.1f earthquake".format(q.mag),
                "${qDist(q, x)} · ${ago(q.timeMillis, x.now)}", x.textC)
        }
        x.extra.launches.take(1).forEach { l ->
            rows += Triple("Launch: ${l.name.substringAfter(" | ")}",
                relUntil(l.netMillis, x.now), x.accentC)
        }
        x.extra.swx?.let { sw ->
            if (sw.kp >= 5) rows += Triple("Geomagnetic ${sw.gScale}",
                "Kp %.0f".format(sw.kp), TideTokens.WARNING.toInt())
        }
        if (rows.isEmpty()) {
            c.drawText("No active events nearby", pad, top + pad * 0.6f,
                paint(min(pad * 0.55f, (H - top) * 0.15f), x.dim(0.6f)))
            x.next?.let { n ->
                c.drawText(
                    "Next tide: ${if (n.type == TideType.HIGH) "High" else "Low"} ${x.hr(n.epochMillis)}",
                    pad, top + pad * 1.6f,
                    paint(min(pad * 0.45f, (H - top) * 0.12f), x.subC))
            }
            return
        }
        val maxRows = ((H - top - pad * 0.3f) / (pad * 0.85f)).toInt()
            .coerceAtLeast(1)
        val rowH = min((H - top - pad * 0.3f) / rows.size, pad * 3.0f)
        rows.take(min(6, maxRows)).forEachIndexed { i, (name, meta, color) ->
            val ry = top + rowH * i
            c.drawCircle(pad + rowH * 0.16f, ry + rowH * 0.5f, rowH * 0.10f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            c.drawText(ellipsize(name, paint(rowH * 0.38f, x.textC), W * 0.62f),
                pad + rowH * 0.42f, ry + rowH * 0.62f,
                paint(rowH * 0.38f, x.textC))
            c.drawText(meta, W - pad, ry + rowH * 0.62f,
                paint(rowH * 0.34f, x.subC, align = Paint.Align.RIGHT))
        }
    }

    // ---------- earthquake monitor ----------
    private fun renderQuake(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val qs = x.extra.quakes.take(min(4,
            ((H - top - pad * 0.3f) / (pad * 0.85f)).toInt().coerceAtLeast(1)))
        if (qs.isEmpty()) {
            c.drawText("No M4+ within 800 km", pad, top + pad * 0.7f,
                paint(min(pad * 0.6f, (H - top) * 0.16f), x.textC))
            c.drawText("past 7 days · USGS", pad, top + pad * 1.8f,
                paint(min(pad * 0.42f, (H - top) * 0.11f), x.subC))
            return
        }
        val rowH = min((H - top - pad * 0.3f) / qs.size, pad * 3.0f)
        qs.forEachIndexed { i, q ->
            val ry = top + rowH * i
            val magColor = when {
                q.mag >= 6 -> 0xFFFF5252.toInt(); q.mag >= 5 -> TideTokens.WARNING.toInt()
                else -> x.textC
            }
            c.drawText("M%.1f".format(q.mag), pad, ry + rowH * 0.62f,
                paint(rowH * 0.42f, magColor, bold = true))
            c.drawText(ellipsize(q.place, paint(rowH * 0.34f, x.subC), W * 0.44f),
                pad + rowH * 0.95f, ry + rowH * 0.62f,
                paint(rowH * 0.34f, x.subC))
            c.drawText("${qDist(q, x)} · ${ago(q.timeMillis, x.now)}",
                W - pad, ry + rowH * 0.62f,
                paint(rowH * 0.34f, x.subC, align = Paint.Align.RIGHT))
        }
        c.drawText("USGS", W - pad, H - pad * 0.4f,
            paint(pad * 0.26f, x.dim(0.4f), align = Paint.Align.RIGHT))
    }

    // ---------- wind monitor ----------
    private fun renderWind(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val w = x.weather
        val dialD = min(W * 0.42f, H - top - pad * 0.4f)
        val cx = pad + dialD / 2; val cy = top + dialD / 2 + pad * 0.15f
        val r = dialD / 2
        // compass ring
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.dim(0.12f); style = Paint.Style.STROKE; strokeWidth = r * 0.05f })
        // N marker
        c.drawText("N", cx, cy - r + labOf(pad) * 1.1f,
            paint(pad * 0.26f, x.dim(0.6f), align = Paint.Align.CENTER))
        // needle — direction the wind comes FROM, pointing inward
        w?.windDirDeg?.let { deg ->
            val rad = Math.toRadians(deg)
            val nx = cx + (r * 0.72f * sin(rad)).toFloat()
            val ny = cy - (r * 0.72f * cos(rad)).toFloat()
            c.drawLine(cx, cy, nx, ny, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.accentC; strokeWidth = r * 0.09f; strokeCap = Paint.Cap.ROUND })
            c.drawCircle(nx, ny, r * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.accentC })
        }
        c.drawCircle(cx, cy, r * 0.07f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.textC })
        // right side: speed + gust + direction cells
        val rx = pad + dialD + pad * 0.5f
        val colW = W - rx - pad
        val labP = paint(min(colW * 0.18f, (H - top) * 0.09f), x.dim(0.55f))
        val vP = fitPaint(x, x.speed(w?.windKmh) ?: "—",
            min(colW * 0.38f, (H - top) * 0.2f), x.textC, bold = true,
            maxW = colW * 0.98f)
        var ry = top + labP.textSize
        c.drawText("WIND", rx, ry, labP)
        ry += vP.textSize * 1.25f
        c.drawText(ellipsize(x.speed(w?.windKmh) ?: "—", vP, colW * 0.98f),
            rx, ry, vP)
        ry += labP.textSize * 1.7f
        c.drawText(listOfNotNull(compass(w?.windDirDeg)?.let { "from $it" },
            w?.gustKmh?.let { "gusts ${x.speed(it)}" }).joinToString("\n").let {
            it.split("\n").firstOrNull() ?: "" }, rx, ry,
            paint(labP.textSize * 1.15f, x.subC))
        w?.gustKmh?.let {
            c.drawText("gusts ${x.speed(it)}", rx, ry + labP.textSize * 1.6f,
                paint(labP.textSize * 1.15f, x.subC))
        }
        // bottom strip: next hours' direction shifts
        val stripY = top + dialD + pad * 0.6f
        val hours = x.weather?.hourly?.filter { it.millis > x.now - 3600_000 }
            ?.take(min(6, ((W - pad * 2) / (26f * x.scale)).toInt()
                .coerceAtLeast(1))) ?: return
        if (hours.isEmpty() || stripY + pad * 0.6f > H) return
        val colW2 = (W - pad * 2) / hours.size
        hours.forEachIndexed { i, h ->
            val hx = pad + i * colW2 + colW2 / 2
            h.windDirDeg?.let { deg ->
                val rad = Math.toRadians(deg)
                val ax = hx + (pad * 0.18f * sin(rad)).toFloat()
                val ay = stripY - (pad * 0.18f * cos(rad)).toFloat()
                c.drawLine(hx, stripY, ax, ay,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = x.accentC; strokeWidth = pad * 0.05f
                        strokeCap = Paint.Cap.ROUND })
            }
            val t = Instant.ofEpochMilli(h.millis).atZone(x.offset).hour
            c.drawText(if (i == 0) "now" else "%02d".format(t), hx,
                stripY + labP.textSize * 1.4f,
                paint(labP.textSize * 0.9f, x.dim(0.5f),
                    align = Paint.Align.CENTER))
        }
    }

    private fun labOf(pad: Float) = pad * 0.28f
}
