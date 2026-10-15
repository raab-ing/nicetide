package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nicetide.tides.data.Appearance
import com.nicetide.tides.ui.theme.ThemePreset
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideSpace
import com.nicetide.tides.ui.theme.gradientStops
import com.nicetide.tides.ui.theme.schemeFor
import kotlin.math.roundToInt

/**
 * The personalization studio's visual building blocks: the theme gallery,
 * the live preview surface, the per-role color editor with an HSV picker,
 * and the contrast guard. Everything reacts instantly — the whole app is
 * the preview; these surfaces just make the palette legible at a glance.
 */

// ---------------------------------------------------------------- gallery

/** One preset in the gallery — a miniature of its world: gradient, water
 *  curve, ink. Selecting it paints the entire app. */
@Composable
fun ThemeCard(
    preset: ThemePreset,
    selected: Boolean,
    systemDark: Boolean,
    appearance: Appearance,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stops = gradientStops(preset.id, Appearance.DEFAULT, systemDark)
    val scheme = schemeFor(preset.id, systemDark)
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clickable(onClick = onSelect)
            .semantics {
                role = Role.Tab
                this.selected = selected
                contentDescription = "${preset.title} theme, ${preset.blurb}" +
                    if (selected) ", selected" else ""
            },
    ) {
        Box(
            Modifier.fillMaxWidth().height(84.dp)
                .clip(RoundedCornerShape(TideRadius.M))
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) cs.primary
                        else cs.onSurface.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(TideRadius.M)),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(stops))
                // the signature curve rendered in the preset's own ink
                val w = size.width; val h = size.height
                val wave = Path()
                var x = 0f
                while (x <= w) {
                    val y = h * 0.62f - kotlin.math.sin(x / w * Math.PI * 2.2)
                        .toFloat() * h * 0.22f
                    if (x == 0f) wave.moveTo(x, y) else wave.lineTo(x, y)
                    x += w / 48f
                }
                val fill = Path().apply {
                    addPath(wave); lineTo(w, h); lineTo(0f, h); close()
                }
                drawPath(fill, scheme.primary.copy(alpha = 0.28f))
                drawPath(wave, scheme.onSurface.copy(alpha = 0.85f),
                    style = Stroke(2.4f.dp.toPx()))
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(7.dp)
                        .size(20.dp).clip(CircleShape)
                        .background(cs.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Check, "Selected",
                        tint = cs.onPrimary, modifier = Modifier.size(13.dp))
                }
            }
        }
        Text(preset.title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(top = 5.dp))
        Text(preset.blurb,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurface.copy(alpha = 0.55f), maxLines = 1)
    }
}

// --------------------------------------------------------------- preview

/**
 * A live miniature of the whole app — gradient, curve, fill, markers, text —
 * drawn with the *effective* colors so it previews presets and overrides at
 * once. The real preview is the app itself; this is the swatch.
 */
@Composable
fun AppearancePreview(modifier: Modifier = Modifier, imperial: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val palette = LocalTidePaletteHolder()
    val stops = remember(cs) { listOf(cs.background, cs.surfaceVariant, cs.primary.copy(alpha = 0.35f)) }
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TideRadius.M),
        border = glassBorder(),
        color = Color.Transparent,
    ) {
        Column {
            Canvas(Modifier.fillMaxWidth().height(84.dp)) {
                val w = size.width; val h = size.height
                drawRect(Brush.verticalGradient(stops))
                val wave = Path()
                var x = 0f
                while (x <= w) {
                    val y = h * 0.62f - kotlin.math.sin(x / w * Math.PI * 1.7)
                        .toFloat() * h * 0.24f
                    if (x == 0f) wave.moveTo(x, y) else wave.lineTo(x, y)
                    x += w / 60f
                }
                val fill = Path().apply {
                    addPath(wave); lineTo(w, h); lineTo(0f, h); close()
                }
                drawPath(fill, (palette.fill ?: cs.primary).copy(alpha = 0.3f))
                drawPath(wave, (palette.curve ?: cs.onSurface).copy(alpha = 0.92f),
                    style = Stroke(2.6f.dp.toPx()))
                // extremum markers on the crests
                drawCircle(palette.markerHigh ?: cs.onSurface, 4.dp.toPx(),
                    Offset(w * 0.21f, h * 0.38f))
                drawCircle(palette.markerLow ?: cs.onSurface, 4.dp.toPx(),
                    Offset(w * 0.74f, h * 0.86f))
            }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp)) {
                Text(Format.heightWithUnit(
                    3.78, if (imperial) "ft" else "m"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text("High tide  ·  6:12 AM",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant)
            }
        }
    }
}

/** Resolved palette values — the chart layer's view of the user's colors. */
@Composable
private fun LocalTidePaletteHolder() = com.nicetide.tides.ui.theme.LocalTidePalette.current

// -------------------------------------------------------------- color lab

