package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.unit.ColorProvider
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.theme.TideTokens

/**
 * Stat-tile widgets — one renderer, many metrics. [defaultKind] fixes the
 * tile for the dedicated Moon/Sun/Wind picker entries; the generic Stat
 * provider defaults to "conditions" and the kind is chosen in widget setup
 * (`WidgetConfig.statKind`), so any metric the app knows can be a widget.
 */
abstract class TideStatWidget(private val defaultKind: String) : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = TideRepository.get(context)
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(id)
        }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = WidgetConfigStore.load(context, appWidgetId)
        val kind = config.statKind ?: defaultKind
        val data = try {
            repo.getTides(config.locationSlug)
        } catch (e: Exception) {
            null
        }
        val stale = repo.lastRefreshError != null

        // weather-backed kinds fetch the cached report; celestial kinds don't
        val weather = if (data != null && data.latitude != null &&
            data.longitude != null && kind !in setOf("moon", "sun"))
            runCatching {
                repo.getWeatherReport(data.latitude, data.longitude)
            }.getOrNull()
        else null
        val quake = if (data != null && kind == "quake" &&
            data.latitude != null && data.longitude != null)
            runCatching {
                repo.getRecentQuake(data.latitude, data.longitude)
            }.getOrNull()
        else null

        provideContent {
            StatContent(context, data, repo, config, appWidgetId, kind,
                weather, quake, stale)
        }
    }

    /** Generated picker preview — the tile rendered with live data. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val repo = TideRepository.get(context)
        val config = WidgetConfigStore.load(context)
        val data = runCatching { repo.getTides() }.getOrNull() ?: return
        val kind = config.statKind ?: defaultKind
        val weather = if (data.latitude != null && data.longitude != null &&
            kind !in setOf("moon", "sun"))
            runCatching {
                repo.getWeatherReport(data.latitude, data.longitude)
            }.getOrNull()
        else null
        val quake = if (kind == "quake" && data.latitude != null &&
            data.longitude != null)
            runCatching {
                repo.getRecentQuake(data.latitude, data.longitude)
            }.getOrNull()
        else null
        provideContent {
            StatContent(context, data, repo, config,
                AppWidgetManager.INVALID_APPWIDGET_ID, kind, weather, quake,
                stale = false)
        }
    }

    @Composable
    private fun StatContent(
        context: Context,
        data: TideData?,
        repo: TideRepository,
        config: WidgetConfig,
        appWidgetId: Int,
        kind: String,
        weather: com.nicetide.tides.data.WeatherReport?,
        quake: com.nicetide.tides.data.Quake?,
        stale: Boolean,
    ) {
        val size = LocalSize.current
        val bg = ColorProvider(androidx.compose.ui.graphics.Color(
            config.resolvedBg.toInt()))
        val textColor = ColorProvider(androidx.compose.ui.graphics.Color(
            config.resolvedText.toInt()))
        val subColor = ColorProvider(
            if (stale) androidx.compose.ui.graphics.Color(TideTokens.WARNING)
            else androidx.compose.ui.graphics.Color(config.resolvedText.toInt())
                .copy(alpha = 0.72f))
        val openApp = openAppIntent(context, config,
            if (kind == "moon" || kind == "sun") "solunar" else "weather")

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .background(bg)
                .cornerRadius((size.width.value * 0.06f)
                    .coerceIn(8f, 26f).dp)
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

            val offset = if (config.timeZone == "device")
                java.time.ZoneId.systemDefault()
            else com.nicetide.tides.ui.Format.stationZone(data)
            val units = config.units ?: repo.units
            val timeFormat = config.timeFormat ?: repo.timeFormat

            val bmp = StatWidgetBitmap.render(
                kind = kind, data = data, weather = weather, quake = quake,
                widthPx = (size.width.value * 2.6f).toInt().coerceAtLeast(160),
                heightPx = (size.height.value * 2.6f).toInt().coerceAtLeast(160),
                units = units, timeFormat = timeFormat, offset = offset,
                windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                config = config, stale = stale,
            )
            Image(
                provider = ImageProvider(bmp),
                contentDescription = WidgetConfig.STAT_KINDS[kind] ?: "Stat",
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize(),
            )
            // invisible settings corner — long-press via launcher is the
            // primary path; this gives a tap target on the tile's edge too
        }
    }
}

class TideStatMoonWidget : TideStatWidget("moon")
class TideStatSunWidget : TideStatWidget("sun")
class TideStatWindWidget : TideStatWidget("wind")
class TideStatAnyWidget : TideStatWidget("conditions")

abstract class TideStatReceiver(
    widget: TideStatWidget,
) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = widget
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent); handlePinned(context, intent) }
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager,
                          appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetUpdateWorker.schedule(context)
    }
    // widget ids are recycled by the launcher — dropping the per-instance
    // config here keeps a re-added widget from inheriting a deleted one's
    // location/theme/fields
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetConfigStore.reset(context, it) }
    }
}
class TideStatMoonReceiver : TideStatReceiver(TideStatMoonWidget())
class TideStatSunReceiver : TideStatReceiver(TideStatSunWidget())
class TideStatWindReceiver : TideStatReceiver(TideStatWindWidget())
class TideStatAnyReceiver : TideStatReceiver(TideStatAnyWidget())
