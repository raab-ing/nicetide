package com.nicetide.tides.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.SceneWeather
import com.nicetide.tides.data.SkyScene
import com.nicetide.tides.ui.theme.TideTokens
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Weather-reactive ambient overlay — the Samsung-style "living scene"
 * layer. Rain streaks slant with the real wind, snow drifts, clouds
 * parallax across the sky, sun rays turn slowly, fog bands slide, and a
 * storm throws the occasional soft flash. Every particle position is a
 * pure function of one shared [phase] plus seeded constants — the draw
 * loop allocates nothing.
 *
 * Renders nothing unless the motion setting is "full" and the app is
 * foregrounded (same contract as the chart's living-ocean layers), and
 * nothing at all when [scene] is null — no fabricated clear sky.
 * Particle alpha fades in below ~8% of the height so hero numerals and
 * the masthead stay crisp while precipitation reads over the water.
 * [daylight] gates the sun — rays and glow never render at night;
 * [showSun] suppresses the sun entirely when a screen-level sky layer
 * owns it (Today) or when the surface wants no sun at all.
 */
@Composable
fun WeatherParticles(
    scene: SceneWeather?,
    daylight: Boolean = true,
    modifier: Modifier = Modifier,
    showSun: Boolean = true,
) {
    if (scene == null) return
    // clear sky at night has nothing to draw — skip the loop entirely
    // (the chart's own star field already owns the night sky)
    if (scene.kind == SkyScene.CLEAR && !daylight) return
    if (!ambientLoopsEnabled() || !appForegrounded()) return

    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val density = androidx.compose.ui.platform.LocalDensity.current
    val px = density.density
    // dual-tone particles — pale on dark themes, slate on light ones
    val rainColor = if (dark) Color(0xFFAFD0EE) else Color(0xFF46688A)
    val snowColor = if (dark) Color(0xFFF2F7FF) else Color(0xFF7C93AC)
    val cloudColor = cs.onSurface
    val sunColor = Color(TideTokens.SUN)
    val sunGlow = sunColor.copy(alpha = if (dark) 0.14f else 0.10f)

    // one clock for the whole scene; its period sets the weather's tempo.
    // Every wrap-around position below uses fract(phase*K + seed) with
    // INTEGER K — non-integer K would teleport particles at each loop
    // restart. Ambient kinds get long periods so K=1 reads as a slow
    // drift; precipitation loops fast.
    val period = when (scene.kind) {
        SkyScene.STORM -> 4000
        SkyScene.RAIN -> 2000
        SkyScene.SNOW -> 6000
        SkyScene.FOG -> 30000
        SkyScene.CLOUD, SkyScene.PARTLY -> 26000
        SkyScene.CLEAR -> 16000
    }
    val phase by rememberInfiniteTransition("wxParticles").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(period, easing = LinearEasing),
            RepeatMode.Restart),
        label = "phase")

    // wind vector — meteorological FROM direction → blow-toward unit
    // vector in screen space (x right, y down)
    val windK = (scene.windKmh ?: 15.0).coerceIn(0.0, 90.0)
    val toward = Math.toRadians(((scene.windDirDeg ?: 0.0) + 180.0) % 360.0)
    val wx = sin(toward).toFloat()
    val windNorm = (windK / 60.0).coerceIn(0.0, 1.2).toFloat()
    val driftDir = if (wx < -0.15f) -1f else 1f

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        /** alpha ramp — nothing precipitates over the top ~8% of the
         *  window (hero/masthead zone), full strength by ~38%. */
        fun fade(y: Float): Float {
            val f = ((y / h - 0.08f) / 0.30f).coerceIn(0f, 1f)
            return f * f * (3f - 2f * f)
        }

        when (scene.kind) {
            SkyScene.RAIN, SkyScene.STORM -> {
                val count = ((if (scene.kind == SkyScene.STORM) 80 else 54) +
                    scene.intensity * 26).toInt()
                for (i in 0 until count) {
                    val sx = hash01(i, 17)
                    val sy = hash01(i, 41)
                    val sv = hash01(i, 83)
                    val sa = hash01(i, 97)
                    val len = (10f + sv * 16f) * px
                    val fall = fract(phase + sy)
                    val y = fall * (h + len) - len * 0.5f
                    // wind carries the drop sideways as it falls; the
                    // streak leans the same way
                    val x = sx * w + wx * windNorm * fall * w * 0.08f +
                        sin(phase * 18.849556f + sa * 6.2831855f) * 1.5f * px
                    val tilt = wx * windNorm * len * 0.9f
                    drawLine(
                        rainColor.copy(alpha =
                            (0.08f + sa * 0.24f) * fade(y) *
                                scene.intensity.coerceAtLeast(0.35f)),
                        Offset(x, y), Offset(x + tilt, y + len),
                        strokeWidth = 1.1f * px)
                }
                // splash ticks where drops meet the water — short
                // horizontal flickers over the lower third; 8 integer
                // ticks per loop keeps the wrap seamless
                val splashes = 12 + (scene.intensity * 10).toInt()
                for (i in 0 until splashes) {
                    val u = fract(phase * 8f + hash01(i, 71))
                    val pulse = sin(u * 3.14159265f)
                    if (pulse <= 0.05f) continue
                    val sx = hash01(i, 73) * w
                    val sy = (0.80f + hash01(i, 79) * 0.14f) * h
                    val sl = (3f + hash01(i, 83) * 5f) * px * pulse
                    drawLine(
                        rainColor.copy(alpha = 0.30f * pulse *
                            scene.intensity.coerceAtLeast(0.4f)),
                        Offset(sx - sl, sy), Offset(sx + sl, sy),
                        strokeWidth = 1.2f * px, cap = StrokeCap.Round)
                }
                if (scene.kind == SkyScene.STORM) {
                    // two soft strikes per loop — ~80ms pulses at ≤7%
                    // alpha, far below any strobe concern
                    val flash = flashPulse(phase, 0.30f, 0.018f) +
                        flashPulse(phase, 0.66f, 0.022f)
                    if (flash > 0f) {
                        drawRect(
                            Color.White.copy(alpha = flash * 0.07f),
                            Offset.Zero, Size(w, h))
                    }
                }
            }

            SkyScene.SNOW -> {
                val count = (30 + scene.intensity * 22).toInt()
                for (i in 0 until count) {
                    val sx = hash01(i, 23)
                    val sy = hash01(i, 47)
                    val sv = hash01(i, 71)
                    val sa = hash01(i, 89)
                    val fall = fract(phase + sy)
                    val y = fall * (h + 12f * px) - 6f * px
                    val sway = sin(phase * 12.566371f + sa * 6.2831855f) *
                        (5f + windNorm * 8f) * px
                    val x = sx * w + sway + wx * windNorm * fall * w * 0.05f
                    drawCircle(
                        snowColor.copy(alpha =
                            (0.35f + sa * 0.4f) * fade(y)),
                        (1.1f + sv * 1.4f) * px, Offset(x, y))
                }
            }

            SkyScene.CLOUD, SkyScene.PARTLY, SkyScene.FOG -> {
                if (scene.kind == SkyScene.PARTLY && daylight && showSun)
                    drawMiniSun(w, h, px, phase, sunGlow, sunColor)
                if (scene.kind == SkyScene.FOG) {
                    for (i in 0 until 3) {
                        val bandH = 30f * px
                        val fy = (0.30f + i * 0.17f + hash01(i, 21) * 0.06f) * h
                        val fw = w * 1.25f
                        val drift = fract(hash01(i, 29) +
                            phase * driftDir)
                        val fx = drift * (w + fw) - fw * 0.5f
                        drawRoundRect(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                0.22f to cloudColor.copy(alpha = 0.07f),
                                0.78f to cloudColor.copy(alpha = 0.07f),
                                1f to Color.Transparent,
                                startX = fx, endX = fx + fw),
                            topLeft = Offset(fx, fy - bandH / 2f),
                            size = Size(fw, bandH),
                            cornerRadius = CornerRadius(bandH / 2f))
                    }
                } else {
                    val clouds = if (scene.kind == SkyScene.PARTLY) 2 else 4
                    for (i in 0 until clouds) {
                        val cw = (95f + hash01(i, 3) * 140f) * px
                        val chh = cw * 0.40f
                        // K ∈ {1,2} crossings per loop — parallax variety
                        // without breaking wrap seamlessness
                        val k = if (hash01(i, 7) > 0.55f) 2f else 1f
                        val speed = driftDir * k
                        val cx = fract(hash01(i, 11) + phase * speed) *
                            (w + cw * 2f) - cw
                        val cy = (0.07f + hash01(i, 5) * 0.26f) * h
                        val alpha = 0.09f + hash01(i, 13) * 0.07f
                        cloudPuff(cx, cy, cw, chh,
                            cloudColor.copy(alpha = alpha))
                    }
                }
            }

            SkyScene.CLEAR -> if (daylight && showSun)
                drawMiniSun(w, h, px, phase, sunGlow, sunColor, full = true)
        }

        // ---- wind streaks — horizontal gusts whenever the air is worth
        // feeling, under every sky kind. Count/length track the real
        // wind; the lean follows its vertical component. Integer K per
        // streak keeps the loop wrap seamless. ----
        if (windK >= 8.0) {
            val gusts = (3 + windK / 12.0).toInt().coerceIn(3, 9)
            val lean = (-cos(toward)).toFloat().coerceIn(-1f, 1f)
            for (i in 0 until gusts) {
                val len = (36f + hash01(i, 73) * 70f +
                    windNorm * 40f) * px
                val k = if (hash01(i, 79) > 0.5f) 2f else 1f
                val u = fract(hash01(i, 83) + phase * k * driftDir)
                val x = u * (w + len * 2f) - len
                val y = (0.18f + hash01(i, 89) * 0.72f) * h
                val alpha = (0.05f + hash01(i, 97) * 0.06f) * fade(y) *
                    (windK / 45.0).coerceIn(0.4, 1.0).toFloat()
                drawLine(
                    cloudColor.copy(alpha = alpha),
                    Offset(x, y),
                    Offset(x + len * driftDir, y + len * lean * 0.22f),
                    strokeWidth = 1.3f * px, cap = StrokeCap.Round)
            }
        }

        // ---- cloud shadows — soft dark pools drifting under the deck,
        // half the clouds' speed so the parallax reads as depth ----
        if (scene.kind == SkyScene.CLOUD || scene.kind == SkyScene.PARTLY ||
            scene.kind == SkyScene.STORM) {
            val shadows = if (scene.kind == SkyScene.STORM) 3 else 2
            for (i in 0 until shadows) {
                val sw = (150f + hash01(i, 101) * 160f) * px
                val k = if (hash01(i, 103) > 0.5f) 2f else 1f
                val u = fract(hash01(i, 107) + phase * k * driftDir)
                val cx = u * (w + sw * 2f) - sw
                val cy = (0.48f + hash01(i, 109) * 0.30f) * h
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.Black.copy(
                            alpha = 0.05f + hash01(i, 113) * 0.05f),
                            Color.Transparent),
                        center = Offset(cx, cy), radius = sw * 0.5f),
                    sw * 0.5f, Offset(cx, cy))
            }
        }
    }
}

