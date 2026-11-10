package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.SharedPreferences
import com.nicetide.tides.ui.theme.TideTokens
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Display options for one NiceTide widget instance. */
@Serializable
data class WidgetConfig(
    /** tide-forecast.com slug for this widget; null → follow the app's location */
    val locationSlug: String? = null,
    /** cached display name for locationSlug */
    val locationName: String? = null,
    /** One of THEMES keys: ocean | midnight | daylight | sunset */
    val theme: String = "ocean",
    /** Text scale: 0.85 / 1.0 / 1.2 / 1.4 */
    val fontScale: Float = 1.0f,
    /** ARGB overrides; null = theme default */
    val fontColor: Long? = null,
    val backgroundColor: Long? = null,
    val graphColor: Long? = null,
    /** "ft" / "m" / null → follow app setting */
    val units: String? = null,
    /** "12" / "24" / null → follow app setting */
    val timeFormat: String? = null,
    /** "us" / "intl" / null → follow app setting — day-label ordering */
    val dateFormat: String? = null,
    /** "station" (reported offset) or "device" (phone timezone) */
    val timeZone: String = "station",
    /** "chart" (default wave view) or "clock" (circular tide dial) */
    val style: String = "chart",
    /** Background opacity 0.3..1.0 — lower values let wallpaper through */
    val bgOpacity: Float? = null,
    /** High/low event dots+labels on the chart widget */
    val showEvents: Boolean = true,
    /** Stat widgets only — which metric the tile renders (STAT_KINDS key).
     *  Null on the dedicated Moon/Sun/Wind providers → their fixed kind. */
    val statKind: String? = null,
    /** Custom-dashboard field selection (DASH_FIELDS keys), in display
     *  order. Empty → the template's own field set. */
    val fields: List<String> = emptyList(),
    /** Forecast-chart/forecast-timeline variable (CHART_VARS key). */
    val chartVar: String = "temp",
    /** Forecast widgets — hours ahead to plot. */
    val rangeH: Int = 24,
) {
    companion object {
        val DEFAULT = WidgetConfig()

        /** name → (background, curve, text) */
        val THEMES = linkedMapOf(
            "ocean" to ThemeColors(
                TideTokens.SURFACE.toLong() and 0xFFFFFFFFL,
                TideTokens.PRIMARY.toLong() and 0xFFFFFFFFL,
                TideTokens.TEXT_BRIGHT.toLong() and 0xFFFFFFFFL),
            "aurora" to ThemeColors(0xFF221A44, 0xFF5EE0D2, 0xFFF0EBFA),
            "midnight" to ThemeColors(0xFF000000, 0xFF40C4FF, 0xFFFFFFFF),
            "daylight" to ThemeColors(0xFFF2F9FD, 0xFF0277BD, 0xFF12303F),
            "sunset" to ThemeColors(0xFF2B1420, 0xFFFF9E6B, 0xFFFFE3D0),
            "seaglass" to ThemeColors(0xFFEFF7F4, 0xFF2A9D8F, 0xFF123B36),
            "pacific" to ThemeColors(0xFF03161E, 0xFF3FC8BC, 0xFFDCF5F0),
            "minimal" to ThemeColors(0xFFFFFFFF, 0xFF546E7A, 0xFF263238),
        )

        val OPACITIES = linkedMapOf(
            "100%" to 1f, "85%" to 0.85f, "70%" to 0.7f, "50%" to 0.5f,
        )

        val FONT_SCALES = linkedMapOf(
            "S" to 0.85f, "M" to 1.0f, "L" to 1.2f, "XL" to 1.4f,
        )

        val STYLES = linkedMapOf(
            "chart" to "Tide chart",
            "clock" to "Tide clock",
        )

        /** Field catalogue for the custom dashboard — every cell the
         *  DashBitmap engine knows how to render. Order = picker order. */
        val DASH_FIELDS = linkedMapOf(
            "air" to "Air temp",
            "feels" to "Feels like",
            "sea" to "Sea temp",
            "wind" to "Wind",
            "gust" to "Gusts",
            "waves" to "Waves",
            "swell" to "Swell",
            "windwave" to "Wind waves",
            "tide" to "Tide now",
            "nexttide" to "Next tide",
            "cloud" to "Cloud cover",
            "uv" to "UV index",
            "aqi" to "Air quality",
            "humidity" to "Humidity",
            "vis" to "Visibility",
            "pressure" to "Pressure",
            "rain" to "Rain chance",
            "sunrise" to "Sunrise",
            "sunset" to "Sunset",
            "moon" to "Moon phase",
            "moonrise" to "Moonrise",
            "quake" to "Earthquakes",
            "sky" to "Next sky event",
            "launch" to "Next launch",
            "kp" to "Geomagnetic Kp",
        )

        /** Fresh custom dashboards start from this selection so a placed
         *  widget renders something useful before the user picks fields. */
        val DEFAULT_CUSTOM_FIELDS =
            listOf("tide", "air", "sea", "wind", "waves", "nexttide")

        /** Variables the forecast-chart and hourly-timeline templates plot —
         *  every key must resolve against WeatherHour fields, or the widget
         *  would offer an option it can never populate. */
        val CHART_VARS = linkedMapOf(
            "temp" to "Temperature",
            "wind" to "Wind speed",
            "waves" to "Wave height",
            "swell" to "Swell height",
            "seatemp" to "Sea temp",
            "rain" to "Rain chance",
            "cloud" to "Cloud cover",
            "uv" to "UV index",
            "humidity" to "Humidity",
            "vis" to "Visibility",
        )

        /** Every stat a stat-widget tile can render. */
        val STAT_KINDS = linkedMapOf(
            "moon" to "Moon phase",
            "sun" to "Sun times",
            "wind" to "Wind",
            "conditions" to "Conditions",
            "air" to "Air temperature",
            "sea" to "Sea temperature",
            "waves" to "Waves",
            "swell" to "Swell",
            "cloud" to "Cloud cover",
            "uv" to "UV index",
            "aqi" to "Air quality",
            "pressure" to "Pressure",
            "quake" to "Earthquakes",
        )

        /** App theme id → widget theme key. "system" has no fixed palette —
         *  it resolves against [systemDark]; unknown ids fall back to the
         *  designed "ocean" look. Shared by the settings "match widgets"
         *  prompt and the notification surfaces so they can't drift. */
        fun themeKeyFor(appTheme: String, systemDark: Boolean): String = when (appTheme) {
            "midnight", "abyss" -> "midnight"
            "arctic" -> "daylight"
            "seaglass" -> "seaglass"
            "sunset" -> "sunset"
            "pacific" -> "pacific"
            "aurora" -> "aurora"
            "minimal" -> "minimal"
            "system" -> if (systemDark) "midnight" else "daylight"
            else -> "ocean"
        }

        /** Swatches offered for text / background / curve overrides. */
        val FONT_COLORS = listOf(
            0xFFFFFFFF, 0xFFEAF6FD, 0xFF9FB8C8, 0xFF4FC3F7,
            0xFFFFD54F, 0xFFFF8A65, 0xFFA5D6A7, 0xFF12303F,
        )
        val BG_COLORS = listOf(
            0xFF0F1F30, 0xFF000000, 0xFF27496D, 0xFF2B1420,
            0xFF14251B, 0xFFF2F9FD, 0xFFFFFFFF, 0x80000000,
        )
        val GRAPH_COLORS = listOf(
            TideTokens.PRIMARY.toLong() and 0xFFFFFFFFL,
            0xFF4FC3F7, 0xFF40C4FF, 0xFF0277BD, 0xFF26A69A,
            0xFF66BB6A, 0xFFFFD54F, 0xFFFF8A65, 0xFFBA68C8,
        )
    }

    data class ThemeColors(val bg: Long, val graph: Long, val text: Long)

    val resolvedBg: Long get() {
        val base = backgroundColor ?: THEMES[theme]?.bg ?: THEMES.getValue("ocean").bg
        val o = bgOpacity ?: return base
        // re-apply the user alpha on top of the color's own alpha channel
        val a = ((base ushr 24) * o.coerceIn(0f, 1f)).toLong()
        return (base and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    }
    val resolvedGraph: Long get() = graphColor ?: THEMES[theme]?.graph ?: THEMES.getValue("ocean").graph
    val resolvedText: Long get() = fontColor ?: THEMES[theme]?.text ?: THEMES.getValue("ocean").text
}

object WidgetConfigStore {
    /** global defaults — also the pre-per-instance value kept for migration */
    private const val KEY = "widget_config"
    private fun keyFor(appWidgetId: Int) = "widget_config_$appWidgetId"
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("nicetide_widget", Context.MODE_PRIVATE)

    private fun decode(raw: String?): WidgetConfig? = raw?.let {
        runCatching { json.decodeFromString(WidgetConfig.serializer(), it) }.getOrNull()
    }

    /** This widget's config, falling back to the global default then DEFAULT. */
    fun load(context: Context, appWidgetId: Int): WidgetConfig =
        decode(prefs(context).getString(keyFor(appWidgetId), null))
            ?: decode(prefs(context).getString(KEY, null))
            ?: WidgetConfig.DEFAULT

    /** The global default — used when no widget id is known. */
    fun load(context: Context): WidgetConfig =
        decode(prefs(context).getString(KEY, null)) ?: WidgetConfig.DEFAULT

    /** Save per-widget; INVALID id writes the global default for future widgets. */
    fun save(context: Context, appWidgetId: Int, config: WidgetConfig) {
        val key = if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) KEY
            else keyFor(appWidgetId)
        prefs(context).edit()
            .putString(key, json.encodeToString(WidgetConfig.serializer(), config))
            .apply()
    }

    fun reset(context: Context, appWidgetId: Int) =
        prefs(context).edit().remove(keyFor(appWidgetId)).apply()

    // ---- dismissed ids ----
    // Launchers can keep a widget record bound after the user removes it
    // (Samsung keeps zombie bindings for deleted cells), so the system can
    // report widgets that aren't displayed. A user-dismissed id is hidden
    // from the widget manager; the dismissal auto-clears if the binding is
    // ever really dropped, so a reused id can't be wrongly suppressed.
    private const val DISMISSED = "dismissed_widget_ids"

    fun dismissedIds(context: Context): Set<Int> =
        prefs(context).getStringSet(DISMISSED, emptySet())
            ?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()

    private fun setDismissed(context: Context, ids: Set<Int>) =
        prefs(context).edit()
            .putStringSet(DISMISSED, ids.map { it.toString() }.toSet())
            .apply()

    /** Hide this widget in the manager + wipe its stored state. */
    fun dismiss(context: Context, appWidgetId: Int) {
        setDismissed(context, dismissedIds(context) + appWidgetId)
        reset(context, appWidgetId)
        java.io.File(context.filesDir,
            "datastore/appWidgetLayout-$appWidgetId").delete()
    }

    /** Called when the binding is confirmed gone — frees the id for reuse. */
    fun undismiss(context: Context, appWidgetId: Int) {
        val ids = dismissedIds(context)
        if (appWidgetId in ids) setDismissed(context, ids - appWidgetId)
    }
}
