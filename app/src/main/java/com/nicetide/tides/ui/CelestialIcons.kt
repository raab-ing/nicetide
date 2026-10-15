package com.nicetide.tides.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.MoonPhase
import com.nicetide.tides.ui.theme.TideTokens
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI

/**
 * Shared celestial-marker drawing. Everything renders onto an
 * [android.graphics.Canvas], so the same glyphs appear in the Compose tide
 * chart (via nativeCanvas) and in both widget bitmap renderers.
 */
object CelestialIcons {

    /** Sun: filled disc + 8 rounded rays. [r] is the disc radius in px. */
    fun drawSun(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean?) {
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE
            strokeWidth = r * 0.28f; strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 8) {
            val a = i * PI / 4
            val dx = cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
            c.drawLine(cx + dx * r * 1.45f, cy + dy * r * 1.45f,
                cx + dx * r * 1.95f, cy + dy * r * 1.95f, stroke)
        }
        c.drawCircle(cx, cy, r, disc)
        if (rising != null) drawDirectionCue(c, cx, cy, r, color, rising)
    }

    /**
     * Moon disc shaded to [illumination] (0..1). Waxing phases light the
     * right limb, waning the left — the conventional phase diagram. Unknown
     * phase draws a dim outline only, never a fabricated crescent.
     */
    fun drawMoon(
        c: Canvas, cx: Float, cy: Float, r: Float,
        phase: MoonPhase?, illumination: Double?,
        litColor: Int, darkColor: Int,
        rising: Boolean? = null,
    ) {
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = darkColor; style = Paint.Style.FILL
        }
        val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = litColor; style = Paint.Style.FILL
        }
        if (phase == null || phase == MoonPhase.NEW_MOON) {
            // new/unknown: dim ring so the marker stays findable
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = litColor; style = Paint.Style.STROKE
                strokeWidth = r * 0.26f; alpha = if (phase == null) 150 else 210
            }
            c.drawCircle(cx, cy, r, dark)
            c.drawCircle(cx, cy, r, ring)
        } else {
            c.drawCircle(cx, cy, r, dark)
            val k = (illumination ?: defaultIllumination(phase)).coerceIn(0.0, 1.0)
            if (k >= 0.985) {
                c.drawCircle(cx, cy, r, lit)
            } else {
                val waxing = phase in setOf(
                    MoonPhase.WAXING_CRESCENT, MoonPhase.FIRST_QUARTER,
                    MoonPhase.WAXING_GIBBOUS)
                val p = moonPath(cx, cy, r, k, waxing)
                c.drawPath(p, lit)
            }
        }
        if (rising != null) drawDirectionCue(c, cx, cy, r, litColor, rising)
    }

    /** Lit-region path: limb semicircle + terminator half-ellipse. */
    private fun moonPath(cx: Float, cy: Float, r: Float, k: Double, waxing: Boolean): Path {
        val limb = RectF(cx - r, cy - r, cx + r, cy + r)
        // terminator half-width shrinks to a line at quarter, back to full
        // limb width at new/full
        val rx = (r * abs(2 * k - 1)).toFloat().coerceAtLeast(0.01f)
        val term = RectF(cx - rx, cy - r, cx + rx, cy + r)
        val path = Path()
        if (waxing) {
            // lit limb on the right: arc top → bottom through the right side
            path.arcTo(limb, -90f, 180f, false)
            // terminator back up; bulges right for crescents, left for gibbous
            path.arcTo(term, 90f, if (k < 0.5) -180f else 180f, false)
        } else {
            path.arcTo(limb, 90f, 180f, false)   // bottom → top via left
            path.arcTo(term, 270f, if (k < 0.5) -180f else 180f, false)
        }
        path.close()
        return path
    }

    private fun defaultIllumination(p: MoonPhase) = when (p) {
        MoonPhase.NEW_MOON -> 0.02
        MoonPhase.WAXING_CRESCENT, MoonPhase.WANING_CRESCENT -> 0.28
        MoonPhase.FIRST_QUARTER, MoonPhase.LAST_QUARTER -> 0.5
        MoonPhase.WAXING_GIBBOUS, MoonPhase.WANING_GIBBOUS -> 0.75
        MoonPhase.FULL_MOON -> 1.0
    }

    /** Small up/down tick below the marker: ▲ rise / ▼ set. */
    private fun drawDirectionCue(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean) {
        val h = r * 0.55f
        val w = r * 0.7f
        val y0 = cy + r * 2.15f
        val path = Path()
        if (rising) {
            path.moveTo(cx - w, y0 + h / 2); path.lineTo(cx, y0 - h / 2); path.lineTo(cx + w, y0 + h / 2)
        } else {
            path.moveTo(cx - w, y0 - h / 2); path.lineTo(cx, y0 + h / 2); path.lineTo(cx + w, y0 - h / 2)
        }
        path.close()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL
        })
    }

    /**
     * Modern chart marker for sunrise/sunset — a soft halo behind a
     * semi-sun cresting a horizon baseline, with three short ray ticks.
     * [rising] adds the small ▲/▼ cue beneath the baseline.
     */
    fun drawSunMarker(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean?) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE
            strokeWidth = r * 0.16f; strokeCap = Paint.Cap.ROUND }
        // halo
        fill.alpha = 36
        c.drawCircle(cx, cy, r * 1.9f, fill)
        fill.alpha = 255
        // horizon baseline — the semi-sun crests it
        val hy = cy + r * 0.5f
        c.drawLine(cx - r * 1.5f, hy, cx + r * 1.5f, hy, stroke)
        c.save()
        c.clipRect(cx - r * 1.15f, cy - r * 1.25f, cx + r * 1.15f, hy)
        c.drawCircle(cx, cy + r * 0.32f, r * 0.82f, fill)
        c.restore()
        // three ray ticks fanned above the semi-sun
        for (aDeg in intArrayOf(218, 270, 322)) {
            val a = aDeg * PI / 180
            val dx = cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
            c.drawLine(cx + dx * r * 1.08f, cy + r * 0.32f + dy * r * 1.08f,
                cx + dx * r * 1.42f, cy + r * 0.32f + dy * r * 1.42f, stroke)
        }
        if (rising != null) cueAt(c, cx, hy + r * 0.42f, r * 0.52f, color, rising)
    }

    /**
     * Modern chart marker for moonrise/moonset — halo + the true phase
     * disc + a hairline ring. The shading stays continuous (terminator
     * ellipse via [moonPath]), so every phase renders exactly rather than
     * snapping to eight bucket icons.
     */
    fun drawMoonMarker(
        c: Canvas, cx: Float, cy: Float, r: Float,
        phase: MoonPhase?, illumination: Double?,
        litColor: Int, darkColor: Int, rising: Boolean?,
    ) {
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = litColor; style = Paint.Style.FILL; alpha = 30 }
        c.drawCircle(cx, cy, r * 1.8f, halo)
        drawMoon(c, cx, cy, r, phase, illumination, litColor, darkColor, null)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = litColor; style = Paint.Style.STROKE
            strokeWidth = r * 0.09f; alpha = 110 }
        c.drawCircle(cx, cy, r * 1.04f, ring)
        if (rising != null) cueAt(c, cx, cy + r * 1.42f, r * 0.5f, litColor, rising)
    }

    /** Direction triangle with its top edge at [top] — ▲ rise / ▼ set. */
    private fun cueAt(c: Canvas, cx: Float, top: Float, h: Float, color: Int, rising: Boolean) {
        val w = h * 1.3f
        val path = Path()
        if (rising) {
            path.moveTo(cx - w, top + h); path.lineTo(cx, top); path.lineTo(cx + w, top + h)
        } else {
            path.moveTo(cx - w, top); path.lineTo(cx, top + h); path.lineTo(cx + w, top)
        }
        path.close()
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL })
    }

    /** Four-point spark — a meteor/star accent used by event lists.
     *  Eight vertices alternating outer/inner pull the tips into points. */
    fun drawSpark(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = Path()
        for (i in 0 until 8) {
            val a = i * PI / 4
            val rr = if (i % 2 == 0) r * 1.35f else r * 0.32f
            val x = cx + cos(a).toFloat() * rr
            val y = cy + kotlin.math.sin(a).toFloat() * rr
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL })
    }

    /** Horizon glyph for EventsScreen-style lists: sun semi-disc + horizon. */
    fun drawSunHorizon(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE
            strokeWidth = r * 0.18f; strokeCap = Paint.Cap.ROUND
        }
        // horizon line
        c.drawLine(cx - r * 1.6f, cy + r * 0.5f, cx + r * 1.6f, cy + r * 0.5f, p)
        // half sun above horizon
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.FILL
        }
        c.save()
        c.clipRect(cx - r * 1.6f, cy - r * 1.4f, cx + r * 1.6f, cy + r * 0.5f)
        c.drawCircle(cx, cy + r * 0.5f, r * 0.8f, fill)
        // short rays above horizon
        for (aDeg in intArrayOf(200, 245, 295, 340)) {
            val a = aDeg * PI / 180
            val dx = cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
            c.drawLine(cx + dx * r * 1.15f, cy + r * 0.5f + dy * r * 1.15f,
                cx + dx * r * 1.5f, cy + r * 0.5f + dy * r * 1.5f, p)
        }
        c.restore()
        drawDirectionCue(c, cx, cy - r * 0.9f, r * 0.55f, color, rising)
    }
}

