package com.nicetide.tides.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import com.nicetide.tides.data.Appearance
import com.nicetide.tides.ui.TideMotion
import com.nicetide.tides.ui.motionSpec

/**
 * Deep-ocean navy surfaces, crisp off-white text, one seafoam accent reserved
 * for active state and critical information. Semantic colors (amber Now/sun,
 * moon tones) live in TideTokens and stay separate from the accent.
 */
val OceanDark = darkColorScheme(
    primary = Color(TideTokens.PRIMARY),
    onPrimary = Color(0xFF04121E),
    primaryContainer = Color(0xFF17415F),
    onPrimaryContainer = Color(0xFFC9E7FA),
    secondary = Color(0xFF8FA9BC),
    secondaryContainer = Color(0xFF1B3346),
    onSecondaryContainer = Color(0xFFD2E4F0),
    background = Color(TideTokens.GRAD_TOP),
    onBackground = Color(0xFFEAF2F7),
    surface = Color(TideTokens.GRAD_TOP),
    onSurface = Color(0xFFEAF2F7),
    surfaceVariant = Color(0xFF16304A),
    onSurfaceVariant = Color(0xFF9FB8C8),
    outline = Color(0xFF2C4A66),
)

/** Abyss — AMOLED variant: true-black surfaces, the same azure accent. The
 *  gradient blooms barely-visible deep water at the bottom edge. */
val OceanAmoled = darkColorScheme(
    primary = Color(TideTokens.PRIMARY),
    onPrimary = Color(0xFF04121E),
    primaryContainer = Color(0xFF10344E),
    onPrimaryContainer = Color(0xFFC9E7FA),
    secondary = Color(0xFF8FA9BC),
    secondaryContainer = Color(0xFF0E1E2B),
    onSecondaryContainer = Color(0xFFD2E4F0),
    background = Color(TideTokens.ABYSS_TOP),
    onBackground = Color(0xFFEAF2F7),
    surface = Color(TideTokens.ABYSS_TOP),
    onSurface = Color(0xFFEAF2F7),
    surfaceVariant = Color(0xFF0C1A28),
    onSurfaceVariant = Color(0xFF93AEBE),
    outline = Color(0xFF1E3448),
)

/** Aurora — the expressive variant: violet-indigo water, aurora-teal accent. */
val OceanAurora = darkColorScheme(
    primary = Color(TideTokens.AURORA_PRIMARY),
    onPrimary = Color(0xFF052420),
    primaryContainer = Color(0xFF2A2050),
    onPrimaryContainer = Color(0xFFDCFBF6),
    secondary = Color(0xFFA493C9),
    secondaryContainer = Color(0xFF2C2148),
    onSecondaryContainer = Color(0xFFE6DEFA),
    background = Color(TideTokens.AURORA_TOP),
    onBackground = Color(0xFFF0EBFA),
    surface = Color(TideTokens.AURORA_TOP),
    onSurface = Color(0xFFF0EBFA),
    surfaceVariant = Color(0xFF2A1F4A),
    onSurfaceVariant = Color(0xFFB5A8D4),
    outline = Color(0xFF443A6B),
)

val OceanLight = lightColorScheme(
    primary = Color(0xFF1D84CE),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9E7FA),
    onPrimaryContainer = Color(0xFF0A2F4A),
    secondary = Color(0xFF4A6B7C),
    secondaryContainer = Color(0xFFD8EAE2),
    onSecondaryContainer = Color(0xFF0D2436),
    background = Color(TideTokens.GRAD_TOP_L),
    onBackground = Color(0xFF0D2436),
    surface = Color(0xFFF6FBFE),
    onSurface = Color(0xFF0D2436),
    surfaceVariant = Color(0xFFE1EDF5),
    onSurfaceVariant = Color(0xFF40607A),
    outline = Color(0xFF9FBECD),
)

/** Sea Glass — soft aqua light theme: warm off-white, seafoam-teal accent. */
val SeaGlass = lightColorScheme(
    primary = Color(0xFF2A9D8F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8EDE4),
    onPrimaryContainer = Color(0xFF06332E),
    secondary = Color(0xFF5B8A80),
    secondaryContainer = Color(0xFFD8EDE6),
    onSecondaryContainer = Color(0xFF0D2E29),
    background = Color(0xFFEFF7F4),
    onBackground = Color(0xFF123B36),
    surface = Color(0xFFF8FCFA),
    onSurface = Color(0xFF123B36),
    surfaceVariant = Color(0xFFDCEDE7),
    onSurfaceVariant = Color(0xFF4A6B64),
    outline = Color(0xFF9DBFB6),
)

