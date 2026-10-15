package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartActivityIntent
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.nicetide.tides.R
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.MainActivity
import com.nicetide.tides.ui.Format
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Layout tiers for the chart provider — the family adapts to cell size.
 *  COMPACT pairs a text block with a sparkline, STANDARD is the designer
 *  chart, DETAILED adds an events band under the chart. The mini provider
 *  keeps its own minimal identity at every size. */
enum class WidgetTier { COMPACT, STANDARD, DETAILED }

internal fun widgetTier(size: androidx.compose.ui.unit.DpSize): WidgetTier = when {
    size.height < 150.dp -> WidgetTier.COMPACT
    size.height >= 300.dp -> WidgetTier.DETAILED
    else -> WidgetTier.STANDARD
}

/** Deep-link extra: a widget bound to its own station opens the app there. */
const val EXTRA_LOCATION_SLUG = "com.nicetide.tides.extra.LOCATION_SLUG"

/** Deep-link extra: the in-app destination a widget tap should land on
 *  (a nav route such as "charts" or "solunar"). */
const val EXTRA_ROUTE = "com.nicetide.tides.extra.ROUTE"

internal fun openAppIntent(
    context: Context,
    config: WidgetConfig,
    route: String? = null,
) = actionStartActivityIntent(
        Intent(context, MainActivity::class.java).apply {
            if (config.locationSlug != null)
                putExtra(EXTRA_LOCATION_SLUG, config.locationSlug)
            if (route != null) putExtra(EXTRA_ROUTE, route)
        })

