package com.nicetide.tides.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import com.nicetide.tides.R
import com.nicetide.tides.data.DayTides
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
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Full-widget bitmap renderer — a direct port of the approved design from
 * tools/widget-designer.html (config exported 2026-09-25, theme "sunset").
 *
 * The designer's canvas was 1500×415 design-px; raw-px parameters are scaled
 * by kx = W/1500 / ky = H/415 so the layout keeps its proportions at any
 * widget size. Text and marker metrics use the designer's own scale factors:
 *   dp  = W/593          (header text/icons)
 *   bdp = (W-2*padX)/400 (chart labels/strokes)
 *
 * Draws everything: background, night bands, grid/ticks, past-dim, curve,
 * extrema labels, sun/moon markers, Now line/dot/tag, scrim, and the overlay
 * header (location, next tide, metric, refresh/settings icons).
 */
object TideWidgetBitmap {

    /** Approved designer export. Field names mirror the designer's config. */
    data class Style(
        // window
        var pastH: Float = 5.5f,
        var spanH: Float = 48f,
        var drawPast: Boolean = false,
        // geometry (raw design-px at 1500×415)
        var cornerR: Float = 60f,
        var padX: Float = 0f,
        var padTop: Float = 0f,
        var padBot: Float = 0f,
        var spacer: Float = 0f,
        // chart padding
        var padT: Float = 84f,
        var padB: Float = 46f,
        var dayBase: Float = 3f,
        // labels
        var lblSize: Float = 15f,
        var extSize: Float = 15f,
        var lblAlpha: Float = 0.8f,
        var yTicks: Boolean = true,
        var dayLabels: Boolean = true,
        // curve
        var zoom: Float = 1.01f,
        var yPad: Float = 0f,
        var strokeW: Float = 3.2f,
        var fillTop: Float = 0.6f,
        var fillBot: Float = 0.16f,
        var showFill: Boolean = true,
        var showLine: Boolean = true,
        // now
        var nowLine: Boolean = true,
        var nowDot: Boolean = true,
        var halo: Boolean = true,
        var nowTag: Boolean = true,
        var pastDim: Float = 0.33f,
        var nowTagDX: Float = -7f,
        var nowTagDY: Float = 33f,
        // bands
        var nightA: Float = 0.26f,
        var gridA: Float = 0.08f,
        var divA: Float = 0.23f,
        // markers
        var sunOn: Boolean = true,
        var moonOn: Boolean = true,
        var markerSize: Float = 1f,
        var suppressR: Float = 6f,
        var edgeMargin: Float = 5f,
        // header
        var layout: String = "overlay",
        var scrimH: Float = 20f,
        var scrimA: Float = 1f,
        var headerPadX: Float = 108f,
        var hdrDY: Float = 0f,
        var locSize: Float = 32f,
        var subSize: Float = 28f,
        var metricSize: Float = 40f,
        var unitSize: Float = 24f,
        var arrowSize: Float = 6f,
        var iconSize: Float = 46f,
        var iconGap: Float = 32f,
        var iconEdge: Float = 11f,
        var showLoc: Boolean = true,
        var showNext: Boolean = true,
        var showMetric: Boolean = true,
        var showIcons: Boolean = true,
        // class offsets (all zero in the approved config)
        var sunDX: Float = 0f, var sunDY: Float = 0f,
        var moonDX: Float = 0f, var moonDY: Float = 0f,
        var lblDX: Float = 0f, var lblDY: Float = 0f,
        var hiDX: Float = 0f, var hiDY: Float = 0f,
        var loDX: Float = 0f, var loDY: Float = 0f,
        var metricDX: Float = 0f, var metricDY: Float = 0f,
        var iconDX: Float = 0f, var iconDY: Float = 0f,
        // accent colors not covered by the widget theme
        var nowC: Int = TideTokens.NOW,
        var sunC: Int = TideTokens.SUN,
        var moonC: Int = TideTokens.MOON,
    )

