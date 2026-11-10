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
import com.nicetide.tides.data.SkyScene
import com.nicetide.tides.data.WeatherReport
import com.nicetide.tides.data.sceneKindFor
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
                    val sub: String = "", val accent: Boolean = false,
                    /** Semantic glyph drawn beside the label — resolved by
                     *  [drawFieldIcon] ("cond" uses [condCode]). */
                    val icon: String? = null,
                    val condCode: Int? = null)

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
                w?.feelsLikeC?.let { "feels ${x.temp(it)}" } ?: "",
                icon = "cond", condCode = w?.hourly?.firstOrNull()?.code)
            "feels" -> Cell("FEELS LIKE", x.temp(w?.feelsLikeC) ?: "—",
                icon = "air")
            "sea" -> Cell("SEA", x.temp(w?.waterTempC) ?: "—", icon = "sea")
            "wind" -> Cell("WIND", x.speed(w?.windKmh) ?: "—",
                listOfNotNull(compass(w?.windDirDeg),
                    w?.gustKmh?.let { "gusts ${x.speed(it)}" })
                    .joinToString(" · "), icon = "wind")
            "gust" -> Cell("GUSTS", x.speed(w?.gustKmh) ?: "—", icon = "wind")
            "waves" -> Cell("WAVES", x.distM(w?.waveHeightM) ?: "—",
                listOfNotNull(compass(w?.waveDirDeg),
                    w?.wavePeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "), icon = "waves")
            "swell" -> Cell("SWELL", x.distM(w?.swellHeightM) ?: "—",
                listOfNotNull(compass(w?.swellDirDeg),
                    w?.swellPeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "), icon = "swell")
            "windwave" -> Cell("WIND WAVES", x.distM(w?.windWaveHeightM) ?: "—",
                listOfNotNull(compass(w?.windWaveDirDeg),
                    w?.windWavePeriodS?.let { "${it.roundToInt()} s" })
                    .joinToString(" · "), icon = "windwave")
            "tide" -> Cell("TIDE", x.heightNow?.let { x.distM(it) } ?: "—",
                if (x.rising) "Rising" else "Falling", accent = true,
                icon = if (x.rising) "tideup" else "tidedn")
            "nexttide" -> Cell("NEXT", x.next?.let {
                (if (it.type == TideType.HIGH) "High" else "Low") +
                    " ${x.hr(it.epochMillis)}" } ?: "—",
                x.next?.let { "in ${
                    TideMath.formatCountdown(TideMath.countdownTo(it, x.now))}" }
                    ?: "", icon = "next")
            "cloud" -> Cell("CLOUD", w?.cloudCover?.let { "$it%" } ?: "—",
                w?.cloudCover?.let {
                    when { it < 15 -> "Clear"; it < 40 -> "Mostly clear"
                        it < 70 -> "Broken"; it < 90 -> "Mostly cloudy"
                        else -> "Overcast" } } ?: "", icon = "cloud")
            "uv" -> Cell("UV", w?.uvIndex?.let {
                if (it < 10) "${it.roundToInt()}" else "11" } ?: "—",
                w?.uvIndex?.let {
                    when { it < 3 -> "Low"; it < 6 -> "Moderate"
                        it < 8 -> "High"; it < 11 -> "Very high"
                        else -> "Extreme" } } ?: "", icon = "uv")
            "aqi" -> Cell("AIR QUALITY", w?.usAqi?.let { "${it.roundToInt()}" }
                ?: "—", w?.usAqi?.let {
                    when { it < 51 -> "Good"; it < 101 -> "Moderate"
                        it < 151 -> "Sensitive"; else -> "Unhealthy" } } ?: "",
                icon = "aqi")
            "humidity" -> Cell("HUMIDITY", w?.humidityPct?.let { "$it%" } ?: "—",
                icon = "humid")
            "vis" -> Cell("VISIBILITY", w?.visibilityM?.let {
                Format.visibility(it, x.units, x.distUnit) } ?: "—",
                icon = "vis")
            "pressure" -> Cell("PRESSURE", w?.pressureMsl?.let {
                Format.pressure(it, x.units, x.pressureUnit) } ?: "—",
                icon = "press")
            "rain" -> Cell("RAIN", w?.precipProbPct?.let { "$it%" } ?: "—",
                w?.precipMm?.let { if (it > 0) "%.1f mm".format(it) else "" } ?: "",
                icon = "rain")
            "sunrise" -> Cell("SUNRISE", x.day?.sunrise?.let { x.hr(it) } ?: "—",
                icon = "sunrise")
            "sunset" -> Cell("SUNSET", x.day?.sunset?.let { x.hr(it) } ?: "—",
                icon = "sunset")
            "moon" -> Cell("MOON", x.day?.moonIllumination?.let {
                "${(it * 100).roundToInt()}%" } ?: "—",
                x.day?.moonPhase?.displayName ?: "", icon = "moon")
            "moonrise" -> Cell("MOONRISE", x.day?.moonrise?.let { x.hr(it) } ?: "—",
                icon = "moonrise")
            "quake" -> Cell("EARTHQUAKES", x.extra.quakes.firstOrNull()?.let {
                "M%.1f".format(it.mag) } ?: "None",
                x.extra.quakes.firstOrNull()?.let {
                    "${qDist(it, x)} · ${ago(it.timeMillis, x.now)}" }
                    ?: "nearby · 7 days", icon = "quake")
            "sky" -> Cell("SKY EVENT", x.day?.let { d ->
                com.nicetide.tides.data.SkyEvents.upcoming(
                    LocalDate.parse(d.date), 1).firstOrNull()?.name } ?: "—",
                x.day?.let { d ->
                    com.nicetide.tides.data.SkyEvents.upcoming(
                        LocalDate.parse(d.date), 1).firstOrNull()?.let { e ->
                            e.date.format(DateTimeFormatter.ofPattern(
                                "MMM d", Locale.US)) } } ?: "", icon = "sky")
            "launch" -> Cell("NEXT LAUNCH",
                x.extra.launches.firstOrNull()?.name?.substringAfter(" | ")
                    ?: "—",
                x.extra.launches.firstOrNull()?.let {
                    "${it.siteLabel} · ${relUntil(it.netMillis, x.now)}" } ?: "",
                icon = "launch")
            "kp" -> Cell("GEOMAGNETIC", x.extra.swx?.let {
                "Kp %.1f".format(Locale.US, it.kp) } ?: "—",
                x.extra.swx?.gScale ?: "", icon = "kp")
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
        "weather" to listOf("air", "wind", "humidity", "cloud", "uv", "aqi",
            "vis", "pressure", "rain"),
        "wind" to listOf("wind", "gust", "waves", "tide"),
        "surf" to emptyList(),        // hero + component bars + sparkline
        "marine" to emptyList(),      // surf layout + next-tide
        "rain" to emptyList(),        // hero + hourly precip bars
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
            "rain" -> renderRain(c, x, y, W, H, pad)
            "surf", "marine" -> renderSurf(c, x, y, W, H, pad,
                marine = template == "marine")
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
            // icon beside the label — hidden on cramped cells
            val iconR = min(cellH, cellW) * 0.16f
            val showIcon = cell.icon != null && cellH > iconR * 5f
            val labMax = cellW * (if (showIcon) 0.96f - iconR * 2.3f / cellW
                else 0.96f)
            val labFit = fitPaint(x, cell.label, min(cellW, cellH) * 0.16f,
                x.dim(0.55f), bold = false, maxW = labMax)
            val vP = fitPaint(x, cell.value, min(cellW, cellH) * 0.34f,
                if (cell.accent) x.accentC else x.textC, bold = true,
                maxW = cellW * 0.96f)
            val showSub = cell.sub.isNotEmpty() &&
                cellH > labFit.textSize * 3.4f
            val subFit = if (showSub)
                fitPaint(x, cell.sub, min(cellW, cellH) * 0.16f, x.subC,
                    bold = false, maxW = cellW * 0.96f) else null
            // content block vertically centered in the cell — keeps tall
            // cells from reading as a header row + dead space
            val blockH = labFit.textSize + vP.textSize * 1.15f +
                (subFit?.textSize?.times(1.35f) ?: 0f)
            val cy0 = cy + maxOf(0f, (cellH - blockH) * 0.42f)
            var labX = cx
            if (showIcon) {
                drawFieldIcon(c, cx + iconR, cy0 + labFit.textSize * 0.72f,
                    iconR, cell.icon!!, x, cell)
                labX = cx + iconR * 2.3f
            }
            c.drawText(ellipsize(cell.label, labFit, labMax),
                labX, cy0 + labFit.textSize, labFit)
            c.drawText(ellipsize(cell.value, vP, cellW * 0.96f), cx,
                cy0 + labFit.textSize + vP.textSize * 1.15f, vP)
            if (subFit != null) {
                c.drawText(ellipsize(cell.sub, subFit, cellW * 0.96f), cx,
                    cy0 + labFit.textSize + vP.textSize * 1.15f +
                        subFit.textSize * 1.35f, subFit)
            }
        }
    }

    // ==================================================================
    // Shared primitives — every section draws from this kit so the whole
    // family reads as one product.
    // ==================================================================

    /** Layout tier from the rendered body area. STRIP = a 1-row slice
     *  (4×1); WIDE/TALL = the two orientation extremes; SQUARE covers
     *  2×2-ish shapes. Sections branch on tier rather than running one
     *  proportional formula that wastes space in one direction. */
    enum class Tier { STRIP, WIDE, SQUARE, TALL }

    internal fun tierOf(W: Float, bodyH: Float, scale: Float): Tier {
        val aspect = W / bodyH.coerceAtLeast(1f)
        return when {
            bodyH <= 110f * scale -> Tier.STRIP
            aspect >= 1.6f -> Tier.WIDE
            aspect <= 0.78f -> Tier.TALL
            else -> Tier.SQUARE
        }
    }

    /** Unambiguous countdown text — "4h 25m" can't be read as a clock
     *  time the way "4:25" could. */
    internal fun cdText(millis: Long): String =
        if (millis >= 3600_000)
            "%dh %02dm".format(millis / 3600_000,
                (millis % 3600_000) / 60_000)
        else "%dm".format(maxOf(1, millis / 60_000))

    /** Semantic field glyph. Kinds: cond (WMO via drawCondIcon), air, sea,
     *  wind, waves, swell, windwave, tideup, tidedn, next, cloud, uv, aqi,
     *  humid, vis, press, rain, sunrise, sunset, moon, moonrise, quake,
     *  sky, launch, kp. */
    private fun drawFieldIcon(c: Canvas, cx: Float, cy: Float, r: Float,
                            kind: String, x: Ctx, cell: Cell? = null) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind) {
            "cond" -> drawCondIcon(c, cx, cy, r, cell?.condCode,
                x.weather?.precipProbPct, x)
            "air" -> {   // thermometer
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.22f; p.strokeCap = Paint.Cap.ROUND
                c.drawLine(cx, cy - r * 0.85f, cx, cy + r * 0.35f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy + r * 0.6f, r * 0.42f, p)
            }
            "sea" -> {   // droplet
                p.color = x.accentC; p.style = Paint.Style.FILL
                val path = Path()
                path.moveTo(cx, cy - r * 0.9f)
                path.cubicTo(cx + r * 0.85f, cy + r * 0.05f,
                    cx + r * 0.7f, cy + r * 0.85f, cx, cy + r * 0.85f)
                path.cubicTo(cx - r * 0.7f, cy + r * 0.85f,
                    cx - r * 0.85f, cy + r * 0.05f, cx, cy - r * 0.9f)
                c.drawPath(path, p)
            }
            "wind" -> {  // arrow on the FROM direction
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.24f; p.strokeCap = Paint.Cap.ROUND
                val deg = x.weather?.windDirDeg
                if (deg != null) {
                    val rad = Math.toRadians(deg)
                    val ax = cx + (r * 0.75f * sin(rad)).toFloat()
                    val ay = cy - (r * 0.75f * cos(rad)).toFloat()
                    c.drawLine(cx - (ax - cx) * 0.5f, cy - (ay - cy) * 0.5f,
                        ax, ay, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(ax, ay, r * 0.3f, p)
                } else {
                    c.drawLine(cx - r * 0.5f, cy + r * 0.35f,
                        cx + r * 0.75f, cy - r * 0.5f, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(cx + r * 0.75f, cy - r * 0.5f, r * 0.3f, p)
                }
            }
            "waves", "swell", "windwave" -> {   // layered chevrons
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.2f; p.strokeCap = Paint.Cap.ROUND
                val rows = if (kind == "waves") 2 else 1
                val off = if (kind == "windwave") -0.15f else 0f
                for (k in 0 until rows) {
                    val yy = cy + (k - (rows - 1) / 2f) * r * 0.62f + off * r
                    c.drawArc(RectF(cx - r * 0.9f, yy - r * 0.5f,
                        cx - r * 0.1f, yy + r * 0.5f), 180f, -180f, false, p)
                    c.drawArc(RectF(cx - r * 0.1f, yy - r * 0.5f,
                        cx + r * 0.7f, yy + r * 0.5f), 180f, -180f, false, p)
                }
                if (kind == "windwave" || kind == "swell") {
                    p.strokeWidth = r * 0.16f
                    c.drawLine(cx - r * 0.3f, cy + r * 0.7f,
                        cx + r * 0.5f, cy + r * 0.7f, p)
                }
            }
            "tideup", "tidedn" -> {   // water level arrow
                val up = kind == "tideup"
                p.color = x.accentC; p.style = Paint.Style.FILL
                val dir = if (up) -1f else 1f
                val tri = Path()
                tri.moveTo(cx, cy + r * 0.8f * dir)
                tri.lineTo(cx - r * 0.55f, cy - r * 0.05f * dir)
                tri.lineTo(cx + r * 0.55f, cy - r * 0.05f * dir)
                tri.close()
                c.drawPath(tri, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.16f
                p.strokeCap = Paint.Cap.ROUND
                c.drawLine(cx - r * 0.8f, cy - r * 0.7f * dir,
                    cx + r * 0.8f, cy - r * 0.7f * dir, p)
            }
            "next" -> {  // clock-hand
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.18f; p.strokeCap = Paint.Cap.ROUND
                c.drawCircle(cx, cy, r * 0.8f, p)
                c.drawLine(cx, cy, cx, cy - r * 0.5f, p)
                c.drawLine(cx, cy, cx + r * 0.4f, cy, p)
            }
            "cloud" -> drawCondIcon(c, cx, cy, r, 3, null, x)
            // drawSun's rays reach ~1.95×r — scale down to fit the slot
            "uv" -> com.nicetide.tides.ui.CelestialIcons.drawSun(
                c, cx, cy, r * 0.46f, TideTokens.SUN, null)
            "aqi" -> {   // concentric haze dots
                p.style = Paint.Style.FILL
                p.color = x.dim(0.5f)
                c.drawCircle(cx, cy, r * 0.9f, p)
                p.color = x.accentC
                c.drawCircle(cx, cy, r * 0.5f, p)
            }
            "humid" -> { // droplet outline
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.16f
                val path = Path()
                path.moveTo(cx, cy - r * 0.9f)
                path.cubicTo(cx + r * 0.85f, cy + r * 0.05f,
                    cx + r * 0.7f, cy + r * 0.85f, cx, cy + r * 0.85f)
                path.cubicTo(cx - r * 0.7f, cy + r * 0.85f,
                    cx - r * 0.85f, cy + r * 0.05f, cx, cy - r * 0.9f)
                c.drawPath(path, p)
            }
            "vis" -> {   // fog lines
                p.color = x.dim(0.7f); p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.18f; p.strokeCap = Paint.Cap.ROUND
                for (k in -1..1)
                    c.drawLine(cx - r * 0.85f, cy + k * r * 0.5f,
                        cx + r * 0.85f, cy + k * r * 0.5f, p)
            }
            "press" -> { // barometer arc + needle
                p.color = x.accentC; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.16f; p.strokeCap = Paint.Cap.ROUND
                c.drawArc(RectF(cx - r * 0.85f, cy - r * 0.85f,
                    cx + r * 0.85f, cy + r * 0.85f), -180f, 180f, false, p)
                c.drawLine(cx, cy + r * 0.3f, cx + r * 0.45f, cy - r * 0.35f, p)
            }
            "rain" -> drawCondIcon(c, cx, cy, r, 61, null, x)
            "sunrise", "sunset" -> {
                com.nicetide.tides.ui.CelestialIcons.drawSunHorizon(
                    c, cx, cy, r * 0.62f, TideTokens.SUN,
                    rising = kind == "sunrise")
            }
            "moon", "moonrise" -> {
                val d = x.day
                com.nicetide.tides.ui.CelestialIcons.drawMoon(
                    c, cx, cy, r * 0.85f, d?.moonPhase, d?.moonIllumination,
                    litColor = x.textC, darkColor = x.dim(0.18f))
            }
            "quake" -> { // fault zigzag
                p.color = TideTokens.WARNING; p.style = Paint.Style.STROKE
                p.strokeWidth = r * 0.2f; p.strokeCap = Paint.Cap.ROUND
                p.strokeJoin = Paint.Join.ROUND
                val path = Path()
                path.moveTo(cx - r * 0.9f, cy - r * 0.6f)
                path.lineTo(cx - r * 0.2f, cy + r * 0.1f)
                path.lineTo(cx + r * 0.1f, cy - r * 0.15f)
                path.lineTo(cx + r * 0.9f, cy + r * 0.6f)
                c.drawPath(path, p)
            }
            "sky" -> com.nicetide.tides.ui.CelestialIcons.drawSpark(
                c, cx, cy, r * 0.9f, x.accentC)
            "launch" -> { // rocket: body + fins
                p.color = x.accentC; p.style = Paint.Style.FILL
                val body = Path()
                body.moveTo(cx, cy - r * 0.9f)
                body.quadTo(cx + r * 0.55f, cy - r * 0.2f,
                    cx + r * 0.4f, cy + r * 0.4f)
                body.lineTo(cx - r * 0.4f, cy + r * 0.4f)
                body.quadTo(cx - r * 0.55f, cy - r * 0.2f, cx, cy - r * 0.9f)
                c.drawPath(body, p)
                p.color = TideTokens.WARNING
                val flame = Path()
                flame.moveTo(cx - r * 0.25f, cy + r * 0.5f)
                flame.lineTo(cx, cy + r * 0.95f)
                flame.lineTo(cx + r * 0.25f, cy + r * 0.5f)
                c.drawPath(flame, p)
            }
            "kp" -> {    // geomagnetic bolt
                p.color = TideTokens.WARNING; p.style = Paint.Style.FILL
                val bolt = Path()
                bolt.moveTo(cx + r * 0.15f, cy - r * 0.85f)
                bolt.lineTo(cx - r * 0.4f, cy + r * 0.1f)
                bolt.lineTo(cx - r * 0.02f, cy + r * 0.1f)
                bolt.lineTo(cx - r * 0.15f, cy + r * 0.85f)
                bolt.lineTo(cx + r * 0.4f, cy - r * 0.1f)
                bolt.lineTo(cx + r * 0.02f, cy - r * 0.1f)
                bolt.close()
                c.drawPath(bolt, p)
            }
        }
    }

    /** Centered honest empty/sparse state — glyph + title + provenance.
     *  Used whenever a template has nothing to show so the surface looks
     *  designed rather than abandoned. */
    private fun drawEmpty(c: Canvas, x: Ctx, top: Float, W: Float, H: Float,
                          pad: Float, icon: String, title: String,
                          sub: String = "") {
        val bodyH = H - top
        val iconR = minOf(bodyH * 0.14f, pad * 1.6f)
        val titleP = mkPaint(x, min(bodyH * 0.10f, pad * 0.62f), x.textC,
            bold = true, align = Paint.Align.CENTER)
        val subP = mkPaint(x, titleP.textSize * 0.62f, x.subC,
            bold = false, align = Paint.Align.CENTER)
        val blockH = iconR * 2 + titleP.textSize * 1.3f +
            (if (sub.isNotEmpty()) subP.textSize * 1.5f else 0f)
        val cy0 = top + maxOf(pad * 0.4f, (bodyH - blockH) * 0.5f)
        drawFieldIcon(c, W / 2, cy0 + iconR, iconR, icon, x)
        c.drawText(ellipsize(title, titleP, W - pad * 2),
            W / 2, cy0 + iconR * 2 + titleP.textSize * 1.15f, titleP)
        if (sub.isNotEmpty())
            c.drawText(ellipsize(sub, subP, W - pad * 2), W / 2,
                cy0 + iconR * 2 + titleP.textSize * 1.15f +
                    subP.textSize * 1.5f, subP)
    }

    /** Per-hour precip-probability bar strip — real hourly data, not a
     *  decorative fill. Bar height encodes %; labels every ~3 h. */
    private fun drawPrecipBars(c: Canvas, x: Ctx, sx: Float, sy: Float,
                               sw: Float, sh: Float,
                               hours: List<com.nicetide.tides.data.WeatherHour>,
                               showLabels: Boolean = true) {
        val labH = if (showLabels) sh * 0.22f else 0f
        val barArea = sh - labH
        val n = hours.size.coerceAtLeast(1)
        val slot = sw / n
        val barW = slot * 0.62f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val labP = mkPaint(x, labH * 0.62f, x.dim(0.55f),
            bold = false, align = Paint.Align.CENTER)
        hours.forEachIndexed { i, h ->
            val pct = (h.precipProbPct ?: 0).coerceIn(0, 100)
            val bh = barArea * (pct / 100f)
            val bx = sx + i * slot + (slot - barW) / 2
            p.color = if (pct >= 40) x.accentC else x.dim(0.35f)
            // a 0% hour still gets a faint tick so the axis reads as data
            c.drawRoundRect(RectF(bx, sy + barArea - maxOf(bh, barArea * 0.03f),
                bx + barW, sy + barArea), barW * 0.3f, barW * 0.3f, p)
            if (showLabels && i % 3 == 0) {
                val t = Instant.ofEpochMilli(h.millis).atZone(x.offset).hour
                c.drawText(if (i == 0) "Now" else
                    if (x.timeFormat == "24") "%02d".format(t)
                    else "${((t + 11) % 12) + 1}${if (t < 12) "a" else "p"}",
                    sx + i * slot + slot / 2, sy + sh - labH * 0.15f, labP)
            }
        }
    }

    /** Area sparkline over an arbitrary hourly series (waves, temp…) —
     *  generalized from the countdown tide sparkline. */
    private fun drawHourlySpark(c: Canvas, x: Ctx, sx: Float, sy: Float,
                                sw: Float, sh: Float,
                                pts: List<Pair<Long, Double>>,
                                label: String? = null, xTicks: Boolean = false) {
        if (sh <= 4f || pts.size < 2) return
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        pts.forEach { lo = minOf(lo, it.second); hi = maxOf(hi, it.second) }
        if (hi <= lo) hi = lo + 1
        val t0 = pts.first().first; val t1 = pts.last().first
        val span = maxOf(1L, t1 - t0).toFloat()
        fun fy(v: Double) =
            sy + sh - sh * ((v - lo) / (hi - lo)).toFloat() * 0.85f - sh * 0.07f
        val path = Path(); val fill = Path()
        pts.forEachIndexed { i, (t, v) ->
            val px = sx + sw * (t - t0) / span
            val py = fy(v)
            if (i == 0) { path.moveTo(px, py)
                fill.moveTo(px, sy + sh); fill.lineTo(px, py) }
            else { path.lineTo(px, py); fill.lineTo(px, py) }
        }
        fill.lineTo(sx + sw, sy + sh); fill.close()
        c.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(x.accentC, 0.16f) })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.accentC; style = Paint.Style.STROKE
            strokeWidth = maxOf(2f, sh * 0.03f); strokeCap = Paint.Cap.ROUND })
        if (t0 <= x.now && x.now <= t1) {
            val nx = sx + sw * (x.now - t0) / span
            val nv = pts.minByOrNull { kotlin.math.abs(it.first - x.now) }
            if (nv != null) c.drawCircle(nx, fy(nv.second), sh * 0.05f + 1.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = TideTokens.NOW.toInt() })
        }
        val labP = mkPaint(x, min(sh * 0.16f, pad2(x) * 0.3f), x.subC,
            bold = false, align = Paint.Align.RIGHT)
        label?.let {
            c.drawText(it, sx + sw, sy + labP.textSize, labP) }
        if (xTicks) {
            val tickP = mkPaint(x, labP.textSize, x.dim(0.5f),
                bold = false, align = Paint.Align.CENTER)
            // a tick at each 6h boundary inside the range
            var t = t0
            while (t <= t1) {
                val hr = Instant.ofEpochMilli(t).atZone(x.offset).hour
                if (hr % 6 == 0) {
                    val px = sx + sw * (t - t0) / span
                    c.drawText(x.hr(t), px, sy + sh, tickP)
                }
                t += 3600_000L
            }
        }
    }

    private fun pad2(x: Ctx) = 11f * x.scale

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
            val t = cdText(cd)
            val tp = fitPaint(x, t, heroH * 0.60f, x.accentC, bold = true,
                maxW = W - pad * 2)
            c.drawText(t, pad, top + pad * 0.5f + tp.textSize * 1.05f, tp)
            val sub = "${x.hr(next.epochMillis)} · ${x.distM(next.heightMeters)}"
            val subP = paint(pad * 0.32f, x.subC)
            c.drawText(sub, pad,
                top + pad * 0.5f + tp.textSize * 1.05f + subP.textSize * 1.5f,
                subP)
            // the extremum after this one — fills the hero's right side on
            // wide widgets and answers "what does the tide do next"
            val idx = x.events.indexOf(next)
            val after = x.events.getOrNull(idx + 1)
            if (after != null) {
                val then = "then ${if (after.type == TideType.HIGH) "High" else "Low"} ${x.hr(after.epochMillis)}"
                c.drawText(then, W - pad,
                    top + pad * 0.5f + subP.textSize,
                    paint(subP.textSize, x.dim(0.55f),
                        align = Paint.Align.RIGHT))
            }
        } else if (!x.data.hasTides) {
            drawEmpty(c, x, top, W, H, pad, "tidedn",
                "No tide coverage", x.data.locationName.substringBefore(","))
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
            drawEmpty(c, x, top, W, H, pad, "tidedn",
                if (x.data.hasTides) "No upcoming events" else "No tide coverage",
                if (x.data.hasTides) "" else x.data.locationName.substringBefore(","))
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
            // the imminent event is the reason this widget exists — accent
            // bar + countdown so it can't be mistaken for a list row
            if (i == 0) {
                c.drawRoundRect(RectF(pad - pad * 0.18f, ry + rowH * 0.08f,
                    W - pad + pad * 0.18f, ry + rowH * 0.84f),
                    rowH * 0.18f, rowH * 0.18f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(x.accentC, 0.10f) })
                c.drawRoundRect(RectF(pad - pad * 0.18f, ry + rowH * 0.08f,
                    pad - pad * 0.18f + rowH * 0.09f, ry + rowH * 0.84f),
                    rowH * 0.04f, rowH * 0.04f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = x.accentC })
            }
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
            if (i == 0 && roomy) {
                val cd = TideMath.countdownTo(e, x.now)
                val cdTxt = "in ${TideMath.formatCountdown(cd)}"
                val cdP = paint(rowH * 0.30f, x.accentC,
                    align = Paint.Align.RIGHT)
                // only when it can't collide with the height digits
                if (W - pad - timeW - cdP.measureText(cdTxt) - rowH * 0.4f >
                    hx + hP.measureText(hTxt))
                    c.drawText(cdTxt, W - pad - timeW - rowH * 0.35f,
                        ry + rowH * 0.62f, cdP)
            }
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
        val bodyH = H - top - pad * 0.4f
        val tier = tierOf(W, bodyH, x.scale)
        val maxCols = ((W - pad * 2) / (30f * x.scale)).toInt().coerceAtLeast(1)
        val varId = x.config.chartVar
        val allHours = x.weather?.hourly
            ?.filter { it.millis > x.now - 3600_000 } ?: emptyList()
        if (allHours.isEmpty()) {
            drawEmpty(c, x, top, W, H, pad, "cond",
                "No hourly forecast", "weather feed unavailable")
            return
        }
        // strip tier: one vertically-centered row, everything else is waste
        if (tier == Tier.STRIP) {
            val hours = allHours.take(min(9, maxCols))
            drawHourRow(c, x, hours, pad, top, W - pad * 2, bodyH, varId,
                labRatio = 0.16f, firstIsNow = true)
            return
        }
        // sparkline band occupies the bottom; hour rows fill the rest.
        // Two rows of hours on tall widgets so vertical space earns data.
        val sparkH = (bodyH * 0.34f).coerceIn(28f * x.scale, bodyH * 0.45f)
        val rows = if (tier == Tier.TALL && allHours.size > 4) 2 else 1
        val rowH = (bodyH - sparkH) / rows
        allHours.take(rows * min(9, maxCols)).let { hours ->
            val per = (hours.size + rows - 1) / rows
            for (r in 0 until rows) {
                val slice = hours.drop(r * per).take(per)
                drawHourRow(c, x, slice, pad, top + r * rowH,
                    W - pad * 2, rowH, varId, labRatio = 0.15f,
                    firstIsNow = r == 0)
            }
        }
        // bottom band: the selected variable's 24h curve + precip bars —
        // honest data that used to be dead space
        val sparkTop = H - pad * 0.5f - sparkH
        val pts = allHours.take(min(24, allHours.size))
            .mapNotNull { h -> varValue(varId, h)?.let { h.millis to it } }
        val sLabP = mkPaint(x, min(sparkH * 0.14f, pad * 0.3f), x.dim(0.55f),
            bold = false, align = Paint.Align.RIGHT)
        c.drawText((WidgetConfig.CHART_VARS[varId] ?: varId)
            .uppercase(Locale.US) + " · 24H", W - pad,
            sparkTop + sLabP.textSize, sLabP)
        drawHourlySpark(c, x, pad, sparkTop + sLabP.textSize * 1.3f,
            W - pad * 2, sparkH * 0.60f, pts)
        drawPrecipBars(c, x, pad, sparkTop + sparkH * 0.78f,
            W - pad * 2, sparkH * 0.22f, allHours.take(12), showLabels = false)
    }

    /** One row of hour cells: time · condition glyph · value · sub. */
    private fun drawHourRow(
        c: Canvas, x: Ctx,
        hours: List<com.nicetide.tides.data.WeatherHour>,
        pad: Float, rowTop: Float, rowW: Float, rowH: Float,
        varId: String, labRatio: Float, firstIsNow: Boolean,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        if (hours.isEmpty() || rowH <= 8f) return
        val colW = rowW / hours.size
        val labP = paint(min(colW * 0.34f, rowH * labRatio), x.dim(0.55f))
        val vP = paint(min(colW, rowH * 0.5f) * 0.30f, x.textC, bold = true,
            align = Paint.Align.CENTER)
        val iconR = min(colW * 0.22f,
            (rowH - labP.textSize * 2.2f - vP.textSize) * 0.34f)
        val showIcon = iconR >= 5f * x.scale
        val blockH = labP.textSize + (if (showIcon) iconR * 2.3f else 0f) +
            vP.textSize * 1.15f + labP.textSize * 1.3f
        val rowY = rowTop + maxOf(0f, (rowH - blockH) * 0.45f)
        hours.forEachIndexed { i, h ->
            val cx = pad + i * colW + colW / 2
            val isNow = i == 0 && firstIsNow
            val t = Instant.ofEpochMilli(h.millis).atZone(x.offset).hour
            val tTxt = if (isNow) "Now" else if (x.timeFormat == "24")
                "%02d".format(t) else "${((t + 11) % 12) + 1}${if (t < 12) "a" else "p"}"
            c.drawText(tTxt, cx, rowY + labP.textSize,
                paint(labP.textSize, if (isNow) x.accentC else x.dim(0.55f),
                    bold = isNow, align = Paint.Align.CENTER))
            var y = rowY + labP.textSize * 1.15f
            if (showIcon) {
                drawCondIcon(c, cx, y + iconR, iconR,
                    h.code, h.precipProbPct, x)
                y += iconR * 2.3f
            }
            val (vTxt, sTxt) = hourVar(varId, h, x)
            c.drawText(ellipsize(vTxt, vP, colW * 0.96f), cx,
                y + vP.textSize * 0.95f, vP)
            if (sTxt.isNotEmpty()) {
                c.drawText(ellipsize(sTxt,
                    paint(labP.textSize, x.subC, align = Paint.Align.CENTER),
                    colW * 0.96f), cx, y + vP.textSize * 0.95f +
                        labP.textSize * 1.3f,
                    paint(labP.textSize, x.subC, align = Paint.Align.CENTER))
            }
        }
    }

    // ---------- rain outlook ----------
    /** Hero precip % + mm expected + an hourly probability strip — the
     *  question this widget answers is "when will it rain", so the chart
     *  leads and the now-stats support it. */
    private fun renderRain(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val w = x.weather
        val bodyH = H - top - pad * 0.4f
        val tier = tierOf(W, bodyH, x.scale)
        val hours = w?.hourly?.filter { it.millis > x.now - 3600_000 }
            ?.take(12) ?: emptyList()
        val pct = w?.precipProbPct
        val mmToday = w?.daily?.firstOrNull()?.precipMm ?: w?.precipMm
        val firstRain = hours.firstOrNull { (it.precipProbPct ?: 0) >= 40 }
        if (w == null) {
            drawEmpty(c, x, top, W, H, pad, "rain",
                "No precipitation data", "weather feed unavailable")
            return
        }
        val wet = hours.any { (it.precipProbPct ?: 0) >= 40 }
        if (tier == Tier.STRIP) {
            val iconR = bodyH * 0.30f
            val cy = top + bodyH * 0.5f
            if (wet) drawCondIcon(c, pad + iconR, cy, iconR, 61, pct, x)
            else drawFieldIcon(c, pad + iconR, cy, iconR, "humid", x)
            var sx = pad + iconR * 2.4f
            val vP = paint(bodyH * 0.40f, x.textC, bold = true)
            c.drawText(pct?.let { "$it%" } ?: "—", sx, cy + vP.textSize * 0.35f, vP)
            sx += vP.measureText(pct?.let { "$it%" } ?: "—") + pad * 0.3f
            val subP = paint(bodyH * 0.20f, x.subC)
            c.drawText(listOfNotNull(
                    mmToday?.takeIf { it > 0 }?.let { "%.1f mm today".format(it) },
                    firstRain?.let { "rain ~${x.hr(it.millis)}" }
                        ?: "dry next ${hours.size}h")
                .joinToString(" · "), sx, cy + subP.textSize * 0.3f, subP)
            return
        }
        // hero: icon + probability + expected accumulation + first-wet hour
        val heroH = bodyH * 0.42f
        val iconR = min(heroH * 0.38f, pad * 2.0f)
        if (wet) drawCondIcon(c, pad + iconR, top + heroH * 0.46f, iconR,
            61, pct, x)
        else drawFieldIcon(c, pad + iconR, top + heroH * 0.46f, iconR,
            "humid", x)
        val tx = pad + iconR * 2.5f
        val vP = paint(heroH * 0.62f, x.textC, bold = true)
        c.drawText(pct?.let { "$it%" } ?: "—",
            tx, top + heroH * 0.14f + vP.textSize * 0.9f, vP)
        val subP = paint(min(heroH * 0.16f, pad * 0.40f), x.subC)
        c.drawText(listOfNotNull(
                "chance now",
                mmToday?.takeIf { it > 0 }?.let { "%.1f mm today".format(it) })
            .joinToString(" · "), tx,
            top + heroH * 0.14f + vP.textSize * 0.9f + subP.textSize * 1.35f,
            subP)
        if (!wet) {
            // dry stretch: the honest answer centered in the space the
            // bars would have wasted
            val sumP = paint(min(bodyH * 0.10f, pad * 0.5f), x.dim(0.7f),
                align = Paint.Align.CENTER)
            c.drawText("dry for the next ${hours.size} h", W / 2,
                top + heroH + (H - top - heroH) * 0.42f, sumP)
            val sub2 = paint(sumP.textSize * 0.62f, x.dim(0.45f),
                align = Paint.Align.CENTER)
            c.drawText("max chance ${hours.maxOf { it.precipProbPct ?: 0 }}%",
                W / 2, top + heroH + (H - top - heroH) * 0.42f +
                    sub2.textSize * 1.5f, sub2)
            return
        }
        // right side of the hero: the honest summary line
        val sumP = paint(min(heroH * 0.17f, pad * 0.42f), x.dim(0.7f),
            align = Paint.Align.RIGHT)
        c.drawText("next likely rain ${x.hr(firstRain!!.millis)}",
            W - pad, top + sumP.textSize * 1.6f, sumP)
        // bottom: per-hour probability bars — the real answer to "when"
        val barsTop = top + heroH + pad * 0.2f
        val labP = paint(min(pad * 0.30f, (H - barsTop) * 0.14f), x.dim(0.55f))
        c.drawText("RAIN CHANCE · NEXT ${hours.size}H", pad,
            barsTop + labP.textSize, labP)
        drawPrecipBars(c, x, pad, barsTop + labP.textSize * 1.6f,
            W - pad * 2, H - pad * 0.5f - barsTop - labP.textSize * 1.6f, hours)
    }

    // ---------- surf & marine ----------
    /** Wave hero + swell/wind-wave split + a 24 h wave-height curve.
     *  Marine adds the next-tide line surfers actually launch on. */
    private fun renderSurf(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
        marine: Boolean,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val w = x.weather
        val bodyH = H - top - pad * 0.4f
        val tier = tierOf(W, bodyH, x.scale)
        if (w == null) {
            drawEmpty(c, x, top, W, H, pad, "waves",
                "No marine forecast", "weather feed unavailable")
            return
        }
        val waveTxt = x.distM(w.waveHeightM) ?: "—"
        val waveSub = listOfNotNull(compass(w.waveDirDeg),
            w.wavePeriodS?.let { "${it.roundToInt()} s" }).joinToString(" · ")
        if (tier == Tier.STRIP) {
            val iconR = bodyH * 0.28f
            val cy = top + bodyH * 0.5f
            drawFieldIcon(c, pad + iconR, cy, iconR, "waves", x)
            val vP = paint(bodyH * 0.36f, x.textC, bold = true)
            c.drawText(waveTxt, pad + iconR * 2.4f, cy + vP.textSize * 0.35f, vP)
            val subP = paint(bodyH * 0.19f, x.subC)
            c.drawText(listOfNotNull(waveSub.ifEmpty { null },
                    w.swellHeightM?.let { "swell ${x.distM(it)}" },
                    w.waterTempC?.let { "sea ${x.temp(it)}" })
                .joinToString("  ·  "),
                pad + iconR * 2.4f + vP.measureText(waveTxt) + pad * 0.3f,
                cy + subP.textSize * 0.3f, subP)
            return
        }
        // hero: wave glyph + height + period/direction + secondary stats
        val heroH = bodyH * 0.40f
        val iconR = min(heroH * 0.34f, pad * 1.9f)
        drawFieldIcon(c, pad + iconR, top + heroH * 0.44f, iconR, "waves", x)
        val tx = pad + iconR * 2.5f
        val vP = paint(heroH * 0.55f, x.textC, bold = true)
        c.drawText(waveTxt, tx, top + heroH * 0.10f + vP.textSize * 0.9f, vP)
        val subP = paint(min(heroH * 0.17f, pad * 0.40f), x.subC)
        c.drawText(listOfNotNull(waveSub.ifEmpty { null },
                w.windKmh?.let { "wind ${x.speed(it)} ${compass(w.windDirDeg) ?: ""}".trim() })
            .joinToString(" · "), tx,
            top + heroH * 0.10f + vP.textSize * 0.9f + subP.textSize * 1.35f,
            subP)
        // right: sea temp + (marine) next tide
        val rP = paint(min(heroH * 0.17f, pad * 0.40f), x.dim(0.7f),
            align = Paint.Align.RIGHT)
        val rLines = mutableListOf<String>()
        w.waterTempC?.let { rLines += "sea ${x.temp(it)}" }
        if (marine) x.next?.let {
            rLines += "${if (it.type == TideType.HIGH) "High" else "Low"} ${x.hr(it.epochMillis)}"
        }
        rLines.forEachIndexed { i, s ->
            c.drawText(s, W - pad, top + rP.textSize * (1.3f + i * 1.45f), rP)
        }
        // component comparison bars: SWELL vs WIND WAVES — two honest bars
        val barsTop = top + heroH
        val barH = bodyH * 0.11f
        val comps = listOf(
            Triple("SWELL", w.swellHeightM, w.swellDirDeg),
            Triple("WIND WAVES", w.windWaveHeightM, w.windWaveDirDeg))
        val maxM = maxOf(0.1, comps.mapNotNull { it.second }.maxOrNull() ?: 0.1)
        val blP = paint(min(barH * 0.42f, pad * 0.30f), x.dim(0.6f))
        comps.forEachIndexed { i, (name, m, dir) ->
            val by = barsTop + i * (barH + barH * 0.30f)
            c.drawText(name, pad, by + blP.textSize, blP)
            val valP = paint(blP.textSize, x.textC, align = Paint.Align.RIGHT)
            val valTxt = m?.let { x.distM(it) + (dir?.let { d ->
                " ${compass(d)}" } ?: "") } ?: "—"
            val bx = pad + blP.measureText("WIND WAVES") + pad * 0.35f
            val bw = W - pad - bx - valP.measureText(valTxt) - pad * 0.4f
            c.drawRoundRect(RectF(bx, by, bx + bw, by + barH * 0.52f),
                barH * 0.26f, barH * 0.26f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = x.dim(0.12f) })
            if (m != null) {
                c.drawRoundRect(RectF(bx, by,
                    bx + bw * (m / maxM).toFloat().coerceIn(0f, 1f),
                    by + barH * 0.52f), barH * 0.26f, barH * 0.26f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (i == 0) x.accentC else x.dim(0.5f) })
            }
            c.drawText(valTxt, W - pad, by + barH * 0.44f,
                if (m != null) valP
                else paint(blP.textSize, x.subC, align = Paint.Align.RIGHT))
        }
        // bottom: 24h wave-height curve
        val sparkTop = barsTop + 2 * (barH + barH * 0.30f) + pad * 0.15f
        val pts = w.hourly.filter { it.millis > x.now - 3600_000 }
            .take(24).mapNotNull { h ->
                h.waveHeightM?.let { h.millis to it } }
        drawHourlySpark(c, x, pad, sparkTop, W - pad * 2,
            H - pad * 0.5f - sparkTop, pts, label = "WAVES · 24H")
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
        val tier = tierOf(W, bodyH, x.scale)
        val dayP = paint(min(colW * 0.28f, bodyH * 0.15f), x.dim(0.7f),
            align = Paint.Align.CENTER)
        val hiP = paint(min(colW * 0.30f, bodyH * 0.16f), x.textC,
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
        // extra rows when the widget is tall: lo→hi range bar + precip %
        val extraH = if (tier == Tier.STRIP) 0f else
            min(bodyH * 0.22f, dayP.textSize * 2.2f)
        val iconR = min(colW * 0.24f, (bodyH - textH - extraH) * 0.30f)
        val blockH = dayP.textSize * 1.35f + iconR * 2 +
            hiP.textSize * 1.05f + loP.textSize * 1.1f + extraH
        val startY = top + maxOf(0f, (bodyH - blockH) * 0.42f)
        val weekLo = show.mapNotNull { it.loC }.minOrNull()
        val weekHi = show.mapNotNull { it.hiC }.maxOrNull()
        val today = LocalDate.now(x.offset).toString()
        show.forEachIndexed { i, d ->
            val cx = pad + i * colW + colW / 2
            val label = if (d.date == today) "Today" else runCatching {
                LocalDate.parse(d.date).dayOfWeek.getDisplayName(
                    java.time.format.TextStyle.SHORT, Locale.US)
            }.getOrNull() ?: "—"
            c.drawText(label, cx, startY + dayP.textSize, dayP)
            val icY = startY + dayP.textSize * 1.35f + iconR
            drawCondIcon(c, cx, icY, iconR, d.code, d.precipProbPct, x)
            val (hi, lo) = temps[i]
            val hiBase = icY + iconR + hiP.textSize * 1.05f
            c.drawText(hi, cx, hiBase, hiP)
            var y = hiBase + loP.textSize * 1.1f
            c.drawText(lo, cx, y, loP)
            if (extraH > 0f) {
                // temp-range segment vs the week's overall lo→hi
                y += dayP.textSize * 0.7f
                val barW = colW * 0.62f; val barH = dayP.textSize * 0.30f
                val bx = cx - barW / 2
                c.drawRoundRect(RectF(bx, y, bx + barW, y + barH),
                    barH / 2, barH / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = x.dim(0.14f) })
                val loC = d.loC; val hiC = d.hiC
                if (loC != null && hiC != null && weekLo != null &&
                    weekHi != null && weekHi > weekLo) {
                    val s = ((loC - weekLo) / (weekHi - weekLo)).toFloat()
                    val e = ((hiC - weekLo) / (weekHi - weekLo)).toFloat()
                    c.drawRoundRect(RectF(bx + barW * s, y,
                        bx + barW * e, y + barH), barH / 2, barH / 2,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = x.accentC })
                }
                // precip % — the row users actually check on a forecast
                val pp = d.precipProbPct
                if (pp != null && pp >= 15) {
                    val ppP = paint(dayP.textSize * 0.95f,
                        if (pp >= 40) x.accentC else x.dim(0.55f),
                        align = Paint.Align.CENTER)
                    c.drawText("$pp%", cx, y + barH + ppP.textSize * 1.5f, ppP)
                }
            }
        }
    }

    /** Weather-condition glyph — sun / partly / cloud / fog / rain / snow /
     *  storm. WMO `weather_code` first; precip probability is the honest
     *  fallback when the daily feed didn't ship a code. */
    private fun drawCondIcon(
        c: Canvas, cx: Float, cy: Float, r: Float,
        code: Int?, precipProbPct: Int?, x: Ctx,
    ) {
        val kind = when (sceneKindFor(code, precipProbPct)) {
            SkyScene.CLEAR -> "sun"
            SkyScene.PARTLY -> "partly"
            SkyScene.CLOUD -> "cloud"
            SkyScene.FOG -> "fog"
            SkyScene.RAIN -> "rain"
            SkyScene.SNOW -> "snow"
            SkyScene.STORM -> "storm"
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
        // hour ticks every 6h when there's room — the curve means nothing
        // without a time reference
        if (chartH > pad * 1.4f) {
            val tickP = paint(labP.textSize * 0.9f, x.dim(0.45f),
                align = Paint.Align.CENTER)
            val t0 = vals.first().first; val t1 = vals.last().first
            var t = t0
            while (t <= t1) {
                if (Instant.ofEpochMilli(t).atZone(x.offset).hour % 6 == 0) {
                    val px = pad + (W - pad * 2) *
                        ((t - t0).toFloat() / maxOf(1, t1 - t0))
                    if (px > pad + tickP.measureText("00:00") &&
                        px < W - pad - tickP.measureText("00:00"))
                        c.drawText(x.hr(t), px,
                            chartTop + chartH + tickP.textSize * 0.9f, tickP)
                }
                t += 3600_000L
            }
        }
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
        val d = x.day
        val labP = paint(min(half * 0.15f, avail * 0.075f), x.dim(0.55f))
        val vP = fitPaint(x, "↑ 00:00", min(half * 0.24f, avail * 0.13f),
            x.textC, bold = true, maxW = half * 0.96f)
        val subP = paint(labP.textSize * 1.05f, x.dim(0.55f))
        // glyph sits inside its column at the top, text rows below —
        // sized so the sun's 1.95×r ray extent can't bleed into the
        // neighbouring column
        val sunR = min(half * 0.16f, avail * 0.075f)
        val moonR = min(half * 0.20f, avail * 0.11f)
        val iconTopR = maxOf(sunR * 2.0f, moonR)
        val blockH = labP.textSize + iconTopR * 1.5f +
            vP.textSize * 2.2f + subP.textSize * 1.6f
        val y0 = top + maxOf(0f, (avail - blockH) * 0.42f)
        // ---- Sun column ----
        c.drawText("SUN", pad, y0 + labP.textSize, labP)
        com.nicetide.tides.ui.CelestialIcons.drawSun(c,
            pad + half * 0.55f, y0 + labP.textSize + sunR * 1.1f, sunR,
            TideTokens.SUN, null)
        var y = y0 + labP.textSize + iconTopR * 1.5f
        c.drawText(d?.sunrise?.let { "↑ ${x.hr(it)}" } ?: "—",
            pad, y + vP.textSize * 0.8f, vP)
        c.drawText(d?.sunset?.let { "↓ ${x.hr(it)}" } ?: "—",
            pad, y + vP.textSize * 2.0f, vP)
        val dayLen = if (d?.sunrise != null && d.sunset != null)
            "${(d.sunset - d.sunrise) / 3600_000}h ${((d.sunset - d.sunrise) % 3600_000) / 60_000}m"
        else "—"
        c.drawText(ellipsize("daylight $dayLen", subP, half * 0.96f),
            pad, y + vP.textSize * 2.0f + subP.textSize * 1.6f, subP)
        // ---- Moon column ----
        val mx = pad + half
        c.drawText("MOON", mx, y0 + labP.textSize, labP)
        com.nicetide.tides.ui.CelestialIcons.drawMoon(c,
            mx + half * 0.55f, y0 + labP.textSize + moonR * 0.9f, moonR,
            d?.moonPhase, d?.moonIllumination,
            litColor = x.textC, darkColor = x.dim(0.18f))
        c.drawText(d?.moonIllumination?.let { "${(it * 100).roundToInt()}%" }
            ?: "—", mx, y + vP.textSize * 0.8f, vP)
        val phP = fitPaint(x, d?.moonPhase?.displayName ?: "—",
            labP.textSize * 1.3f, x.textC, bold = false, maxW = half * 0.96f)
        c.drawText(ellipsize(d?.moonPhase?.displayName ?: "—",
            phP, half * 0.96f), mx, y + vP.textSize * 2.0f, phP)
        val moonTimes = listOfNotNull(
            d?.moonrise?.let { "↑ ${x.hr(it)}" },
            d?.moonset?.let { "↓ ${x.hr(it)}" }).joinToString("  ")
            .ifEmpty { "—" }
        val mtP = fitPaint(x, moonTimes, labP.textSize * 1.05f,
            x.dim(0.55f), bold = false, maxW = half * 0.96f)
        c.drawText(ellipsize(moonTimes, mtP, half * 0.96f),
            mx, y + vP.textSize * 2.0f + mtP.textSize * 1.6f, mtP)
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
        val labP = paint(min(colW * 0.30f, (H - top) * 0.13f), x.dim(0.55f))
        val bodyH = H - top - pad * 0.4f
        val tier = tierOf(W, bodyH, x.scale)
        // today's rise/set line rides under the strip when there's height
        val footH = if (tier == Tier.STRIP) 0f else labP.textSize * 1.6f
        val r = min(colW, bodyH - footH) * 0.26f
        // block = day label + disc + illum% (+ footer) — centered as a unit
        val blockH = labP.textSize * 1.2f + r * 2 + labP.textSize * 1.6f + footH
        val y0 = top + maxOf(0f, (bodyH - blockH) * 0.45f)
        val cy = y0 + labP.textSize * 1.2f + r
        days.forEachIndexed { i, d ->
            val cx = pad + i * colW + colW / 2
            val illum = (d.moonIllumination ?: 0.0).coerceIn(0.0, 1.0)
            // real phase shape — waxing/waning terminator, not a clip hack
            com.nicetide.tides.ui.CelestialIcons.drawMoon(
                c, cx, cy, r, d.moonPhase, d.moonIllumination,
                litColor = x.textC, darkColor = x.dim(0.18f))
            val dayName = LocalDate.parse(d.date).format(
                DateTimeFormatter.ofPattern("EEE", Locale.US))
            c.drawText(if (i == 0) "Now" else dayName, cx,
                y0 + labP.textSize, paint(labP.textSize,
                    if (i == 0) x.accentC else x.dim(0.55f), bold = i == 0,
                    align = Paint.Align.CENTER))
            c.drawText("${(illum * 100).roundToInt()}%", cx,
                cy + r + labP.textSize * 1.6f,
                paint(labP.textSize, x.subC, align = Paint.Align.CENTER))
        }
        if (footH > 0f) {
            val d0 = days.first()
            val times = listOfNotNull(
                d0.moonrise?.let { "↑ ${x.hr(it)}" },
                d0.moonset?.let { "↓ ${x.hr(it)}" }).joinToString("   ")
            if (times.isNotEmpty())
                c.drawText(times, W / 2, cy + r + labP.textSize * 1.6f +
                    labP.textSize * 1.5f,
                    paint(labP.textSize, x.dim(0.6f),
                        align = Paint.Align.CENTER))
        }
    }

    // ---------- celestial events ----------
    private fun renderEvents(
        c: Canvas, x: Ctx, top: Float, W: Float, H: Float, pad: Float,
    ) {
        fun paint(px: Float, color: Int, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) =
            mkPaint(x, px, color, bold, align)
        val rows = mutableListOf<Triple<String, String, String>>()
        x.day?.let { d ->
            com.nicetide.tides.data.SkyEvents.upcoming(
                LocalDate.parse(d.date), 3).forEach { e ->
                    rows += Triple(e.name, e.date.format(
                        DateTimeFormatter.ofPattern("MMM d", Locale.US)), "sky")
                }
        }
        x.extra.launches.take(2).forEach { l ->
            rows += Triple("${l.name.substringAfter(" | ")} · ${l.siteLabel}",
                relUntil(l.netMillis, x.now), "launch")
        }
        x.extra.swx?.let { sw ->
            if (sw.kp >= 5) rows += Triple("Geomagnetic storm ${sw.gScale}",
                "now", "kp")
            else if (sw.forecastMaxKp >= 5)
                rows += Triple("Storm watch Kp ${"%.0f".format(sw.forecastMaxKp)}",
                    "3-day", "kp")
        }
        if (rows.isEmpty()) {
            drawEmpty(c, x, top, W, H, pad, "sky", "No upcoming events",
                "sky · launches · space weather")
            return
        }
        val maxRows = ((H - top - pad * 0.3f) / (pad * 0.85f)).toInt()
            .coerceAtLeast(1)
        val rowH = min((H - top - pad * 0.3f) / rows.size, pad * 3.0f)
        rows.take(min(6, maxRows)).forEachIndexed { i, (name, when_, icon) ->
            val ry = top + rowH * i
            val iconR = rowH * 0.20f
            drawFieldIcon(c, pad + iconR, ry + rowH * 0.44f, iconR, icon, x)
            c.drawText(ellipsize(name, paint(rowH * 0.40f, x.textC),
                W * 0.66f), pad + iconR * 2.6f, ry + rowH * 0.62f,
                paint(rowH * 0.40f, x.textC))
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
        // name / meta / icon / tint
        val rows = mutableListOf<EnvRow>()
        x.data.advisories.take(2).forEach { a ->
            rows += EnvRow(a.event, "alert",
                "sky", TideTokens.WARNING.toInt())
        }
        x.extra.storms.take(2).forEach { s ->
            rows += EnvRow("${s.label} ${s.name}",
                "${s.windKt} kt", "kp", TideTokens.WARNING.toInt())
        }
        x.extra.quakes.take(2).forEach { q ->
            rows += EnvRow("M%.1f earthquake".format(q.mag),
                "${qDist(q, x)} · ${ago(q.timeMillis, x.now)}",
                "quake", x.textC)
        }
        x.extra.launches.take(1).forEach { l ->
            rows += EnvRow("Launch: ${l.name.substringAfter(" | ")}",
                relUntil(l.netMillis, x.now), "launch", x.accentC)
        }
        x.extra.swx?.let { sw ->
            if (sw.kp >= 5) rows += EnvRow("Geomagnetic ${sw.gScale}",
                "Kp %.0f".format(sw.kp), "kp", TideTokens.WARNING.toInt())
        }
        if (rows.isEmpty()) {
            drawEmpty(c, x, top, W, H, pad, "sky",
                "No active events nearby",
                x.next?.let {
                    "Next tide: ${if (it.type == TideType.HIGH) "High" else "Low"} ${x.hr(it.epochMillis)}"
                } ?: "alerts · storms · quakes · launches")
            return
        }
        val maxRows = ((H - top - pad * 0.3f) / (pad * 0.85f)).toInt()
            .coerceAtLeast(1)
        val rowH = min((H - top - pad * 0.3f) / rows.size, pad * 3.0f)
        val shown = rows.take(min(6, maxRows))
        // sparse coverage centers its rows as a block instead of parking
        // one line at the top and leaving a void beneath
        val blockTop = top + maxOf(0f,
            (H - top - pad * 0.5f - shown.size * rowH) * 0.38f)
        shown.forEachIndexed { i, r ->
            val ry = blockTop + rowH * i
            val iconR = rowH * 0.20f
            drawFieldIcon(c, pad + iconR, ry + rowH * 0.44f, iconR, r.icon, x)
            c.drawText(ellipsize(r.name, paint(rowH * 0.38f, x.textC),
                W * 0.62f), pad + iconR * 2.6f, ry + rowH * 0.62f,
                paint(rowH * 0.38f, r.tint))
            c.drawText(r.meta, W - pad, ry + rowH * 0.62f,
                paint(rowH * 0.34f, x.subC, align = Paint.Align.RIGHT))
        }
        // sparse coverage gets one honest footer line instead of a void
        if (shown.size < 3 && H - top - shown.size * rowH > pad * 1.2f) {
            c.drawText("otherwise quiet — no advisories, storms or quakes",
                pad, H - pad * 0.5f,
                paint(min(pad * 0.30f, (H - top) * 0.10f), x.dim(0.5f)))
        }
    }

    private class EnvRow(val name: String, val meta: String,
                         val icon: String, val tint: Int)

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
            drawEmpty(c, x, top, W, H, pad, "quake",
                "No M4+ within 800 km", "past 7 days · USGS/EMSC")
            return
        }
        val rowH = min((H - top - pad * 0.3f) / qs.size, pad * 3.0f)
        val blockTop = top + maxOf(0f,
            (H - top - pad * 0.8f - qs.size * rowH) * 0.38f)
        qs.forEachIndexed { i, q ->
            val ry = blockTop + rowH * i
            val magColor = when {
                q.mag >= 6 -> 0xFFFF5252.toInt(); q.mag >= 5 -> TideTokens.WARNING.toInt()
                else -> x.accentC
            }
            // dot radius scales with magnitude — severity at a glance
            val dotR = rowH * (0.10f +
                ((q.mag - 4) / 4).coerceIn(0.0, 1.0).toFloat() * 0.14f)
            c.drawCircle(pad + rowH * 0.3f, ry + rowH * 0.44f, dotR,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = magColor })
            c.drawText("M%.1f".format(q.mag), pad + rowH * 0.72f,
                ry + rowH * 0.62f, paint(rowH * 0.42f, magColor, bold = true))
            var placeTxt = q.place
            if (q.tsunami > 0) placeTxt += " · TSUNAMI"
            c.drawText(ellipsize(placeTxt, paint(rowH * 0.34f, x.subC), W * 0.40f),
                pad + rowH * 0.72f + paint(rowH * 0.42f, magColor, bold = true)
                    .measureText("M%.1f".format(q.mag)) + rowH * 0.25f,
                ry + rowH * 0.62f, paint(rowH * 0.34f, x.subC))
            val meta = buildList {
                add(qDist(q, x)); add(ago(q.timeMillis, x.now))
                if (q.depthKm > 0) add("%.0f km deep".format(q.depthKm))
            }.joinToString(" · ")
            c.drawText(meta, W - pad, ry + rowH * 0.62f,
                paint(rowH * 0.34f, x.subC, align = Paint.Align.RIGHT))
        }
        c.drawText("USGS / EMSC", W - pad, H - pad * 0.4f,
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
        val bodyH = H - top - pad * 0.4f
        // reserve the bottom direction-shift strip FIRST — the dial used
        // to claim the space and the strip silently vanished at 4×2
        val hours = x.weather?.hourly?.filter { it.millis > x.now - 3600_000 }
            ?.take(min(6, ((W - pad * 2) / (26f * x.scale)).toInt()
                .coerceAtLeast(1))) ?: emptyList()
        val stripH = if (hours.isNotEmpty()) pad * 1.3f else 0f
        val dialH = bodyH - stripH
        val dialD = min(W * 0.44f, dialH)
        val cx = pad + dialD / 2
        val cy = top + (dialH - dialD) * 0.45f + dialD / 2
        val r = dialD / 2
        // compass ring + cardinal ticks
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.dim(0.12f); style = Paint.Style.STROKE; strokeWidth = r * 0.05f })
        val nP = paint(pad * 0.26f, x.dim(0.6f), align = Paint.Align.CENTER)
        c.drawText("N", cx, cy - r + nP.textSize * 1.1f, nP)
        // needle — direction the wind comes FROM, pointing outward
        w?.windDirDeg?.let { deg ->
            val rad = Math.toRadians(deg)
            val nx = cx + (r * 0.72f * sin(rad)).toFloat()
            val ny = cy - (r * 0.72f * cos(rad)).toFloat()
            c.drawLine(cx, cy, nx, ny, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.accentC; strokeWidth = r * 0.09f; strokeCap = Paint.Cap.ROUND })
            c.drawCircle(nx, ny, r * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = x.accentC })
        }
        // hub matches the needle — a contrasting center dot used to read
        // as a second arrowhead pointing the wrong way
        c.drawCircle(cx, cy, r * 0.06f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = x.accentC })
        // speed inside the dial when it's big enough — the right column
        // then carries gusts+direction instead of repeating the number
        val inDial = r > pad * 0.9f
        if (inDial) {
            val sP = fitPaint(x, x.speed(w?.windKmh) ?: "—", r * 0.40f,
                x.textC, bold = true, maxW = r * 1.15f)
            c.drawText(ellipsize(x.speed(w?.windKmh) ?: "—", sP, r * 1.15f),
                cx, cy + sP.textSize * 1.45f, sP)
        }
        // right side: gust + direction cells, centered as a block
        val rx = pad + dialD + pad * 0.5f
        val colW = W - rx - pad
        val labP = paint(min(colW * 0.18f, dialH * 0.10f), x.dim(0.55f))
        val (headLab, headVal) = if (inDial)
            "GUSTS" to (x.speed(w?.gustKmh) ?: "—")
        else "WIND" to (x.speed(w?.windKmh) ?: "—")
        val vP = fitPaint(x, headVal,
            min(colW * 0.38f, dialH * 0.22f), x.textC, bold = true,
            maxW = colW * 0.98f)
        val subP = paint(labP.textSize * 1.15f, x.subC)
        val subLines = listOfNotNull(
            compass(w?.windDirDeg)?.let { "from $it" },
            if (!inDial) w?.gustKmh?.let { "gusts ${x.speed(it)}" }
            else null)
        val blockH = labP.textSize + vP.textSize * 1.25f +
            subP.textSize * 1.55f * subLines.size
        var ry = top + maxOf(0f, (dialH - blockH) * 0.42f) + labP.textSize
        c.drawText(headLab, rx, ry, labP)
        ry += vP.textSize * 1.25f
        c.drawText(ellipsize(headVal, vP, colW * 0.98f), rx, ry, vP)
        subLines.forEach {
            ry += subP.textSize * 1.55f
            c.drawText(it, rx, ry, subP)
        }
        // bottom strip: next hours' direction shifts — space was reserved
        // up front so it can't be clipped off by the dial
        if (hours.isEmpty()) return
        val stripY = top + dialH + pad * 0.20f
        val arrowR = stripH * 0.30f
        val sLabP = paint(stripH * 0.30f, x.dim(0.5f),
            align = Paint.Align.CENTER)
        val colW2 = (W - pad * 2) / hours.size
        hours.forEachIndexed { i, h ->
            val hx = pad + i * colW2 + colW2 / 2
            h.windDirDeg?.let { deg ->
                val rad = Math.toRadians(deg)
                val ax = hx + (arrowR * sin(rad)).toFloat()
                val ay = stripY + arrowR - (arrowR * cos(rad)).toFloat()
                c.drawLine(hx, stripY + arrowR, ax, ay,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = x.accentC; strokeWidth = arrowR * 0.28f
                        strokeCap = Paint.Cap.ROUND })
            }
            val t = Instant.ofEpochMilli(h.millis).atZone(x.offset).hour
            c.drawText(if (i == 0) "now" else "%02d".format(t), hx,
                stripY + arrowR * 2.2f + sLabP.textSize * 0.8f, sLabP)
        }
    }
}
