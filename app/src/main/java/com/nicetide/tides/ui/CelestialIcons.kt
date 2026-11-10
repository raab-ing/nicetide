package com.nicetide.tides.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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

    /** Sun: luminous gradient disc + feathered radial glow + 8 tapered rays. */
    fun drawSun(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean?) {
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = RadialGradient(
                cx, cy, r * 2.1f,
                intArrayOf(
                    (color and 0x00FFFFFF) or 0x44000000,
                    (color and 0x00FFFFFF) or 0x16000000,
                    color and 0x00FFFFFF,
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, cy, r * 2.1f, glow)
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = (color and 0x00FFFFFF) or 0xE0000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = r * 0.22f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 8) {
            val a = i * PI / 4
            val dx = cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
            val outer = if (i % 2 == 0) 1.92f else 1.68f
            c.drawLine(cx + dx * r * 1.32f, cy + dy * r * 1.32f,
                cx + dx * r * outer, cy + dy * r * outer, rayPaint)
        }
        val topCol = if (rising == false) 0xFFFFE082.toInt() else 0xFFFFF8C9.toInt()
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                cx, cy - r, cx, cy + r,
                topCol, color, Shader.TileMode.CLAMP,
            )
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
                // a sliver under ~10% disappears into the dark disc — lay a
                // whisper of the lit color under it so the phase circle
                // still reads as a moon, not an empty ring
                if (k < 0.10) {
                    val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = litColor; alpha = 30 }
                    c.drawCircle(cx, cy, r, ghost)
                }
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
     * High-craft chart & instrument glyph for sunrise/sunset — feathered
     * radial bloom (zero hard circle edge), a vertical-gradient solar disc
     * cresting a luminous horizon bar, 7 alternating rays fanned across the
     * upper hemisphere, and two subtle water-reflection shimmer glints below
     * the horizon. [rising] adds the small ▲/▼ cue beneath the baseline.
     */
    fun drawSunMarker(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, rising: Boolean?) {
        val isSunset = color == SUNSET || rising == false
        val coreTop = if (isSunset) 0xFFFFDF85.toInt() else 0xFFFFF9D2.toInt()
        val coreBot = if (isSunset) 0xFFFF5E3A.toInt() else 0xFFFFA726.toInt()
        val rgb = color and 0x00FFFFFF
        val hy = cy + r * 0.42f
        val sunCy = hy + r * 0.08f
        val sunR = r * 0.96f

        // 1. Soft feathered radial bloom (no hard circle edge)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = RadialGradient(
                cx, hy - r * 0.2f, r * 2.25f,
                intArrayOf(
                    rgb or 0x48000000,
                    rgb or 0x1A000000,
                    rgb,
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, hy - r * 0.2f, r * 2.25f, glow)

        // 2. 7 alternating tapered rays fanned above the horizon
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = rgb or 0xDC000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = r * 0.17f
            strokeCap = Paint.Cap.ROUND
        }
        val rayAngles = intArrayOf(196, 220, 245, 270, 295, 320, 344)
        for (i in rayAngles.indices) {
            val a = rayAngles[i] * PI / 180.0
            val dx = cos(a).toFloat()
            val dy = kotlin.math.sin(a).toFloat()
            val r0 = sunR * 1.18f
            val r1 = sunR * (if (i % 2 == 1) 1.62f else 1.42f)
            val y0 = sunCy + dy * r0
            val y1 = sunCy + dy * r1
            if (y0 <= hy && y1 <= hy) {
                rayPaint.alpha = if (i == 3) 235 else if (i % 2 == 1) 205 else 165
                c.drawLine(cx + dx * r0, y0, cx + dx * r1, y1, rayPaint)
            }
        }

        // 3. Gradient solar dome clipped cleanly at the horizon
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                cx, hy - sunR, cx, hy + sunR * 0.25f,
                coreTop, coreBot, Shader.TileMode.CLAMP,
            )
        }
        c.save()
        c.clipRect(cx - r * 1.6f, cy - r * 1.8f, cx + r * 1.6f, hy)
        c.drawCircle(cx, sunCy, sunR, discPaint)
        c.restore()

        // 4. Feathered horizon baseline + water reflection glints
        val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.18f
            strokeCap = Paint.Cap.ROUND
            shader = LinearGradient(
                cx - r * 1.65f, hy, cx + r * 1.65f, hy,
                intArrayOf(rgb or 0x28000000, rgb or 0xF0000000.toInt(), rgb or 0x28000000),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawLine(cx - r * 1.6f, hy, cx + r * 1.6f, hy, horizonPaint)

        val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = rgb or 0x78000000
            style = Paint.Style.STROKE
            strokeWidth = r * 0.13f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawLine(cx - r * 0.82f, hy + r * 0.36f, cx + r * 0.82f, hy + r * 0.36f, glintPaint)
        glintPaint.alpha = 68
        c.drawLine(cx - r * 0.44f, hy + r * 0.66f, cx + r * 0.44f, hy + r * 0.66f, glintPaint)

        if (rising != null) cueAt(c, cx, hy + r * 0.82f, r * 0.48f, color, rising)
    }

    /**
     * Modern chart marker for moonrise/moonset — feathered radial halo + the
     * true phase disc + a hairline ring.
     */
    fun drawMoonMarker(
        c: Canvas, cx: Float, cy: Float, r: Float,
        phase: MoonPhase?, illumination: Double?,
        litColor: Int, darkColor: Int, rising: Boolean?,
    ) {
        val rgb = litColor and 0x00FFFFFF
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = RadialGradient(
                cx, cy, r * 2.0f,
                intArrayOf(rgb or 0x38000000, rgb or 0x12000000, rgb),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, cy, r * 2.0f, halo)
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