class TideWidget : GlanceAppWidget() {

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
        // non-null error => stale cache was served — flag it on the widget so a
        // blocked cellular refresh is visible instead of silently aging
        val stale = repo.lastRefreshError != null
        provideContent {
            WidgetContent(context, data, repo, config, appWidgetId, stale)
        }
    }

    /** Generated picker preview (Android 15+ / One UI 8). */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val repo = TideRepository.get(context)
        val config = WidgetConfigStore.load(context)
        val data = runCatching { repo.getTides() }.getOrNull() ?: return
        provideContent {
            WidgetContent(context, data, repo, config,
                AppWidgetManager.INVALID_APPWIDGET_ID, stale = false)
        }
    }

    @Composable
    private fun WidgetContent(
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
            if (stale) Color(com.nicetide.tides.ui.theme.TideTokens.WARNING)
            else Color(config.resolvedText.toInt()).copy(alpha = 0.72f))
        val accent = ColorProvider(Color(config.resolvedGraph.toInt()))
        val fs = config.fontScale
        val openApp = openAppIntent(context, config, "charts")
        val openConfig = actionStartActivityIntent(
            Intent(context, TideWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        )

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .background(bg)
                .cornerRadius((size.width.value * 0.04f).coerceIn(8f, 28f).dp)
                .clickable(openApp),
        ) {
            if (data == null) {
                EmptyState(textColor, subColor)
                return@Box
            }

            val offset = widgetOffset(data, config)
            val now = System.currentTimeMillis()
            val events = data.allEvents
            val height = TideMath.heightAt(events, now)
            val next = TideMath.nextEvent(events, now)
            val rising = TideMath.isRising(events, now)
            val units = config.units ?: repo.units
            val timeFormat = config.timeFormat ?: repo.timeFormat
            val dateFormat = config.dateFormat ?: repo.dateFormat

            when (widgetTier(size)) {
                WidgetTier.COMPACT ->
                    CompactLayout(context, data, config, offset, timeFormat, units,
                        height, next, rising, now, size, openConfig, textColor,
                        subColor, accent, fs, dateFormat)
                WidgetTier.STANDARD ->
                    if (config.style == "clock")
                        ClockLayout(context, data, config, offset, timeFormat, units,
                            now, size, openConfig, openApp)
                    else
                        FullLayout(context, data, config, offset, timeFormat, units,
                            height, next, rising, now, size, openConfig, openApp,
                            textColor, subColor, accent, fs, stale, dateFormat)
                WidgetTier.DETAILED ->
                    if (config.style == "clock")
                        ClockLayout(context, data, config, offset, timeFormat, units,
                            now, size, openConfig, openApp)
                    else
                        DetailedLayout(context, data, repo, config, offset,
                            timeFormat, units, height, next, rising, now, size,
                            openConfig, openApp, textColor, subColor, accent, fs,
                            stale, dateFormat)
            }
        }
    }

    /** No data yet — a tap tries the fetch rather than dropping into the app. */
    @Composable
    private fun EmptyState(textColor: ColorProvider, subColor: ColorProvider) {
        Column(
            GlanceModifier.fillMaxSize()
                .clickable(actionRunCallback<RefreshTideAction>()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("NiceTide",
                style = TextStyle(color = textColor, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold))
            Text("Tap to load tides",
                style = TextStyle(color = subColor, fontSize = 11.sp))
        }
    }

    /** 1-row layout: text block left, edge-to-edge curve right. */
    @Composable
    private fun CompactLayout(
        context: Context, data: TideData, config: WidgetConfig,
        offset: ZoneId, timeFormat: String, units: String,
        height: Double?, next: com.nicetide.tides.data.TideEvent?,
        rising: Boolean, now: Long, size: androidx.compose.ui.unit.DpSize,
        openConfig: androidx.glance.action.Action,
        textColor: ColorProvider, subColor: ColorProvider, accent: ColorProvider,
        fs: Float,
        dateFormat: String = "us",
    ) {
        val hourFmt = if (timeFormat == "24")
            DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        else DateTimeFormatter.ofPattern("h:mm a", Locale.US)
        Row(GlanceModifier.fillMaxSize().padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.padding(end = 6.dp)) {
                Text(
                    data.locationName.substringBefore(","),
                    style = TextStyle(color = textColor, fontSize = 11.sp * fs,
                        fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                Text(
                    if (!data.hasTides) "no tide coverage"
                    else (if (rising) "▲ " else "▼ ") +
                        (height?.let { Format.height(it, units) } ?: "—") +
                        if (units == "ft") " ft" else " m",
                    style = TextStyle(color = accent, fontSize = 15.sp * fs,
                        fontWeight = FontWeight.Bold),
                )
                if (next != null) {
                    Text(
                        "${if (next.type == TideType.HIGH) "H" else "L"} " +
                            Instant.ofEpochMilli(next.epochMillis).atZone(offset).format(hourFmt) +
                            " · " + TideMath.formatCountdown(TideMath.countdownTo(next, now)),
                        style = TextStyle(color = subColor, fontSize = 10.sp * fs),
                        maxLines = 1,
                    )
                }
            }
            val from = now - 6 * 3600_000L
            val bmp = TideChartBitmap.render(
                data = data,
                fromMillis = from,
                toMillis = from + 30 * 3600_000L,
                widthPx = ((size.width - 92.dp).value * 2.6f).toInt().coerceAtLeast(240),
                heightPx = (size.height.value * 2.6f).toInt().coerceAtLeast(90),
                units = units,
                timeFormat = timeFormat,
                offset = offset,
                config = config,
                dateFormat = dateFormat,
            )
            Image(
                provider = ImageProvider(bmp),
                contentDescription = "Tide chart",
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.defaultWeight().fillMaxSize(),
            )
        }
        // gear affordance (top-right) — 40dp touch box around a 20dp glyph
        Row(GlanceModifier.fillMaxWidth().padding(2.dp),
            horizontalAlignment = Alignment.End) {
            Box(GlanceModifier.width(40.dp).height(40.dp).clickable(openConfig),
                contentAlignment = Alignment.Center) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_settings),
                    contentDescription = "Widget settings",
                    modifier = GlanceModifier.width(20.dp).height(20.dp),
                )
            }
        }
    }

    /** Circular tide-clock variant — dial bitmap + gear affordance overlay. */
    @Composable
    private fun ClockLayout(
        context: Context, data: TideData, config: WidgetConfig,
        offset: ZoneId, timeFormat: String, units: String,
        now: Long, size: androidx.compose.ui.unit.DpSize,
        openConfig: androidx.glance.action.Action,
        openApp: androidx.glance.action.Action,
    ) {
        val bmp = TideClockBitmap.render(
            data = data,
            widthPx = (size.width.value * 2.6f).toInt().coerceAtLeast(320),
            heightPx = (size.height.value * 2.6f).toInt().coerceAtLeast(160),
            units = units,
            timeFormat = timeFormat,
            offset = offset,
            config = config,
            now = now,
        )
        Image(
            provider = ImageProvider(bmp),
            contentDescription = "Tide clock",
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize().clickable(openApp),
        )
        Row(GlanceModifier.fillMaxWidth().padding(2.dp),
            horizontalAlignment = Alignment.End) {
            Box(GlanceModifier.width(40.dp).height(40.dp).clickable(openConfig),
                contentAlignment = Alignment.Center) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_settings),
                    contentDescription = "Widget settings",
                    modifier = GlanceModifier.width(20.dp).height(20.dp),
                )
            }
        }
    }

    /** 2+ row layout: the whole widget is one bitmap matching the approved
     *  designer config; transparent click zones sit over the drawn icons. */
    @Composable
    private fun FullLayout(
        context: Context, data: TideData, config: WidgetConfig,
        offset: ZoneId, timeFormat: String, units: String,
        height: Double?, next: com.nicetide.tides.data.TideEvent?,
        rising: Boolean, now: Long, size: androidx.compose.ui.unit.DpSize,
        openConfig: androidx.glance.action.Action,
        openApp: androidx.glance.action.Action,
        textColor: ColorProvider, subColor: ColorProvider, accent: ColorProvider,
        fs: Float,
        stale: Boolean,
        dateFormat: String = "us",
    ) {
        val from = now - (5.5 * 3600_000).toLong()
        val rendered = TideWidgetBitmap.render(
            context = context,
            data = data,
            stale = stale,
            dateFormat = dateFormat,
            fromMillis = from,
            toMillis = from + 48 * 3600_000L,
            widthPx = (size.width.value * 2.6f).toInt().coerceAtLeast(320),
            heightPx = (size.height.value * 2.6f).toInt().coerceAtLeast(120),
            units = units,
            timeFormat = timeFormat,
            offset = offset,
            config = config,
        )
        val bmp = rendered.bitmap
        Image(
            provider = ImageProvider(bmp),
            contentDescription = "Tide chart",
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize().clickable(openApp),
        )
        // Exact hit zones over the bitmap-drawn icons — the renderer reports
        // where each icon landed; expand to >=40dp touch targets and split
        // the boundary at the midpoint between the two icons so zones can't
        // overlap or leave a dead gap between them.
        val ref = rendered.refreshRect
        val gear = rendered.settingsRect
        if (ref != null && gear != null) {
            val pxPerDp = bmp.width / size.width.value
            val minPx = 40f * pxPerDp
            fun grow(r: RectF): RectF {
                val hw = maxOf(r.width(), minPx) / 2f
                val hh = maxOf(r.height(), minPx) / 2f
                return RectF(r.centerX() - hw, r.centerY() - hh,
                    r.centerX() + hw, r.centerY() + hh)
            }
            val refE = grow(ref)
            val gearE = grow(gear)
            val mid = (ref.centerX() + gear.centerX()) / 2f
            refE.right = minOf(refE.right, mid)
            gearE.left = maxOf(gearE.left, mid)
            refE.left = maxOf(refE.left, 0f)
            gearE.right = minOf(gearE.right, bmp.width.toFloat())
            val topPx = minOf(refE.top, gearE.top).coerceAtLeast(0f)
            val hDp = (maxOf(refE.bottom, gearE.bottom) - topPx) / pxPerDp
            Column(GlanceModifier.fillMaxSize()) {
                if (topPx > 0f) Spacer(GlanceModifier.height((topPx / pxPerDp).dp))
                Row(GlanceModifier.fillMaxWidth().height(hDp.dp),
                    horizontalAlignment = Alignment.End) {
                    Box(GlanceModifier.width((refE.width() / pxPerDp).dp).fillMaxHeight()
                        .clickable(actionRunCallback<RefreshTideAction>())) {}
                    val gapPx = gearE.left - refE.right
                    if (gapPx > 0f) Spacer(GlanceModifier.width((gapPx / pxPerDp).dp))
                    Box(GlanceModifier.width((gearE.width() / pxPerDp).dp).fillMaxHeight()
                        .clickable(openConfig)) {}
                    val trailPx = bmp.width - gearE.right
                    if (trailPx > 0f) Spacer(GlanceModifier.width((trailPx / pxPerDp).dp))
                }
            }
        }
    }

    private fun widgetOffset(data: TideData, config: WidgetConfig): ZoneId =
        if (config.timeZone == "device") ZoneId.systemDefault()
        else Format.stationZone(data)

    /** Detailed tier (4x3+): the standard chart keeps the top ~2/3; a native
     *  band below lists the next extrema and whatever environmental data the
     *  station reported — sun/moon times, phase, wind — nothing invented. */
    @Composable
    private fun DetailedLayout(
        context: Context, data: TideData, repo: TideRepository, config: WidgetConfig,
        offset: ZoneId, timeFormat: String, units: String,
        height: Double?, next: com.nicetide.tides.data.TideEvent?,
        rising: Boolean, now: Long, size: androidx.compose.ui.unit.DpSize,
        openConfig: androidx.glance.action.Action,
        openApp: androidx.glance.action.Action,
        textColor: ColorProvider, subColor: ColorProvider, accent: ColorProvider,
        fs: Float, stale: Boolean, dateFormat: String,
    ) {
        Column(GlanceModifier.fillMaxSize()) {
            Box(GlanceModifier.defaultWeight().fillMaxWidth()) {
                FullLayout(context, data, config, offset, timeFormat, units,
                    height, next, rising, now, size, openConfig, openApp,
                    textColor, subColor, accent, fs, stale, dateFormat)
            }
            DetailBand(data, repo, config, offset, timeFormat, units, now,
                stale, textColor, subColor, accent, fs)
        }
    }

    /** Bottom strip of the detailed tier — next events + a conditions footer. */
    @Composable
    private fun DetailBand(
        data: TideData, repo: TideRepository, config: WidgetConfig,
        offset: ZoneId, timeFormat: String, units: String, now: Long,
        stale: Boolean,
        textColor: ColorProvider, subColor: ColorProvider, accent: ColorProvider,
        fs: Float,
    ) {
        val model = detailBandModel(data, repo, config, offset, timeFormat,
            units, now, stale)
        Column(GlanceModifier.fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)) {
            // hairline
            Row(GlanceModifier.fillMaxWidth().height(1.dp)
                .background(ColorProvider(
                    Color(config.resolvedText.toInt()).copy(alpha = 0.14f)))) {}
            Spacer(GlanceModifier.height(7.dp))
            model.events.forEach { e ->
                Row(GlanceModifier.fillMaxWidth().padding(bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(e.arrow,
                        style = TextStyle(color = accent, fontSize = 9.sp * fs))
                    Text("  " + e.label,
                        style = TextStyle(color = textColor, fontSize = 12.sp * fs,
                            fontWeight = FontWeight.Medium),
                        maxLines = 1)
                    Row(GlanceModifier.defaultWeight(),
                        horizontalAlignment = Alignment.End) {
                        Text(e.value,
                            style = TextStyle(color = subColor,
                                fontSize = 11.sp * fs),
                            maxLines = 1)
                    }
                }
            }
            if (model.footer.isNotEmpty()) {
                Spacer(GlanceModifier.height(4.dp))
                Text(model.footer,
                    style = TextStyle(color = subColor, fontSize = 10.sp * fs),
                    maxLines = 2)
            }
        }
    }
}