/** Compose wrapper — draws a CelestialIcons glyph inside a fixed box. */
@Composable
fun CelestialGlyph(
    kind: String,   // "sunrise" | "sunset" | "moonrise" | "moonset" | "moon"
    phase: MoonPhase?,
    illumination: Double?,
    modifier: Modifier = Modifier,
    size: Dp = 26.dp,
) {
    // glyphs sit beside scaled text — a fixed dp box reads as tiny at
    // fontScale 1.3, so track it (capped; icons shouldn't dominate)
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    ComposeCanvas(modifier.size(size * fontScale.coerceIn(0.9f, 1.3f))) {
        val nc = drawContext.canvas.nativeCanvas
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.26f
        // list rows already carry a direction chevron — suppress the glyph's
        // own cue so we don't draw two arrows for one event
        when (kind) {
            "sunrise" -> CelestialIcons.drawSunMarker(nc, cx, cy, r, SUN, null)
            "sunset" -> CelestialIcons.drawSunMarker(nc, cx, cy, r, SUNSET, null)
            "star" -> CelestialIcons.drawSpark(nc, cx, cy, r, SUN)
            else -> CelestialIcons.drawMoonMarker(nc, cx, cy, r, phase, illumination,
                MOON, MOON_DARK, null)
        }
    }
}

private val SUN = TideTokens.SUN
private val SUNSET = TideTokens.SUNSET
private val MOON = TideTokens.MOON
private val MOON_DARK = TideTokens.MOON_DARK