/** Roles the user can paint — label, getter, setter on Appearance. */
data class ColorRole(
    val label: String,
    val hint: String,
    val get: (Appearance) -> Long?,
    val set: (Appearance, Long?) -> Appearance,
)

val COLOR_ROLES = listOf(
    ColorRole("Accent", "Pills, selected states, buttons",
        { it.accent }, { a, v -> a.copy(accent = v) }),
    ColorRole("Secondary accent", "Subtle highlights",
        { it.accent2 }, { a, v -> a.copy(accent2 = v) }),
    ColorRole("Background", "Canvas — the gradient blooms from it",
        { it.background }, { a, v -> a.copy(background = v) }),
    ColorRole("Surface", "Cards and glass panels",
        { it.surface }, { a, v -> a.copy(surface = v) }),
    ColorRole("Curve", "The tide line on charts",
        { it.curve }, { a, v -> a.copy(curve = v) }),
    ColorRole("Water fill", "Wash beneath the curve",
        { it.fill }, { a, v -> a.copy(fill = v) }),
    ColorRole("High-tide marker", "Crest dots on charts",
        { it.markerHigh }, { a, v -> a.copy(markerHigh = v) }),
    ColorRole("Low-tide marker", "Trough dots on charts",
        { it.markerLow }, { a, v -> a.copy(markerLow = v) }),
    ColorRole("Text", "Headlines and labels",
        { it.text }, { a, v -> a.copy(text = v) }),
    ColorRole("Secondary text", "Captions and metadata",
        { it.textSecondary }, { a, v -> a.copy(textSecondary = v) }),
)

/** Resolve a role to its effective color under the current scheme. */
fun resolvedRole(role: ColorRole, appearance: Appearance, cs: androidx.compose.material3.ColorScheme): Color =
    role.get(appearance)?.let { Color(it.toInt()) } ?: when (role.label) {
        "Accent" -> cs.primary
        "Secondary accent" -> cs.secondary
        "Background" -> cs.background
        "Surface" -> cs.surfaceVariant
        "Curve" -> cs.onSurface
        "Water fill" -> cs.primary
        "High-tide marker" -> cs.onSurface
        "Low-tide marker" -> cs.onSurface
        "Text" -> cs.onSurface
        else -> cs.onSurfaceVariant
    }

/** One row: dot + name + current hex, expanding to the picker. */
@Composable
fun ColorRoleRow(
    role: ColorRole,
    appearance: Appearance,
    onChange: (Appearance) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val override = role.get(appearance)
    val current = resolvedRole(role, appearance, cs)
    Column {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(TideRadius.S))
                .clickable { open = !open }
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp).clip(CircleShape)
                    .background(current)
                    .border(1.dp, cs.onSurface.copy(alpha = 0.2f), CircleShape))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(role.label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (override != null)
                        "#%06X".format(override and 0xFFFFFF)
                    else role.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant)
            }
            Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (open) "Collapse" else "Edit ${role.label}",
                tint = cs.onSurfaceVariant)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = androidx.compose.animation.expandVertically(
                motionSpec(androidx.compose.animation.core.tween(
                    TideMotion.SETTLE, easing = TideMotion.EaseOut))) +
                androidx.compose.animation.fadeIn(
                    motionSpec(androidx.compose.animation.core.tween(
                        TideMotion.SETTLE))),
            exit = androidx.compose.animation.shrinkVertically(
                motionSpec(androidx.compose.animation.core.tween(
                    TideMotion.SNAPPY))) +
                androidx.compose.animation.fadeOut(
                    motionSpec(androidx.compose.animation.core.tween(
                        TideMotion.SNAPPY))),
        ) {
            ColorPicker(
                current = current,
                onPick = { onChange(role.set(appearance, it.toArgb().toLong() and 0xFFFFFFFFL)) },
                onReset = { onChange(role.set(appearance, null)) },
                hasOverride = override != null,
            )
        }
    }
}