/**
 * Screen-level sun layer — the bloom and shafts alone, meant to be
 * mounted on the outermost full-screen Box so the glow can wash down
 * from the top-right corner behind the header instead of being clipped
 * to an inner content window. Same gating contract as [WeatherParticles]:
 * nothing without full ambient motion, foreground, a daylight scene,
 * and a CLEAR or PARTLY sky — every other kind has no sun to draw.
 */
@Composable
fun SkySunGlow(
    scene: SceneWeather?,
    daylight: Boolean,
    modifier: Modifier = Modifier,
) {
    if (scene == null || !daylight) return
    if (scene.kind != SkyScene.CLEAR && scene.kind != SkyScene.PARTLY) return
    if (!ambientLoopsEnabled() || !appForegrounded()) return

    val sunColor = Color(TideTokens.SUN)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sunGlow = sunColor.copy(alpha = if (dark) 0.14f else 0.10f)
    val px = androidx.compose.ui.platform.LocalDensity.current.density
    val period = if (scene.kind == SkyScene.CLEAR) 16000 else 26000
    val phase by rememberInfiniteTransition("skySun").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(period, easing = LinearEasing),
            RepeatMode.Restart),
        label = "phase")

    Canvas(modifier.fillMaxSize()) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        drawMiniSun(size.width, size.height, px, phase,
            sunGlow, sunColor, full = true)
    }
}