    /** Rendered widget plus the bitmap-px bounds of the drawn header icons —
     *  Glance places exact click zones over them. */
    data class Rendered(
        val bitmap: Bitmap,
        val refreshRect: RectF?,
        val settingsRect: RectF?,
    )

    fun render(
        context: android.content.Context,
        data: TideData,
        fromMillis: Long,
        toMillis: Long,
        widthPx: Int,
        heightPx: Int,
        units: String,
        timeFormat: String,
        offset: ZoneId,
        config: WidgetConfig,
        style: Style = Style(),
        now: Long = System.currentTimeMillis(),
        /** true when the repo served stale cache (e.g. cellular refresh blocked)
         *  — the next-tide header line renders in warning amber. */
        stale: Boolean = false,
        /** "us" → "Tue 14" day labels; "intl" → "14 Tue". */
        dateFormat: String = "us",
    ): Rendered {
        val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val events = data.allEvents
        if (events.isEmpty() || widthPx <= 0 || heightPx <= 0) {
            if (!data.hasTides && widthPx > 0 && heightPx > 0)
                drawNoTideLabel(c, widthPx.toFloat(), heightPx.toFloat(),
                    config.resolvedText.toInt())
            return Rendered(bmp, null, null)
        }
        val sampler = TideMath.sampler(events)

        val S = style
        val fs = config.fontScale
        val unit = if (units == "m") 1.0 else 3.28084

        val W = widthPx.toFloat()
        val H = heightPx.toFloat()
        val kx = W / 1500f                  // raw design-px → bitmap px (x)
        val ky = H / 415f                   // raw design-px → bitmap px (y)
        val dp = W / 593f                   // header scale (designer)
        val padX = S.padX * kx
        val bdp = (W - 2f * padX) / 400f    // chart scale (designer)

        val textC = config.resolvedText.toInt()
        val graphC = config.resolvedGraph.toInt()
        val bgC = config.resolvedBg.toInt()
        val subC = if (stale) TideTokens.WARNING.toInt() else withAlpha(textC, 0.72f)
        val dimC = withAlpha(textC, S.lblAlpha)

        // paints mirroring the designer's font stack
        fun paint(px: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = px * fs; this.color = color
                isFakeBoldText = bold; textAlign = align
            }
        val fLblSize = S.lblSize * bdp / 2.4f * 1.55f
        val fExtSize = S.extSize * bdp / 2.4f * 1.55f
        val pLbl = paint(fLblSize, dimC)
        val pExt = paint(fExtSize, textC, bold = true)
        val esz = fExtSize * fs
        val lsz = fLblSize * fs

        // ---- frame geometry (designer lines 270-292) ----
        val ox = padX
        val oy = S.padTop * ky
        val chartY = oy + S.spacer * ky          // overlay layout: header floats on the chart
        val bH = H - chartY - S.padBot * ky
        val from = fromMillis
        val span = toMillis - fromMillis
        if (span <= 0 || bH <= 0) return Rendered(bmp, null, null)

        val plotL = ox + 2f * bdp
        val plotW = W - ox - plotL
        val padT = min(S.padT * ky, bH * 0.30f)
        val padB = min(S.padB * ky, bH * 0.24f)
        val chH = bH - padT - padB
        if (plotW <= 0 || chH <= 0) return Rendered(bmp, null, null)

        fun X(t: Long) = plotL + (t - from).toDouble() / span * plotW
        var minH = Double.MAX_VALUE; var maxH = -Double.MAX_VALUE
        for (e in events) if (e.epochMillis in from..toMillis) {
            val m = e.heightMeters * unit; minH = min(minH, m); maxH = max(maxH, m)
        }
        for (t in listOf(from, toMillis)) {
            val m = (sampler.at(t) ?: 0.0) * unit
            minH = min(minH, m); maxH = max(maxH, m)
        }
        val pv = (maxH - minH) * S.yPad; minH -= pv; maxH += pv
        val midY = (minH + maxH) / 2.0
        val hs = max(maxH - minH, 0.1) * S.zoom / 2.0
        minH = midY - hs; maxH = midY + hs
        fun Y(h: Double) = (chartY + padT + ((maxH - h) / (maxH - minH)) * chH).toFloat()
        val nx = X(now).toFloat()

        // background lives on the Glance Box (resolvedBg, incl. bgOpacity) —
        // painting it here too would double-composite the alpha
        c.drawColor(Color.TRANSPARENT)

        // ---- night bands — feathered twilight edges ----
        val nightC = Color.argb((S.nightA * 255).toInt(), 0, 0, 0)
        for (i in data.days.indices) {
            val ss = data.days[i].sunset ?: continue
            val sr = if (i + 1 < data.days.size) data.days[i + 1].sunrise else data.days[i].sunrise
            if (sr != null && sr > ss) {
                val s = max(ss, from); val e = min(sr, toMillis)
                if (e > s) {
                    val x0 = X(s).toFloat(); val x1 = X(e).toFloat()
                    val bw = x1 - x0
                    val f = (14f * bdp / bw).coerceIn(0.02f, 0.33f)
                    val nightPaint = Paint().apply {
                        shader = LinearGradient(
                            x0, 0f, x1, 0f,
                            intArrayOf(Color.TRANSPARENT, nightC, nightC, Color.TRANSPARENT),
                            floatArrayOf(0f, f, 1f - f, 1f), Shader.TileMode.CLAMP)
                    }
                    c.drawRect(x0, chartY, x1, chartY + padT + chH, nightPaint)
                }
            }
        }

        // ---- day dividers + labels ----
        val hourFmt = if (timeFormat == "24")
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h:mm a", Locale.US)
        val dayFmt = DateTimeFormatter.ofPattern(
            if (dateFormat == "intl") "d EEE" else "EEE d", Locale.US)
        val divPaint = Paint().apply {
            color = withAlpha(textC, S.divA); strokeWidth = 1f
            pathEffect = DashPathEffect(floatArrayOf(4f, 8f), 0f)
        }
        run {
            var d = Instant.ofEpochMilli(from).atZone(offset).toLocalDate()
            val lastDay = Instant.ofEpochMilli(toMillis).atZone(offset).toLocalDate().plusDays(1)
            while (!d.isAfter(lastDay)) {
                val t0 = d.atStartOfDay().atZone(offset).toInstant().toEpochMilli()
                val x0 = X(t0).toFloat()
                if (t0 >= from && x0 <= W)
                    c.drawLine(x0, chartY + padT, x0, chartY + padT + chH, divPaint)
                if (t0 + 86400_000L > from && t0 < toMillis && S.dayLabels) {
                    val cx = (X(max(t0, from)) + X(min(t0 + 86400_000L, toMillis))).toFloat() / 2f
                    val lbl = d.format(dayFmt)
                    val half = pLbl.measureText(lbl) / 2f + 16f * bdp
                    val lx = max(plotL + half, min(W - ox - half, cx))
                    c.drawText(lbl, lx, chartY + bH - S.dayBase * bdp, pLbl)
                }
                d = d.plusDays(1)
            }
        }

        // ---- y ticks ----
        val gridPaint = Paint().apply {
            color = withAlpha(textC, S.gridA); strokeWidth = 1f
        }
        val step = Format.niceStep((maxH - minH) / 3.0)
        pLbl.textAlign = Paint.Align.LEFT
        var tv = floor(minH / step) * step
        while (tv <= maxH + 0.0001) {
            val ty = Y(tv)
            if (ty in (chartY + padT)..(chartY + padT + chH)) {
                c.drawLine(plotL, ty, W - ox, ty, gridPaint)
                if (S.yTicks) {
                    val txt = if (abs(tv) < 0.005) "0"
                    else String.format(Locale.US, "%.1f", tv)
                    c.drawText(txt, plotL + 3f * bdp, ty - 1.5f * bdp, pLbl)
                }
            }
            tv += step
        }
        pLbl.textAlign = Paint.Align.CENTER

        // ---- dim past strip ----
        if (S.pastDim > 0 && nx > plotL) {
            val p = Paint().apply { color = Color.argb(((S.pastDim + 0.2f) * 255).toInt().coerceIn(0, 255), 27, 13, 21) }
            c.drawRect(plotL, chartY, nx, chartY + bH, p)
        }

        // ---- curve ----
        val pxStart = if (S.drawPast) plotL else max(plotL, nx)
        if (S.showFill || S.showLine) {
            val line = Path()
            var first = true
            var px = pxStart
            while (px <= W - ox) {
                val t = from + ((px - plotL) / plotW * span).toLong()
                val py = Y((sampler.at(t) ?: minH) * unit)
                if (first) { line.moveTo(px, py); first = false } else line.lineTo(px, py)
                px += 2f
            }
            if (S.showFill) {
                val fill = Path(line)
                fill.lineTo(W - ox, chartY + padT + chH)
                fill.lineTo(pxStart, chartY + padT + chH)
                fill.close()
                val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, chartY + padT, 0f, chartY + padT + chH,
                        withAlpha(graphC, S.fillTop), withAlpha(graphC, S.fillBot),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawPath(fill, fp)
            }
            if (S.showLine) {
                val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = graphC; strokeWidth = S.strokeW * bdp / 1.5f; this.style = Paint.Style.STROKE
                }
                c.drawPath(line, lp)
            }
        }