/**
 * Curated swatches + a full HSV field. The swatches cover the ocean palette
 * families; the hue bar + saturation/value square give complete freedom.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(
    current: Color,
    onPick: (Color) -> Unit,
    onReset: () -> Unit,
    hasOverride: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    // curated: ocean blues/greens, warm accents, neutrals — a starting net
    val swatches = listOf(
        0xFF4FA8E0, 0xFF1D84CE, 0xFF2A9D8F, 0xFF3FC8BC,
        0xFF5EE0D2, 0xFF4FC3F7, 0xFF66BB6A, 0xFF26A69A,
        0xFFFF9E6B, 0xFFFF8A65, 0xFFFF6B5E, 0xFFBA68C8,
        0xFFFFD54F, 0xFF546E7A, 0xFFEAF6FD, 0xFF0B1F33,
        0xFF16304A, 0xFF1E0C14, 0xFF03161E, 0xFF000000,
    ).map { Color(it.toInt()) }
    var hsv by remember(current.toArgb()) {
        mutableStateOf(FloatArray(3).also {
            android.graphics.Color.colorToHSV(current.toArgb(), it)
        })
    }
    Column(modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        // swatch grid
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            swatches.forEach { c ->
                val isSel = c.toArgb() == current.toArgb()
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(c)
                        .border(
                            width = if (isSel) 3.dp else 1.dp,
                            color = if (isSel) cs.primary
                                else cs.onSurface.copy(alpha = 0.25f),
                            shape = CircleShape)
                        .semantics { contentDescription = "Color #%06X".format(c.toArgb() and 0xFFFFFF) }
                        .clickable { onPick(c) })
            }
        }
        // hue bar — tap/drag anywhere to slide the hue
        Box(
            Modifier.padding(top = 12.dp).fillMaxWidth().height(28.dp)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        hsv[0] = (p.x / size.width).coerceIn(0f, 1f) * 360f
                        onPick(Color.hsv(hsv[0], hsv[1].coerceAtLeast(0.05f),
                            hsv[2].coerceAtLeast(0.15f)))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        hsv[0] = (change.position.x / size.width).coerceIn(0f, 1f) * 360f
                        onPick(Color.hsv(hsv[0], hsv[1].coerceAtLeast(0.05f),
                            hsv[2].coerceAtLeast(0.15f)))
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(
                    (0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
            }
            // hue thumb
            val hueX = hsv[0] / 360f
            Canvas(Modifier.fillMaxSize()) {
                val tx = hueX * size.width
                drawCircle(Color.White, 4.dp.toPx(),
                    Offset(tx.coerceIn(6f, size.width - 6f), size.height / 2))
                drawCircle(Color.White.copy(alpha = 0.35f), 6.dp.toPx(),
                    Offset(tx.coerceIn(6f, size.width - 6f), size.height / 2))
            }
        }
        // saturation × value square
        Box(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(110.dp)
                .clip(RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        hsv[1] = (p.x / size.width).coerceIn(0f, 1f)
                        hsv[2] = (1f - p.y / size.height).coerceIn(0f, 1f)
                        onPick(Color.hsv(hsv[0], hsv[1], hsv[2]))
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        hsv[1] = (change.position.x / size.width).coerceIn(0f, 1f)
                        hsv[2] = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        onPick(Color.hsv(hsv[0], hsv[1], hsv[2]))
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.horizontalGradient(
                    listOf(Color.White, Color.hsv(hsv[0], 1f, 1f))))
                drawRect(Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black)))
                val px = hsv[1] * size.width
                val py = (1f - hsv[2]) * size.height
                drawCircle(Color.White, 7.dp.toPx(), Offset(px, py),
                    style = Stroke(2.dp.toPx()))
                drawCircle(Color.hsv(hsv[0], hsv[1], hsv[2]), 5.5.dp.toPx(),
                    Offset(px, py))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(current)
                .border(1.dp, cs.onSurface.copy(alpha = 0.25f), CircleShape))
            Text(
                "#%06X".format(current.toArgb() and 0xFFFFFF),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 8.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            if (hasOverride) {
                TextButton(onClick = onReset) { Text("Reset to theme") }
            }
        }
    }
}

// ------------------------------------------------------------- contrast

/** WCAG contrast ratio between two colors — the readability guard. */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance().toFloat(); val lb = b.luminance().toFloat()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** Amber chip listing any role pair that dips below readable contrast.
 *  Returns the list of problems so callers can render or omit the chip. */
fun contrastProblems(
    appearance: Appearance,
    cs: androidx.compose.material3.ColorScheme,
): List<String> {
    val problems = mutableListOf<String>()
    val text = appearance.text?.let { Color(it.toInt()) } ?: cs.onSurface
    val text2 = appearance.textSecondary?.let { Color(it.toInt()) } ?: cs.onSurfaceVariant
    val bg = appearance.background?.let { Color(it.toInt()) } ?: cs.surface
    val surf = appearance.surface?.let { Color(it.toInt()) } ?: cs.surfaceVariant
    if (contrastRatio(text, bg) < 3.5f)
        problems += "Text vs background"
    if (contrastRatio(text, surf) < 3.5f)
        problems += "Text vs cards"
    if (contrastRatio(text2, bg) < 2.2f)
        problems += "Secondary text vs background"
    appearance.curve?.let { c ->
        if (contrastRatio(Color(c.toInt()), bg) < 1.8f)
            problems += "Curve vs background"
    }
    appearance.fill?.let { f ->
        if (contrastRatio(Color(f.toInt()), bg) < 1.4f)
            problems += "Fill vs background"
    }
    return problems
}

@Composable
fun ContrastWarning(problems: List<String>) {
    if (problems.isEmpty()) return
    val warn = Color(com.nicetide.tides.ui.theme.TideTokens.WARNING)
    Surface(
        color = warn.copy(alpha = 0.14f),
        shape = RoundedCornerShape(TideRadius.S),
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = TideSpace.ScreenEdge, vertical = 6.dp),
    ) {
        Text(
            "Readability may suffer: " + problems.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = warn,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}
