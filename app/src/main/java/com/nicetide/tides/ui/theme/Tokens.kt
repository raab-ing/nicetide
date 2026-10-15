package com.nicetide.tides.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Shared visual tokens — the single source of truth for accent colors used by
 * the Compose UI, the Compose tide chart (via nativeCanvas), and both widget
 * bitmap renderers. Stored as ARGB Ints so `android.graphics.Paint` can use
 * them directly; `.compose` getters adapt for Compose `Color` consumers.
 */
object TideTokens {
    const val NOW: Int = 0xFFFF6B5E.toInt()          // coral-red now dot/line
    const val SUN: Int = 0xFFFFD54F.toInt()
    const val SUNSET: Int = 0xFFFF8A65.toInt()
    const val MOON: Int = 0xFFCFD8DC.toInt()
    const val MOON_DARK: Int = 0x701C2833.toInt()
    const val NIGHT_SHADE: Int = 0x4D000000.toInt()
    const val WARNING: Int = 0xFFFFB74D.toInt()

    // identity colors — shared by the app Material scheme and the default
    // widget theme so the two can't drift apart
    const val PRIMARY: Int = 0xFF4FA8E0.toInt()      // azure curve/accent
    const val SURFACE: Int = 0xFF0B1F33.toInt()
    const val TEXT_BRIGHT: Int = 0xFFEAF6FD.toInt()

    // signature deep-ocean gradient (dark theme)
    const val GRAD_TOP: Int = 0xFF0A1C30.toInt()
    const val GRAD_MID: Int = 0xFF13395C.toInt()
    const val GRAD_BOT: Int = 0xFF1E5279.toInt()

    // light-theme gradient
    const val GRAD_TOP_L: Int = 0xFFF2F8FC.toInt()
    const val GRAD_MID_L: Int = 0xFFE0EFF8.toInt()
    const val GRAD_BOT_L: Int = 0xFFC9E1F0.toInt()

    // floating tab bar / glass surfaces (dark)
    const val TAB_BG: Int = 0xE60A1A2B.toInt()
    const val CARD_BORDER: Int = 0x22FFFFFF.toInt()

    // AMOLED "Abyss" — true black with the faintest deep-water bloom at the
    // bottom so the screen still reads as ocean, not a void
    const val ABYSS_TOP: Int = 0xFF000000.toInt()
    const val ABYSS_MID: Int = 0xFF020A14.toInt()
    const val ABYSS_BOT: Int = 0xFF081C2E.toInt()

    // "Aurora" — the expressive variant: violet-indigo night water with an
    // aurora-teal accent. Kept quiet enough for real data density.
    const val AURORA_TOP: Int = 0xFF110B26.toInt()
    const val AURORA_MID: Int = 0xFF241A4E.toInt()
    const val AURORA_BOT: Int = 0xFF3A2A6B.toInt()
    const val AURORA_PRIMARY: Int = 0xFF5EE0D2.toInt()   // aurora teal

    val Int.compose: Color get() = Color(this)
}

/** Layout rhythm — every margin/padding funnels through these so screens
 *  share one breathing pattern instead of accumulating magic numbers. */
object TideSpace {
    val XS = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val XL = 20.dp
    val XXL = 24.dp
    val XXXL = 32.dp
    /** Standard screen-edge inset — one number, every screen. */
    val ScreenEdge = 16.dp
}

/** Corner vocabulary. Radii are concentric: an inner surface's radius equals
 *  its container's radius minus the padding gap between them
 *  (card 24 in a 10dp well → 14 map clip; card 18 padded 8 → 10 controls).
 *  Pick the tier for the component, then subtract the gap when nesting. */
object TideRadius {
    val XS = 8.dp    // inline chips, tiny swatches
    val S = 12.dp    // list rows, small tiles, segmented controls
    val M = 18.dp    // mid cards — map cards, station sheet, dialogs
    val L = 24.dp    // large content cards — the GlassCard default
    val Pill = 50.dp // capsules — period pills, conditions pill, fabs
}