/** Soft cumulus puff — three radial-gradient lobes, same recipe as the
 *  widget's cloud glyph but feathered for the big screen. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.cloudPuff(
    cx: Float, cy: Float, w: Float, h: Float, color: Color,
) {
    val r = w * 0.5f
    val stops = listOf(color, Color.Transparent)
    for (i in 0..2) {
        val ox = when (i) { 0 -> 0f; 1 -> -0.52f; else -> 0.55f }
        val lobe = when (i) { 0 -> 1.0f; 1 -> 0.62f; else -> 0.66f }
        val c = Offset(cx + ox * r, cy + (if (ox == 0f) -0.08f else 0.10f) * h)
        drawCircle(
            Brush.radialGradient(stops, center = c, radius = r * lobe),
            r * lobe, c)
    }
}

/** Atmospheric sun bloom + soft crepuscular light shafts (+ drifting bokeh
 *  motes when [full]). Uses wide feathered conical wedges with radial falloff
 *  instead of hard line strokes so rays feel like real sunlight on water. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniSun(
    w: Float, h: Float, px: Float, phase: Float,
    glow: Color, ray: Color, full: Boolean = false,
) {
    val gc = if (full) Offset(w * 0.86f, -h * 0.04f)
        else Offset(w * 0.82f, h * 0.10f)
    val gr = (if (full) minOf(w, h) * 0.85f else minOf(w, h) * 0.48f)
    // Multi-stop atmospheric bloom
    drawCircle(
        Brush.radialGradient(
            0f to ray.copy(alpha = if (full) 0.16f else 0.12f),
            0.35f to glow,
            0.72f to glow.copy(alpha = glow.alpha * 0.35f),
            1f to Color.Transparent,
            center = gc, radius = gr),
        gr, gc)
    // Soft conical crepuscular light shafts fanned diagonally across the sky
    val shafts = if (full) 5 else 3
    val sway = sin(phase * 6.2831855f) * 3.5f
    val shaftPath = androidx.compose.ui.graphics.Path()
    for (i in 0 until shafts) {
        val baseAngle = (if (full) 108f else 112f) + i * (if (full) 14f else 18f) + sway
        val spreadDeg = if (i % 2 == 0) 4.8f else 3.4f
        val a0 = Math.toRadians((baseAngle - spreadDeg).toDouble())
        val a1 = Math.toRadians((baseAngle + spreadDeg).toDouble())
        val len = gr * (if (i % 2 == 0) 1.05f else 0.82f)
        shaftPath.reset()
        shaftPath.moveTo(gc.x, gc.y)
        shaftPath.lineTo(gc.x + cos(a0).toFloat() * len, gc.y + sin(a0).toFloat() * len)
        shaftPath.lineTo(gc.x + cos(a1).toFloat() * len, gc.y + sin(a1).toFloat() * len)
        shaftPath.close()
        val pulse = 0.85f + 0.15f * sin(phase * 6.2831855f + i * 1.3f)
        drawPath(
            shaftPath,
            Brush.radialGradient(
                0f to ray.copy(alpha = (if (full) 0.045f else 0.038f) * pulse),
                0.55f to ray.copy(alpha = (if (full) 0.022f else 0.018f) * pulse),
                1f to Color.Transparent,
                center = gc, radius = len,
            ),
        )
    }
    if (full) {
        for (i in 0 until 10) {
            val mx = hash01(i, 31) * w
            val rise = fract(hash01(i, 37) + phase)
            val my = h * (1.04f - rise * 0.92f)
            val tw = 0.5f + 0.5f * sin(phase * 6.2831855f *
                (1 + (hash01(i, 41) * 2).toInt()) +
                hash01(i, 43) * 6.2831855f)
            val mr = (1.4f + hash01(i, 47) * 2.2f) * px
            drawCircle(
                Brush.radialGradient(
                    listOf(ray.copy(alpha = (0.06f + 0.14f * tw)), Color.Transparent),
                    center = Offset(mx, my), radius = mr * 2.2f),
                mr * 2.2f, Offset(mx, my))
        }
    }
}

/** Triangular flash envelope — 0 outside ±[hw], peaks at 1 on center. */
private fun flashPulse(u: Float, c: Float, hw: Float): Float {
    val d = abs(u - c)
    return if (d < hw) 1f - d / hw else 0f
}

private fun fract(v: Float): Float {
    val r = v % 1f
    return if (r < 0f) r + 1f else r
}
