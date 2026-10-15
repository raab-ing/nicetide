package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.theme.TideTokens
import java.time.ZoneId

/**
 * Dashboard widget family — one Glance host, one bitmap engine
 * ([DashBitmap]), many provider entries. Each picker entry in the
 * launcher maps to a subclass carrying its template id; the rendered
 * content is drawn by [DashBitmap.render] so visual identity lives in
 * one place and the config activity can preview every template.
 *
 * Data is fetched lazily per template — a moon widget never wakes the
 * earthquake feed, a quake widget never fetches the launch manifest.
 * Everything rides the repository's own caches (tides 3 h, weather
 * 30 min, launches 60 min, space weather 30 min) so a wall of widgets
 * doesn't multiply network traffic.
 */
abstract class DashWidget(private val template: String) : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = TideRepository.get(context)
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(id)
        }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = WidgetConfigStore.load(context, appWidgetId)
        val data = runCatching { repo.getTides(config.locationSlug) }.getOrNull()
        val stale = repo.lastRefreshError != null
        val weather = fetchWeather(repo, data)
        val extra = fetchDashExtras(repo, data, template, config.fields)
        provideContent {
            Content(context, data, weather, repo, config, extra, stale, template)
        }
    }

    /** Generated picker preview with live data (Android 15+/One UI). */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val repo = TideRepository.get(context)
        val config = WidgetConfigStore.load(context)
        val data = runCatching { repo.getTides() }.getOrNull() ?: return
        val weather = fetchWeather(repo, data)
        val extra = fetchDashExtras(repo, data, template, config.fields)
        provideContent {
            Content(context, data, weather, repo, config, extra, false, template)
        }
    }

    /** Weather is a suspend call — resolved here (a coroutine) because
     *  [Content] is a composable and cannot suspend. Tide-only templates
     *  skip the request entirely. */
    private suspend fun fetchWeather(
        repo: TideRepository,
        data: com.nicetide.tides.data.TideData?,
    ): com.nicetide.tides.data.WeatherReport? {
        if (data?.latitude == null || data.longitude == null) return null
        if (template in setOf("mooncal", "astro", "table", "quake", "events",
            "env")) return null
        return runCatching {
            repo.getWeatherReport(data.latitude, data.longitude)
        }.getOrNull()
    }

    @Composable
    private fun Content(
        context: Context,
        data: com.nicetide.tides.data.TideData?,
        weather: com.nicetide.tides.data.WeatherReport?,
        repo: TideRepository,
        config: WidgetConfig,
        extra: DashBitmap.Extra,
        stale: Boolean,
        template: String,
    ) {
        val size = LocalSize.current
        val bg = ColorProvider(Color(config.resolvedBg.toInt()))
        val textColor = ColorProvider(Color(config.resolvedText.toInt()))
        val subColor = ColorProvider(
            if (stale) Color(TideTokens.WARNING)
            else Color(config.resolvedText.toInt()).copy(alpha = 0.72f))
        val openApp = openAppIntent(context, config,
            TEMPLATE_ROUTES[template] ?: "today")

        Box(
            modifier = GlanceModifier.fillMaxSize()
                .appWidgetBackground()
                .background(bg)
                .cornerRadius((size.width.value * 0.05f).coerceIn(8f, 26f).dp)
                .clickable(openApp),
        ) {
            if (data == null) {
                Column(
                    GlanceModifier.fillMaxSize().clickable(
                        actionRunCallback<RefreshTideAction>()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("NiceTide", style = TextStyle(color = textColor,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    Text("Tap to load tides",
                        style = TextStyle(color = subColor, fontSize = 11.sp))
                }
                return@Box
            }
            val offset = if (config.timeZone == "device") ZoneId.systemDefault()
            else Format.stationZone(data)
            val units = config.units ?: repo.units
            val timeFormat = config.timeFormat ?: repo.timeFormat
            // custom dashboards may pull extra sources for their fields
            val extras = extra

            val bmp = DashBitmap.render(template, DashBitmap.Ctx(
                data = data, weather = weather, extra = extras,
                w = (size.width.value * 2.6f).toInt().coerceAtLeast(160),
                h = (size.height.value * 2.6f).toInt().coerceAtLeast(160),
                units = units, timeFormat = timeFormat, offset = offset,
                windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                config = config, now = System.currentTimeMillis(), stale = stale))
            Image(
                provider = ImageProvider(bmp),
                contentDescription = DashBitmap.TEMPLATE_NAMES[template] ?: "Widget",
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
    }
}

// ---------- one provider per template ----------

class DashConditionsWidget : DashWidget("conditions")
class DashTodayWidget : DashWidget("today")
class DashWeatherWidget : DashWidget("weather")
class DashMarineWidget : DashWidget("marine")
class DashWindWidget : DashWidget("wind")
class DashSurfWidget : DashWidget("surf")
class DashRainWidget : DashWidget("rain")
class DashQuakeWidget : DashWidget("quake")
class DashTableWidget : DashWidget("table")
class DashCountdownWidget : DashWidget("countdown")
class DashForecastWidget : DashWidget("forecast")
class DashWeekWidget : DashWidget("week")
class DashChartVarWidget : DashWidget("chartvar")
class DashAstroWidget : DashWidget("astro")
class DashMoonCalWidget : DashWidget("mooncal")
class DashEventsWidget : DashWidget("events")
class DashEnvWidget : DashWidget("env")
class DashCustomWidget : DashWidget("custom")

abstract class DashReceiver(
    widget: DashWidget,
) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = widget
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent); handlePinned(context, intent) }
    override fun onEnabled(context: Context) {
        super.onEnabled(context); WidgetUpdateWorker.schedule(context) }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetConfigStore.reset(context, it) }
    }
}
class DashConditionsReceiver : DashReceiver(DashConditionsWidget())
class DashTodayReceiver : DashReceiver(DashTodayWidget())
class DashWeatherReceiver : DashReceiver(DashWeatherWidget())
class DashMarineReceiver : DashReceiver(DashMarineWidget())
class DashWindReceiver : DashReceiver(DashWindWidget())
class DashSurfReceiver : DashReceiver(DashSurfWidget())
class DashRainReceiver : DashReceiver(DashRainWidget())
class DashQuakeReceiver : DashReceiver(DashQuakeWidget())
class DashTableReceiver : DashReceiver(DashTableWidget())
class DashCountdownReceiver : DashReceiver(DashCountdownWidget())
class DashForecastReceiver : DashReceiver(DashForecastWidget())
class DashWeekReceiver : DashReceiver(DashWeekWidget())
class DashChartVarReceiver : DashReceiver(DashChartVarWidget())
class DashAstroReceiver : DashReceiver(DashAstroWidget())
class DashMoonCalReceiver : DashReceiver(DashMoonCalWidget())
class DashEventsReceiver : DashReceiver(DashEventsWidget())
class DashEnvReceiver : DashReceiver(DashEnvWidget())
class DashCustomReceiver : DashReceiver(DashCustomWidget())

