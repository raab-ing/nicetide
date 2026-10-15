package com.nicetide.tides.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's glass vocabulary — translucent panels over the ocean gradient.
 * Dark theme renders white-on-navy glass; light theme renders frosted white.
 * All card/pill/chrome surfaces should funnel through these so the whole app
 * stays visually consistent.
 */

/** Fill for cards and pills sitting on the gradient. */
@Composable
fun glassColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
        Color.White.copy(alpha = 0.08f)
    else Color.White.copy(alpha = 0.72f)

/** Hairline edge that keeps glass cards legible on the gradient. */
@Composable
fun glassBorder(): BorderStroke = BorderStroke(
    1.dp,
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
        Color.White.copy(alpha = 0.13f)
    else Color(0xFF0D2436).copy(alpha = 0.08f),
)

/** Rounded translucent card — the default content container. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        color = glassColor(),
        border = glassBorder(),
        content = content,
    )
}

/** Circular glass icon button — used for header controls. When [spinning]
 *  the icon rotates slowly — direct feedback under the finger that pressed it.
 *  Pressed, the whole button squashes a touch. Loops only while visible and
 *  motion is allowed. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    description: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    spinning: Boolean = false,
) {
    // loading feedback is active, not ambient — it still runs under "subtle"
    // motion; only "off" (or a 0 animator scale) freezes it
    val live = motionEnabled() && appForegrounded()
    val angle by if (spinning && live)
        rememberInfiniteTransition(label = "spin").animateFloat(
            0f, 360f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(900)),
            label = "angle")
    else androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    val (pressSrc, pressScale) = rememberPressScale()
    Surface(
        modifier = modifier.size(48.dp)   // Material minimum touch target
            .graphicsLayer {
                scaleX = pressScale.value; scaleY = pressScale.value
            },
        shape = CircleShape,
        color = glassColor(),
        border = glassBorder(),
        onClick = onClick,
        interactionSource = pressSrc,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            modifier = Modifier.padding(10.dp)
                .graphicsLayer { rotationZ = angle },
        )
    }
}

/** Centered two-line location pill from the reference design. */
@Composable
fun LocationPill(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (pressSrc, pressScale) = rememberPressScale()
    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale.value; scaleY = pressScale.value },
        shape = RoundedCornerShape(18.dp),
        color = glassColor(),
        border = glassBorder(),
        onClick = onClick,
        interactionSource = pressSrc,
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            androidx.compose.foundation.layout.Column(
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
            ) {
                androidx.compose.material3.Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    val subSpec = motionSpec(androidx.compose.animation.core.tween<
                        Float>(TideMotion.SNAPPY))
                    androidx.compose.animation.AnimatedContent(
                        targetState = subtitle,
                        transitionSpec = {
                            fadeIn(subSpec) togetherWith fadeOut(subSpec)
                        },
                        label = "pillSub",
                    ) { text ->
                        androidx.compose.material3.Text(
                            text,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = "Change location",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 4.dp).size(16.dp),
            )
        }
    }
}

/**
 * Loading indicator in the app's own vocabulary: two overlapping sine waves
 * travelling across a short strip — a water surface, not a spinner. With
 * reduced motion it renders a static wave, still readable as "in progress".
 */
@Composable
fun WaterlineLoader(modifier: Modifier = Modifier) {
    val ambient = motionEnabled() && appForegrounded()
    val phase by rememberInfiniteTransition(label = "waterline").run {
        if (ambient) animateFloat(0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(2200)),
            label = "p")
        else androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    }
    val color = MaterialTheme.colorScheme.primary
    val echo = MaterialTheme.colorScheme.secondary
    androidx.compose.foundation.Canvas(
        modifier.width(140.dp).height(20.dp)) {
        val w = size.width; val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val mid = h / 2f
        fun wave(freq: Double, amp: Float, phaseShift: Double) =
            androidx.compose.ui.graphics.Path().apply {
                var x = 0f
                var first = true
                while (x <= w) {
                    val y = mid + kotlin.math.sin(
                        x / w * Math.PI * freq + phase * Math.PI * 2 + phaseShift
                    ).toFloat() * amp
                    if (first) { moveTo(x, y); first = false } else lineTo(x, y)
                    x += 4f
                }
            }
        drawPath(wave(4.0, h * 0.32f, 0.0), color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        drawPath(wave(3.4, h * 0.26f, 1.9), echo.copy(alpha = 0.55f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
    }
}