        // ---- marker positions (built before labels so labels can dodge them) ----
        data class Mk(val x: Float, val y: Float, val kind: String, val day: DayTides)
        val mkXs = mutableListOf<Float>()
        val markerList = mutableListOf<Mk>()
        val extFrom = if (S.drawPast) from else now
        fun dodge(mxIn: Float): Float {
            var mx = mxIn
            for (e in events) {
                if (e.epochMillis < extFrom || e.epochMillis > toMillis) continue
                val ex = X(e.epochMillis).toFloat()
                val d = mx - ex
                val r = S.suppressR * bdp
                if (abs(d) < r) mx = ex + (if (d < 0) -1f else 1f) * r
            }
            return max(plotL + S.edgeMargin * bdp, min(W - ox - S.edgeMargin * bdp, mx))
        }
        for (dy in data.days) {
            for ((t, kind) in listOf(
                dy.sunrise to "sunrise", dy.sunset to "sunset",
                dy.moonrise to "moonrise", dy.moonset to "moonset"
            )) {
                if (t == null || t < (if (S.drawPast) from else now) || t > toMillis) continue
                val mx = dodge(X(t).toFloat())
                val my = Y((sampler.at(from + ((mx - plotL) / plotW * span).toLong()) ?: 0.0) * unit)
                markerList.add(Mk(mx, my, kind, dy))
                mkXs.add(mx)
            }
        }