/** Rows + footer for the detailed band — shared between the widget's Glance
 *  band and the configuration preview so both tell the same story. */
internal data class DetailBandModel(
    val events: List<BandEvent>, val footer: String) {
    data class BandEvent(val arrow: String, val label: String, val value: String)
}

internal fun detailBandModel(
    data: TideData, repo: TideRepository, config: WidgetConfig,
    offset: ZoneId, timeFormat: String, units: String, now: Long,
    stale: Boolean,
): DetailBandModel {
    val hourFmt = if (timeFormat == "24")
        DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    else DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    val events = data.allEvents.filter { it.epochMillis > now }
        .sortedBy { it.epochMillis }.take(3).map { e ->
            DetailBandModel.BandEvent(
                arrow = if (e.type == TideType.HIGH) "▲" else "▼",
                label = (if (e.type == TideType.HIGH) "High tide  " else "Low tide  ") +
                    Instant.ofEpochMilli(e.epochMillis).atZone(offset).format(hourFmt),
                value = Format.heightWithUnit(e.heightMeters, units),
            )
        }
    val foot = buildList {
        val today = data.days.firstOrNull { d ->
            (d.sunrise != null && d.sunrise > now - 12 * 3600_000) ||
                (d.sunset != null && d.sunset > now)
        }
        if (today != null) {
            val s = today.sunrise; val e = today.sunset
            if (s != null && e != null)
                add("Sun " +
                    Instant.ofEpochMilli(s).atZone(offset).format(hourFmt) +
                    "–" + Instant.ofEpochMilli(e).atZone(offset).format(hourFmt))
            today.moonPhase?.let { p ->
                add(p.name.lowercase().replace('_', ' ')
                    .replaceFirstChar { it.uppercase() } +
                    (today.moonIllumination?.let { " · ${(it * 100).toInt()}%" } ?: ""))
            }
        }
        data.weather.firstOrNull { it.startMillis + it.durationSeconds * 1000 > now }
            ?.windSpeedKmh?.let {
                add("Wind " + Format.windSpeed(it, units, repo.windUnit)) }
        data.waterTempC?.let { add("Sea " + Format.temp(it, units, repo.tempUnit)) }
    }
    return DetailBandModel(events,
        (if (stale) "Data may be stale · " else "") + foot.joinToString("   "))
}

class RefreshTideAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val repo = TideRepository.get(context)
        val appWidgetId = runCatching {
            GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        }.getOrNull()
        // refresh THIS widget's station, not just the app's selected location
        val cfg = appWidgetId?.let { WidgetConfigStore.load(context, it) }
        runCatching { repo.getTides(cfg?.locationSlug, forceRefresh = true) }
        TideWidget().update(context, glanceId)
    }
}