// ---------- shared helpers (widget + config activity) ----------

/** Every dash widget class with its template id — the gallery enumerates
 *  placed instances through this list. */
internal val DASH_WIDGET_CLASSES: List<Pair<Class<out GlanceAppWidget>, String>> =
    listOf(
        DashConditionsWidget::class.java to "conditions",
        DashTodayWidget::class.java to "today",
        DashWeatherWidget::class.java to "weather",
        DashMarineWidget::class.java to "marine",
        DashWindWidget::class.java to "wind",
        DashSurfWidget::class.java to "surf",
        DashRainWidget::class.java to "rain",
        DashQuakeWidget::class.java to "quake",
        DashTableWidget::class.java to "table",
        DashCountdownWidget::class.java to "countdown",
        DashForecastWidget::class.java to "forecast",
        DashWeekWidget::class.java to "week",
        DashChartVarWidget::class.java to "chartvar",
        DashAstroWidget::class.java to "astro",
        DashMoonCalWidget::class.java to "mooncal",
        DashEventsWidget::class.java to "events",
        DashEnvWidget::class.java to "env",
        DashCustomWidget::class.java to "custom",
    )

/** Template id → nav destination a tap lands on: tide tables open Tables,
 *  astronomy opens Solunar, environmental/marine content opens Forecast. */
internal val TEMPLATE_ROUTES: Map<String, String> = mapOf(
    "conditions" to "today",
    "today" to "today",
    "countdown" to "today",
    "table" to "tables",
    "astro" to "solunar",
    "mooncal" to "solunar",
    "events" to "solunar",
    "weather" to "weather",
    "marine" to "weather",
    "wind" to "weather",
    "surf" to "weather",
    "rain" to "weather",
    "quake" to "weather",
    "forecast" to "weather",
    "week" to "weather",
    "chartvar" to "weather",
    "env" to "weather",
    "custom" to "weather",
)

/** Receiver class name → template id — the config activity resolves the
 *  provider being configured through this map. */
internal val DASH_TEMPLATES: Map<String, String> = linkedMapOf(
    "DashConditionsReceiver" to "conditions",
    "DashTodayReceiver" to "today",
    "DashWeatherReceiver" to "weather",
    "DashMarineReceiver" to "marine",
    "DashWindReceiver" to "wind",
    "DashSurfReceiver" to "surf",
    "DashRainReceiver" to "rain",
    "DashQuakeReceiver" to "quake",
    "DashTableReceiver" to "table",
    "DashCountdownReceiver" to "countdown",
    "DashForecastReceiver" to "forecast",
    "DashWeekReceiver" to "week",
    "DashChartVarReceiver" to "chartvar",
    "DashAstroReceiver" to "astro",
    "DashMoonCalReceiver" to "mooncal",
    "DashEventsReceiver" to "events",
    "DashEnvReceiver" to "env",
    "DashCustomReceiver" to "custom",
)

/** Lazily fetches only the feeds a template renders — a moon widget
 *  never wakes the quake feed, a quake widget never fetches launches.
 *  Shared by the widget provider and the config screen's live preview. */
internal suspend fun fetchDashExtras(
    repo: TideRepository,
    data: com.nicetide.tides.data.TideData?,
    template: String,
    fields: List<String>,
): DashBitmap.Extra {
    if (data == null) return DashBitmap.Extra()
    val lat = data.latitude; val lon = data.longitude
    val fset = if (template == "custom") fields.toSet() else emptySet()
    val needsQuakes = template in setOf("quake", "env") || "quake" in fset
    val needsLaunches = template in setOf("events", "env") || "launch" in fset
    val needsSwx = template in setOf("events", "env") || "kp" in fset
    val quakes = if (needsQuakes && lat != null && lon != null)
        runCatching { repo.getRecentQuakes(lat, lon) }
            .getOrDefault(emptyList()) else emptyList()
    val storms = if (template == "env" && lat != null && lon != null)
        runCatching { repo.getStorms(lat, lon) }.getOrDefault(emptyList())
    else emptyList()
    val launches = if (needsLaunches)
        runCatching { repo.getLaunches() }.getOrDefault(emptyList())
    else emptyList()
    val swx = if (needsSwx)
        runCatching { repo.getSpaceWeather() }.getOrNull() else null
    return DashBitmap.Extra(quakes, storms, launches, swx)
}