        // ---- extrema labels (one line: "7:00 AM  -1.2") ----
        // gated on the widget's own showEvents toggle — a clean curve-only
        // widget is a legitimate configuration
        val iconZoneL = W - S.iconEdge * dp - (S.iconSize * dp / 2.2f) * 2 -
            S.iconGap * dp / 2.4f * 2 - S.iconSize * dp / 2.4f
        if (config.showEvents && span <= 4L * 86400_000L) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textC }
            val placedLabels = mutableListOf<RectF>()
            // the "Now" tag sits in the top band — extrema labels must dodge
            // it like any other placed label or the two texts collide
            if (S.nowTag && now in from..toMillis) {
                val tagBase = chartY + padT + 2f * bdp + lsz * 0.7f +
                    S.nowTagDY * ky
                val tagL = nx + 5f * bdp + S.nowTagDX * kx
                val tagW = paint(fLblSize, textC,
                    align = Paint.Align.LEFT).measureText("Now")
                placedLabels.add(RectF(tagL - 3f * bdp, tagBase - lsz,
                    tagL + tagW + 3f * bdp, tagBase + lsz * 0.3f))
            }
            // nudge rc right past any already-placed label it overlaps
            fun declutter(rc: RectF, rightLim: Float) {
                for (o in placedLabels) {
                    if (RectF.intersects(o, rc)) {
                        val newL = min(o.right + 4f * bdp, rightLim - rc.width())
                        if (newL >= plotL) rc.offsetTo(newL, rc.top)
                    }
                }
            }
            for (e in events) {
                if (e.epochMillis < extFrom || e.epochMillis > toMillis) continue
                val ex = X(e.epochMillis).toFloat()
                val ey = Y(e.heightMeters * unit)
                if (ex > W - ox - 6f * bdp && !S.drawPast) continue
                val tS = Instant.ofEpochMilli(e.epochMillis).atZone(offset).format(hourFmt)
                val hS = String.format(Locale.US, "%.1f", e.heightMeters * unit)
                val tw1 = pExt.measureText(tS)
                val gw1 = pLbl.measureText(hS)
                val ow1 = tw1 + 8f * bdp + gw1
                val hw = ow1 / 2f + 6f * bdp
                var lx = max(plotL + hw + 4f * bdp, min(W - ox - hw, ex))
                for (bx in listOf(nx) + mkXs) {
                    if (abs(lx - bx) < hw + 8f * bdp) {
                        lx = if (lx >= bx) bx + hw + 8f * bdp else bx - hw - 8f * bdp
                        lx = max(plotL + hw, min(W - ox - hw, lx))
                    }
                }
                val isHigh = e.type == TideType.HIGH
                var ty = if (isHigh) ey - 14f * bdp else ey + 18f * bdp
                val maxBase = chartY + padT + chH - 10f * bdp - 2f * bdp
                if (ty > maxBase) {
                    ty = ey - 14f * bdp
                    if (ty - 8f * bdp < chartY + padT) ty = maxBase
                }
                val minTy = chartY + padT + esz + 2f * bdp
                if (ty < minTy) ty = minTy
                val fitsAbove = !isHigh || ((ty + lsz) <= (ey - 4f * bdp) && (ty - esz) >= chartY)
                val edx = S.lblDX * kx + (if (isHigh) S.hiDX else S.loDX) * kx
                val edy = S.lblDY * ky + (if (isHigh) S.hiDY else S.loDY) * ky
                if (!fitsAbove) {
                    // one-line label beside the point (high tide under the header)
                    val one = "$tS  $hS"
                    val ow = pExt.measureText(one)
                    val topInHdr = (ey - esz / 2f) < (oy + S.scrimH * ky * 0.9f)
                    val rightLim = if (topInHdr) iconZoneL - 10f else W - ox - 2f
                    var oxx = min(ex - 6f * bdp - ow, rightLim - ow)
                    if (oxx < plotL) oxx = min(ex + 6f * bdp, rightLim - ow)
                    if (oxx >= plotL) {
                        oxx += edx
                        val oy2 = ey + esz / 3f + edy
                        val rc = RectF(oxx, oy2 - esz, oxx + ow, oy2 + esz * 0.3f)
                        declutter(rc, rightLim)
                        pExt.textAlign = Paint.Align.LEFT
                        c.drawText(one, rc.left, oy2, pExt)
                        pExt.textAlign = Paint.Align.CENTER
                        placedLabels.add(rc)
                    }
                } else {
                    val lx2 = lx + edx
                    val ty2 = ty + edy
                    val x0 = lx2 - ow1 / 2f
                    val rc = RectF(x0, ty2 - esz, x0 + ow1, ty2 + esz * 0.35f)
                    declutter(rc, W - ox)
                    pExt.textAlign = Paint.Align.LEFT
                    pLbl.textAlign = Paint.Align.LEFT
                    c.drawText(tS, rc.left, ty2, pExt)
                    c.drawText(hS, rc.left + tw1 + 8f * bdp, ty2, pLbl)
                    pExt.textAlign = Paint.Align.CENTER
                    pLbl.textAlign = Paint.Align.CENTER
                    placedLabels.add(rc)
                }
                c.drawCircle(ex, ey, 2.5f * bdp / 2f, dotPaint)
            }
        }

        // ---- sun/moon markers — shared CelestialIcons (sun disc+rays,
        // phase-shaped moon) so the widget matches the app chart ----
        val ms = S.markerSize
        for (m in markerList) {
            val isSun = m.kind.startsWith("sun")
            if (isSun && !S.sunOn) continue
            if (!isSun && !S.moonOn) continue
            val mx = m.x + (if (isSun) S.sunDX else S.moonDX) * kx
            val my = m.y + (if (isSun) S.sunDY else S.moonDY) * ky
            if (isSun) {
                CelestialIcons.drawSun(c, mx, my, 3.8f * bdp * ms,
                    S.sunC, m.kind == "sunrise")
            } else {
                val moonDark = android.graphics.Color.argb(110,
                    android.graphics.Color.red(bgC) / 3,
                    android.graphics.Color.green(bgC) / 3,
                    android.graphics.Color.blue(bgC) / 3 + 18)
                CelestialIcons.drawMoon(c, mx, my, 3.4f * bdp * ms,
                    m.day.moonPhase, m.day.moonIllumination, S.moonC, moonDark,
                    m.kind == "moonrise")
            }
        }

        // ---- Now line + dot + tag ----
        if (S.nowLine && now in from..toMillis) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = S.nowC; strokeWidth = 1.4f * bdp / 1.5f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            c.drawLine(nx, chartY + padT, nx, chartY + padT + chH, p)
        }
        val ny = Y((sampler.at(now) ?: minH) * unit)
        if (S.nowDot && now in from..toMillis) {
            if (S.halo) {
                val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(S.nowC, 0.25f) }
                c.drawCircle(nx, ny, 4.2f * bdp, hp)
            }
            val np = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = S.nowC }
            c.drawCircle(nx, ny, 2.3f * bdp, np)
        }
        if (S.nowTag && now in from..toMillis) {
            val tp = paint(fLblSize, S.nowC, align = Paint.Align.LEFT)
            c.drawText("Now", nx + 5f * bdp + S.nowTagDX * kx,
                chartY + padT + 2f * bdp + lsz * 0.7f + S.nowTagDY * ky, tp)
        }

        // ---- header scrim ----
        val scrimPx = S.scrimH * ky
        if (S.layout == "overlay" && scrimPx > 0f) {
            val sp = Paint().apply {
                shader = LinearGradient(
                    0f, chartY, 0f, chartY + scrimPx,
                    Color.argb((S.scrimA * 255).toInt().coerceIn(0, 255), 27, 13, 21),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
            c.drawRect(0f, chartY, W, chartY + scrimPx, sp)
        }

        // ---- header text ----
        val hx = ox + S.headerPadX * kx
        val baseY = oy + S.locSize * dp / 2.2f * fs + S.hdrDY * ky
        val nextE = events.firstOrNull { it.epochMillis > now }
        var tx = hx
        if (S.showLoc) {
            val pLoc = paint(S.locSize * dp / 2.2f, textC, bold = true, align = Paint.Align.LEFT)
            val name = data.locationName.substringBefore(",")
            c.drawText(name, tx, baseY, pLoc)
            tx += pLoc.measureText(name)
        }
        if (nextE != null && S.showNext) {
            val cd = TideMath.formatCountdown(TideMath.countdownTo(nextE, now))
            val sep = if (S.showLoc) "   \u00b7   " else ""
            val nt = "$sep${if (nextE.type == TideType.HIGH) "High" else "Low"} " +
                Instant.ofEpochMilli(nextE.epochMillis).atZone(offset).format(hourFmt) +
                " \u00b7 $cd"
            val pSub = paint(S.subSize * dp / 2.4f, subC, align = Paint.Align.LEFT)
            c.drawText(nt, tx, baseY, pSub)
        }

        // ---- header right side: metric + icons (right-anchored) ----
        var refreshRect: RectF? = null
        var settingsRect: RectF? = null
        if (S.showMetric || S.showIcons) {
            val nowH = (sampler.at(now) ?: 0.0) * unit
            val falling = nextE?.type == TideType.LOW
            var xR = W - S.iconEdge * dp
            // one shared centerline for arrow + digits + both icons
            val metricPx = S.metricSize * dp / 2.4f * fs
            val mbY = oy + S.metricDY * ky + metricPx * 0.8f + 4f * ky
            val rowCy = mbY - metricPx * 0.34f
            if (S.showIcons) {
                val icoSlot = S.iconSize * dp / 2.2f          // horizontal advance per icon
                val icoS = S.iconSize * dp / 2.4f             // square glyph box
                val icoTop = rowCy - icoS / 2f + S.iconDY * ky
                fun iconRect(left: Float) = Rect(
                    (left + (icoSlot - icoS) / 2f + S.iconDX * kx).toInt(), icoTop.toInt(),
                    (left + (icoSlot - icoS) / 2f + icoS + S.iconDX * kx).toInt(), (icoTop + icoS).toInt())
                xR -= icoSlot
                val rSettings = iconRect(xR)
                drawIcon(c, context, R.drawable.ic_widget_settings, rSettings, textC)
                settingsRect = RectF(rSettings)
                xR -= S.iconGap * dp / 2.4f
                xR -= icoSlot
                val rRefresh = iconRect(xR)
                drawIcon(c, context, R.drawable.ic_widget_refresh, rRefresh, textC)
                refreshRect = RectF(rRefresh)
                xR -= S.iconGap * dp / 2.4f
            }
            if (S.showMetric) {
                val pBig = paint(S.metricSize * dp / 2.2f, textC, bold = true)
                val num = String.format(Locale.US, "%.2f", nowH)
                val nw = pBig.measureText(num)
                val pUnit = paint(S.unitSize * dp / 2.2f, textC)
                val uw = pUnit.measureText(" $units")
                val tw = 10f * dp / 2.4f * S.arrowSize
                val th = 9f * dp / 2.4f * S.arrowSize
                val mtx = xR - nw - uw - tw - 3f + S.metricDX * kx
                // direction triangle — centered on the shared row line
                val cy = rowCy
                val tri = Path()
                if (falling) {
                    tri.moveTo(mtx, cy - th / 2f); tri.lineTo(mtx + tw, cy - th / 2f); tri.lineTo(mtx + tw / 2f, cy + th / 2f)
                } else {
                    tri.moveTo(mtx, cy + th / 2f); tri.lineTo(mtx + tw, cy + th / 2f); tri.lineTo(mtx + tw / 2f, cy - th / 2f)
                }
                tri.close()
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = graphC }
                c.drawPath(tri, tp)
                pBig.textAlign = Paint.Align.LEFT
                c.drawText(num, mtx + tw + 3f, mbY, pBig)
                pUnit.textAlign = Paint.Align.LEFT
                c.drawText(" $units", mtx + tw + 3f + nw, mbY, pUnit)
            }
        }

        return Rendered(bmp, refreshRect, settingsRect)
    }

    private fun drawIcon(c: Canvas, context: android.content.Context, res: Int, bounds: Rect, tint: Int) {
        val d: Drawable = ContextCompat.getDrawable(context, res)?.mutate() ?: return
        d.setTint(tint)
        d.bounds = bounds
        d.draw(c)
    }

}

/** [color] with its alpha scaled by [a] — shared by every bitmap renderer.
 *  Pure ARGB bit math (not android.graphics.Color) so DashBitmap's
 *  field-extraction layer stays unit-testable on the JVM. */
internal fun withAlpha(color: Int, a: Float): Int {
    val alpha = ((color ushr 24) * a).toInt().coerceIn(0, 255)
    return (alpha shl 24) or (color and 0x00FFFFFF)
}

/** Centered "no tide coverage" notice drawn into tide-chart bitmaps when the
 *  location has no tide data at all — an honest label beats a blank panel. */
internal fun drawNoTideLabel(c: android.graphics.Canvas, w: Float, h: Float,
                             baseColor: Int) {
    if (w <= 0f || h <= 0f) return
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = (minOf(w, h) * 0.10f).coerceIn(24f, 140f)
        color = android.graphics.Color.argb(150,
            android.graphics.Color.red(baseColor),
            android.graphics.Color.green(baseColor),
            android.graphics.Color.blue(baseColor))
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    c.drawText("No tide coverage", w / 2f,
        h / 2f - (p.ascent() + p.descent()) / 2f, p)
}
