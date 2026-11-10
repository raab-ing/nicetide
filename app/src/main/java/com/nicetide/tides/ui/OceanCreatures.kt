package com.nicetide.tides.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.sin

/** Deterministic 0..1 hash — stable per-star/critter positions with zero
 *  allocation (Random can't live in the draw loop). Shared by the chart,
 *  MiniCurve and the particle overlay. */
internal fun hash01(a: Int, b: Int): Float {
    var h = a * 374761393 + b * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private fun fract(v: Float) = v - floor(v)

/** Small lifebuoy riding the waterline — classic red hull, pale float,
 *  mast + pennant. `center.y` is the water surface; the hull sits just
 *  above it with a soft shadow on the water. Rocked by [rockDeg].
 *  [scale] adapts the creature to the canvas — the compact Tables card
 *  gets a proportionally smaller float than the Today hero.
 *  Shared by TideChart (Charts tab) and MiniCurve (Today hero). */
internal fun DrawScope.drawBuoy(
    center: Offset,
    rockDeg: Float,
    density: Density,
    hull: Color,
    floatC: Color,
    flagC: Color,
    scale: Float = 1f,
) {
    val s = with(density) { 1.45f.dp.toPx() } * scale
    drawOval(
        hull.copy(alpha = hull.alpha * 0.22f),
        topLeft = Offset(center.x - 5.5f * s, center.y + 0.6f * s),
        size = Size(11f * s, 2.6f * s),
    )
    rotate(rockDeg, pivot = center) {
        drawCircle(hull, 4.8f * s, Offset(center.x, center.y - 3.6f * s))
        drawCircle(floatC, 2.6f * s, Offset(center.x, center.y - 4.5f * s))
        drawRect(
            floatC,
            topLeft = Offset(center.x - 0.55f * s, center.y - 10.6f * s),
            size = Size(1.1f * s, 4.6f * s),
        )
        val flag = Path().apply {
            moveTo(center.x + 0.55f * s, center.y - 10.5f * s)
            lineTo(center.x + 4.8f * s, center.y - 9.3f * s)
            lineTo(center.x + 0.55f * s, center.y - 8.1f * s)
            close()
        }
        drawPath(flag, flagC)
    }
}

/** Tiny crab on the seabed — low silhouette so it reads as wildlife, not
 *  a data mark. Claws and facing follow [dir] (±1).
 *  Shared by TideChart (Charts tab) and MiniCurve (Today hero). */
internal fun DrawScope.drawCrab(
    center: Offset,
    dir: Float,
    density: Density,
    color: Color,
    scale: Float = 1f,
) {
    val s = with(density) { 1.5f.dp.toPx() } * scale
    val lw = with(density) { 1.4f.dp.toPx() } * scale
    for (i in 0..1) {
        val side = if (i == 0) -1f else 1f
        drawLine(color,
            Offset(center.x + side * 3.6f * s, center.y - 1f * s),
            Offset(center.x + side * 6.8f * s, center.y + 1.6f * s), lw)
        drawLine(color,
            Offset(center.x + side * 3f * s, center.y + 0.6f * s),
            Offset(center.x + side * 6.2f * s, center.y + 2.8f * s), lw)
    }
    drawOval(
        color,
        topLeft = Offset(center.x - 5f * s, center.y - 3.4f * s),
        size = Size(10f * s, 6.4f * s),
    )
    val fx = center.x + dir * 5.4f * s
    drawCircle(color, 1.7f * s, Offset(fx, center.y - 3.5f * s))
    drawCircle(color, 1.35f * s, Offset(fx + dir * 1.8f * s, center.y - 4.7f * s))
    // second claw on the trailing side — a touch smaller, the way a real
    // shore crab's pair reads
    val bx = center.x - dir * 5f * s
    drawCircle(color, 1.35f * s, Offset(bx, center.y - 3.3f * s))
    drawCircle(color, 1.05f * s, Offset(bx - dir * 1.5f * s, center.y - 4.2f * s))
    drawLine(color,
        Offset(center.x - 1.5f * s, center.y - 3f * s),
        Offset(center.x - 1.5f * s, center.y - 4.7f * s), lw * 0.8f)
    drawLine(color,
        Offset(center.x + 1.5f * s, center.y - 3f * s),
        Offset(center.x + 1.5f * s, center.y - 4.7f * s), lw * 0.8f)
    drawCircle(color, 0.75f * s, Offset(center.x - 1.5f * s, center.y - 5f * s))
    drawCircle(color, 0.75f * s, Offset(center.x + 1.5f * s, center.y - 5f * s))
}

/** Wake rings trailing the buoy — two ellipses phase-offset behind the
 *  bob, expanding and fading. [sceneT] is the shared 0..1 scene clock;
 *  two expansions per loop keeps the wrap seamless. Drawn before the
 *  buoy hull so the rings read as water displaced around it. */
internal fun DrawScope.drawBuoyWake(
    centerX: Float,
    waterY: Float,
    sceneT: Float,
    density: Density,
    color: Color,
) {
    val cycle = sceneT * 2f                       // 2 rings per 9s loop
    for (j in 0..1) {
        val u = fract(cycle - j * 0.5f)           // 0→1 expansion progress
        val r = (6f + 16f * u) * with(density) { 1.dp.toPx() }
        drawOval(
            color.copy(alpha = (1f - u) * 0.14f),
            topLeft = Offset(centerX - r * 2.2f, waterY + 0.5f * with(density) { 1.dp.toPx() }),
            size = Size(r * 4.4f, r * 0.9f),
        )
    }
}

/** Seeded stars inside night-shade spans — same recipe TideChart used
 *  inline, shared so MiniCurve's hero gets the same sky. [sceneT] is
 *  the shared 0..1 clock; twinkle rates are integer cycles per loop so
 *  nothing pops at wrap. x-mapping params mirror each canvas's own
 *  time→x transform (origin millis, span millis, px offset, px span). */
internal fun DrawScope.drawNightStars(
    spans: List<LongRange>,
    xOriginMillis: Long,
    xSpanMillis: Long,
    xOffsetPx: Float,
    xScalePx: Float,
    topY: Float,
    chartH: Float,
    sceneT: Float,
    starColor: Color,
    density: Density,
    maxCount: Int,
) {
    if (sceneT < 0f) return
    fun x(t: Long) = xOffsetPx +
        ((t - xOriginMillis).toFloat() / xSpanMillis) * xScalePx
    for (r in spans) {
        val bx0 = x(r.first)
        val bw = x(r.last) - bx0
        // seed by the night's own start hour — the field stays put as
        // the window scrolls instead of reshuffling per span
        val spanSeed = (r.first / 3_600_000L).toInt()
        val minW = with(density) { 30.dp.toPx() }
        if (bw <= minW) continue
        val count = (bw / minW).toInt().coerceIn(6, maxCount)
        for (i in 0 until count) {
            val h1 = hash01(spanSeed * 131 + i, 7)
            val h2 = hash01(spanSeed * 131 + i, 29)
            val h3 = hash01(spanSeed * 131 + i, 53)
            val sx = bx0 + h1 * bw
            val sy = topY + h2 * chartH * 0.94f
            val tw = 0.5f + 0.5f * sin(
                sceneT * 6.2831855f * (1 + (h3 * 3).toInt()) +
                    h1 * 6.2831855f)
            drawCircle(
                starColor.copy(alpha = (0.10f + 0.5f * tw) *
                    (0.35f + 0.65f * h2)),
                with(density) { (0.8f + h3 * 1.5f).dp.toPx() },
                Offset(sx, sy))
        }
    }
}