/** Sunset Coast — warm dusk: deep plum water, coral accent, sandy text. */
val SunsetCoast = darkColorScheme(
    primary = Color(0xFFFF9E6B),
    onPrimary = Color(0xFF2A0E04),
    primaryContainer = Color(0xFF5A2E1F),
    onPrimaryContainer = Color(0xFFFFE0CE),
    secondary = Color(0xFFE8A89A),
    secondaryContainer = Color(0xFF42242E),
    onSecondaryContainer = Color(0xFFFFDCD2),
    background = Color(0xFF1E0C14),
    onBackground = Color(0xFFFFE9DD),
    surface = Color(0xFF1E0C14),
    onSurface = Color(0xFFFFE9DD),
    surfaceVariant = Color(0xFF3A1E2C),
    onSurfaceVariant = Color(0xFFC8A096),
    outline = Color(0xFF5A3A44),
)

/** Deep Pacific — dark teal water, rich blue-green accent. */
val DeepPacific = darkColorScheme(
    primary = Color(0xFF3FC8BC),
    onPrimary = Color(0xFF03231F),
    primaryContainer = Color(0xFF114549),
    onPrimaryContainer = Color(0xFFCBF3EE),
    secondary = Color(0xFF7FA8A4),
    secondaryContainer = Color(0xFF113A3E),
    onSecondaryContainer = Color(0xFFD8EDE9),
    background = Color(0xFF03161E),
    onBackground = Color(0xFFDCF5F0),
    surface = Color(0xFF03161E),
    onSurface = Color(0xFFDCF5F0),
    surfaceVariant = Color(0xFF0A3440),
    onSurfaceVariant = Color(0xFF88B8B0),
    outline = Color(0xFF1E5058),
)

/** Minimal — quiet neutral light theme: near-flat surfaces, slate accent. */
val Minimal = lightColorScheme(
    primary = Color(0xFF546E7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7E0E4),
    onPrimaryContainer = Color(0xFF182A32),
    secondary = Color(0xFF78909C),
    secondaryContainer = Color(0xFFE4E9EC),
    onSecondaryContainer = Color(0xFF263238),
    background = Color(0xFFFAFBFC),
    onBackground = Color(0xFF263238),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF263238),
    surfaceVariant = Color(0xFFECEFF1),
    onSurfaceVariant = Color(0xFF546E7A),
    outline = Color(0xFFB0BEC5),
)

/** Curated themes — presets, not a ceiling. Order is gallery order. */
data class ThemePreset(val id: String, val title: String, val blurb: String)

val THEME_PRESETS = listOf(
    ThemePreset("system",   "System",        "Follows the device"),
    ThemePreset("midnight", "Midnight Ocean","Deep navy · luminous cyan"),
    ThemePreset("abyss",    "Abyss",         "True black · AMOLED"),
    ThemePreset("arctic",   "Arctic",        "Clean white · cool blue"),
    ThemePreset("seaglass", "Sea Glass",     "Soft aqua · coastal"),
    ThemePreset("sunset",   "Sunset Coast",  "Warm coral · dusk"),
    ThemePreset("pacific",  "Deep Pacific",  "Dark teal depths"),
    ThemePreset("aurora",   "Aurora",        "Violet atmosphere"),
    ThemePreset("minimal",  "Minimal",       "Quiet and flat"),
)

/** User chart-color overrides — the bridge between the Material scheme
 *  (Compose widgets) and the native-canvas renderers (MiniCurve/TideChart).
 *  Fields are nullable: null means "use this renderer's designed default",
 *  which differs per chart (hero curve draws ink, the full chart draws
 *  accent). */
data class TidePalette(
    val curve: Color? = null,
    val fill: Color? = null,
    val markerHigh: Color? = null,
    val markerLow: Color? = null,
)

val LocalTidePalette = compositionLocalOf { TidePalette() }

fun themeIsDark(theme: String, systemDark: Boolean): Boolean = when (theme) {
    "arctic", "seaglass", "minimal" -> false
    "system" -> systemDark
    else -> true
}

/** Base scheme for a preset id — "system" resolves against [systemDark]. */
fun schemeFor(theme: String, systemDark: Boolean): ColorScheme = when (theme) {
    "abyss" -> OceanAmoled
    "arctic" -> OceanLight
    "seaglass" -> SeaGlass
    "sunset" -> SunsetCoast
    "pacific" -> DeepPacific
    "aurora" -> OceanAurora
    "minimal" -> Minimal
    else -> if (systemDark) OceanDark else OceanLight // midnight + system
}

/** Text color that reads on [c] — used for onPrimary when accent is custom. */
fun bestOn(c: Color): Color =
    if (c.luminance() > 0.45f) Color(0xFF0A1A26) else Color.White

/** Nine selectable presets plus per-role color overrides. The overrides are
 *  layered on top of the chosen preset — the preset stays the base for
 *  anything the user hasn't touched. */
