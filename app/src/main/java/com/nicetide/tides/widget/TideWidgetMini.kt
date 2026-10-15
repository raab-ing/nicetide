package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Context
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
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.theme.TideTokens

/**
 * The minimal family member — a small, quiet tile answering "where is the
 * tide right now?". Shrinks to a single cell; grows into the shared compact
 * and chart tiers when given more room. Native text stays crisp at the sizes
 * launchers give it.
 */
class TideWidgetMini : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = TideRepository.get(context)
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(id)
        }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        val config = WidgetConfigStore.load(context, appWidgetId)
        val data = try {
            repo.getTides(config.locationSlug)
        } catch (e: Exception) {
            null
        }
        val stale = repo.lastRefreshError != null
        provideContent {
            MiniContent(context, data, repo, config, appWidgetId, stale)
        }
    }

    /** Generated picker preview (Android 15+ / One UI 8). */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val repo = TideRepository.get(context)
        val config = WidgetConfigStore.load(context)
        val data = runCatching { repo.getTides() }.getOrNull() ?: return
        provideContent {
            MiniContent(context, data, repo, config,
                AppWidgetManager.INVALID_APPWIDGET_ID, stale = false)
        }
    }

    @Composable
    private fun MiniContent(
        context: Context,
        data: TideData?,
        repo: TideRepository,
        config: WidgetConfig,
        appWidgetId: Int,
        stale: Boolean,
    ) {
        val size = LocalSize.current
        val bg = ColorProvider(Color(config.resolvedBg.toInt()))
        val textColor = ColorProvider(Color(config.resolvedText.toInt()))
        val subColor = ColorProvider(
            if (stale) Color(TideTokens.WARNING)
            else Color(config.resolvedText.toInt()).copy(alpha = 0.72f))
        val openApp = openAppIntent(context, config, "today")

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .background(bg)
                .cornerRadius((size.width.value * 0.06f).coerceIn(8f, 26f).dp)
                .clickable(openApp),
        ) {
            if (data == null) {
                Column(
                    GlanceModifier.fillMaxSize().clickable(
                        androidx.glance.appwidget.action
                            .actionRunCallback<RefreshTideAction>()),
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
            val now = System.currentTimeMillis()
            val units = config.units ?: repo.units
            val timeFormat = config.timeFormat ?: repo.timeFormat

            // MINI tier is a single composited bitmap (crisp at 2.6x, one
            // RemoteViews slot); roomy mini cells show the location line.
            val bmp = TideMiniBitmap.render(
                data = data,
                widthPx = (size.width.value * 2.6f).toInt().coerceAtLeast(180),
                heightPx = (size.height.value * 2.6f).toInt().coerceAtLeast(100),
                units = units,
                timeFormat = timeFormat,
                offset = offset,
                config = config,
                now = now,
                stale = stale,
            )
            Image(
                provider = ImageProvider(bmp),
                contentDescription = "Tide now",
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
    }
}

class TideWidgetMiniReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TideWidgetMini()

    override fun onReceive(context: Context, intent: android.content.Intent) {
        super.onReceive(context, intent)
        handlePinned(context, intent)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdateWorker.schedule(context)
    }

    // ids are recycled — drop per-instance config so a future widget at
    // the same slot doesn't inherit this one's settings
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetConfigStore.reset(context, it) }
    }
}