@Composable
fun NiceTideTheme(
    theme: String = "midnight",
    appearance: Appearance = Appearance.DEFAULT,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = themeIsDark(theme, systemDark)
    val base = schemeFor(theme, systemDark)

    val scheme = if (!appearance.hasOverrides) base else {
        val bg = appearance.background?.let(::Color)
        val surf = appearance.surface?.let(::Color)
        val text = appearance.text?.let(::Color)
        val text2 = appearance.textSecondary?.let(::Color)
        val accent = appearance.accent?.let(::Color)
        val accent2 = appearance.accent2?.let(::Color)
        base.copy(
            primary = accent ?: base.primary,
            onPrimary = accent?.let(::bestOn) ?: base.onPrimary,
            primaryContainer = accent?.let { lerp(it, bg ?: base.background, 0.55f) }
                ?: base.primaryContainer,
            onPrimaryContainer = accent?.let { bestOn(base.primaryContainer) }
                ?: base.onPrimaryContainer,
            secondary = accent2 ?: base.secondary,
            background = bg ?: base.background,
            onBackground = text ?: base.onBackground,
            surface = bg ?: surf ?: base.surface,
            onSurface = text ?: base.onSurface,
            surfaceVariant = surf ?: base.surfaceVariant,
            onSurfaceVariant = text2 ?: base.onSurfaceVariant,
        )
    }

    val palette = TidePalette(
        curve = appearance.curve?.let(::Color),
        fill = appearance.fill?.let(::Color),
        markerHigh = appearance.markerHigh?.let(::Color),
        markerLow = appearance.markerLow?.let(::Color),
    )

    // status/nav bar icon contrast follows the app theme, not just system —
    // the bars themselves are transparent (edge-to-edge) so the surface color
    // bleeds to the screen edge
    val view = LocalContext.current as? Activity
    SideEffect {
        view?.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    // launcher icon + splash follow the palette — keyed on the resolved
    // scheme so "system" flips icon variants when the device goes dark/light
    val iconCtx = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(theme, dark) {
        com.nicetide.tides.AppIconSync.apply(iconCtx, theme)
    }
    MaterialTheme(colorScheme = scheme.morphed(), typography = NiceTideTypography) {
        CompositionLocalProvider(LocalTidePalette provides palette, content = content)
    }
}

/**
 * Sweeps the scheme's main roles through the shared morph spec instead of
 * snapping them — a theme change lerps surfaces, text, and accents over the
 * same duration as the canvas gradient so the whole screen shifts as one
 * element rather than flashing. Honors reduced-motion via [motionSpec].
 */
@Composable
private fun ColorScheme.morphed(): ColorScheme {
    @Composable
    fun c(v: Color): Color =
        animateColorAsState(v, motionSpec(tween(TideMotion.MORPH,
            easing = TideMotion.EaseOut)), label = "scheme").value
    return copy(
        primary = c(primary), onPrimary = c(onPrimary),
        primaryContainer = c(primaryContainer), onPrimaryContainer = c(onPrimaryContainer),
        secondary = c(secondary), background = c(background),
        onBackground = c(onBackground), surface = c(surface),
        onSurface = c(onSurface), surfaceVariant = c(surfaceVariant),
        onSurfaceVariant = c(onSurfaceVariant), outline = c(outline),
        error = c(error),
    )
}

/**
 * The three canvas gradient stops for [theme] + [appearance]. A custom
 * background blooms toward the accent like the curated gradients do.
 * Non-composable — MainActivity feeds it to the animated background layer.
 */
fun gradientStops(theme: String, appearance: Appearance, systemDark: Boolean): List<Color> {
    appearance.background?.let { argb ->
        val bg = Color(argb.toInt())
        val bloom = appearance.accent?.let { Color(it.toInt()) }
            ?: schemeFor(theme, systemDark).primary
        return listOf(bg, lerp(bg, bloom, 0.12f), lerp(bg, bloom, 0.26f))
    }
    val t = TideTokens
    return when (theme) {
        "abyss" -> listOf(t.ABYSS_TOP, t.ABYSS_MID, t.ABYSS_BOT)
        "arctic" -> listOf(t.GRAD_TOP_L, t.GRAD_MID_L, t.GRAD_BOT_L)
        "seaglass" -> listOf(0xFFF0FAF6, 0xFFDFEFE9, 0xFFC8E3DA)
        "sunset" -> listOf(0xFF1E0C14, 0xFF3A1826, 0xFF55263A)
        "pacific" -> listOf(0xFF03161E, 0xFF08303C, 0xFF0E4A56)
        "aurora" -> listOf(t.AURORA_TOP, t.AURORA_MID, t.AURORA_BOT)
        "minimal" -> listOf(0xFFFAFBFC, 0xFFF3F5F6, 0xFFE8ECEE)
        else -> if (systemDark || theme == "midnight")
            listOf(t.GRAD_TOP, t.GRAD_MID, t.GRAD_BOT)
        else listOf(t.GRAD_TOP_L, t.GRAD_MID_L, t.GRAD_BOT_L)
    }.map { Color(it.toInt()) }
}
