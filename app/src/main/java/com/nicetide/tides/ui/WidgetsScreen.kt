package com.nicetide.tides.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.TideType
import com.nicetide.tides.widget.TideMiniBitmap
import com.nicetide.tides.widget.TideWidget
import com.nicetide.tides.widget.TideWidgetBitmap
import com.nicetide.tides.widget.TideWidgetConfigActivity
import com.nicetide.tides.widget.TideWidgetMini
import com.nicetide.tides.widget.TideWidgetMiniReceiver
import com.nicetide.tides.widget.TideWidgetReceiver
import com.nicetide.tides.widget.WidgetConfig
import com.nicetide.tides.widget.WidgetConfigStore

private data class WidgetEntry(
    val appWidgetId: Int,
    val config: WidgetConfig,
    val mini: Boolean,
    /** non-null ⇒ stat tile; value is the resolved metric kind */
    val statKind: String? = null,
    /** non-null ⇒ dashboard family; value is the DashBitmap template id */
    val dashTemplate: String? = null,
)

/**
 * Home-screen widget management: one row per placed NiceTide widget with a
 * live-rendered preview of exactly what that widget draws, plus Edit (opens
 * the same per-instance configuration screen the launcher launches) and a
 * Create action that asks the launcher to pin a new widget.
 */
@Composable
fun WidgetsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { TideRepository.get(context) }
    var entries by remember { mutableStateOf<List<WidgetEntry>?>(null) }

    // re-enumerate whenever the app resumes (widget added/removed on launcher)
    var tick by remember { mutableStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(tick) {
        val mgr = GlanceAppWidgetManager(context)
        val awm = AppWidgetManager.getInstance(context)
        // Glance keeps state ids for widgets the launcher already deleted;
        // getAppWidgetInfo is the authoritative host-binding check. Ghosts
        // get their stored config wiped; launchers can also keep ZOMBIE
        // bindings for removed widgets (system still reports them), so
        // user-dismissed ids stay hidden until the binding really drops —
        // for every widget class, not just the one seen today.
        val dismissed = WidgetConfigStore.dismissedIds(context)
        suspend fun idsOf(cls: Class<out androidx.glance.appwidget.GlanceAppWidget>,
                  mini: Boolean, statDefault: String? = null,
                  dashTemplate: String? = null): List<WidgetEntry> =
            mgr.getGlanceIds(cls).mapNotNull { g ->
                val id = runCatching { mgr.getAppWidgetId(g) }.getOrNull()
                when {
                    id == null || id == AppWidgetManager.INVALID_APPWIDGET_ID ||
                        awm.getAppWidgetInfo(id) == null -> {
                        if (id != null) {
                            WidgetConfigStore.reset(context, id)
                            WidgetConfigStore.undismiss(context, id)
                        }
                        null
                    }
                    id in dismissed -> null
                    else -> {
                        val cfg = WidgetConfigStore.load(context, id)
                        WidgetEntry(id, cfg, mini,
                            statKind = statDefault?.let { d ->
                                cfg.statKind ?: d },
                            dashTemplate = dashTemplate)
                    }
                }
            }
        entries = (idsOf(TideWidget::class.java, false) +
                   idsOf(TideWidgetMini::class.java, true) +
                   idsOf(com.nicetide.tides.widget.TideStatMoonWidget::class.java,
                       false, "moon") +
                   idsOf(com.nicetide.tides.widget.TideStatSunWidget::class.java,
                       false, "sun") +
                   idsOf(com.nicetide.tides.widget.TideStatWindWidget::class.java,
                       false, "wind") +
                   idsOf(com.nicetide.tides.widget.TideStatAnyWidget::class.java,
                       false, "conditions") +
                   com.nicetide.tides.widget.DASH_WIDGET_CLASSES
                       .flatMap { (cls, t) -> idsOf(cls, false, dashTemplate = t) })
            .sortedBy { it.appWidgetId }
    }

    Box(modifier.fillMaxSize()) {
        var pickerOpen by remember { mutableStateOf(false) }
        when {
            entries == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                WaterlineLoader()
            }
            entries!!.isEmpty() -> EmptyWidgets(context) { pickerOpen = true }
            else -> LazyColumn(
                Modifier.align(Alignment.TopCenter)
                    .widthIn(max = CONTENT_MAX_W).fillMaxWidth()
                    .fillMaxHeight().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Spacer(Modifier.height(4.dp)) }
                items(entries!!, key = { it.appWidgetId }) { e ->
                    WidgetCard(context, repo, e) { tick++ }
                }
                item {
                    OutlinedButton(
                        onClick = { pickerOpen = true },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Add another widget")
                    }
                }
                item { DefaultsRow(context) }
            }
        }
        if (pickerOpen) WidgetPickerDialog { pickerOpen = false }
    }
}

/** Launch the config screen with no widget id — it writes the global
 *  default that every future widget inherits. */
@Composable
private fun DefaultsRow(context: Context) {
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Tune, null) },
        headlineContent = { Text("New widget defaults") },
        supportingContent = { Text(
            "Theme, colors, and units new widgets start with") },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable {
            context.startActivity(
                Intent(context, TideWidgetConfigActivity::class.java))
        },
    )
}

@Composable
private fun WidgetCard(context: Context, repo: TideRepository, entry: WidgetEntry,
    onRemoved: () -> Unit) {
    val cfg = entry.config
    var confirmRemove by remember { mutableStateOf(false) }
    val state by produceState<Pair<TideData?, Bitmap?>>(
        null to null, cfg
    ) {
        val data = runCatching { repo.getTides(cfg.locationSlug) }.getOrNull()
        var bmp: Bitmap? = null
        if (data != null) {
            val offset = if (cfg.timeZone == "device")
                java.time.ZoneId.systemDefault()
            else Format.stationZone(data)
            val now = System.currentTimeMillis()
            val units = cfg.units ?: repo.units
            val tf = cfg.timeFormat ?: repo.timeFormat
            bmp = if (entry.dashTemplate != null) {
                val lat = data.latitude; val lon = data.longitude
                val weather = if (lat != null && lon != null &&
                    entry.dashTemplate !in setOf("mooncal", "astro", "table",
                        "quake", "events", "env"))
                    runCatching { repo.getWeatherReport(lat, lon) }.getOrNull()
                else null
                com.nicetide.tides.widget.DashBitmap.render(
                    entry.dashTemplate,
                    com.nicetide.tides.widget.DashBitmap.Ctx(
                        data = data, weather = weather,
                        extra = com.nicetide.tides.widget.fetchDashExtras(
                            repo, data, entry.dashTemplate, cfg.fields),
                        w = 1100, h = 550,
                        units = units, timeFormat = tf, offset = offset,
                        windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                        distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                        config = cfg, now = now,
                        stale = repo.lastRefreshError != null))
            } else if (entry.statKind != null) {
                val lat = data.latitude; val lon = data.longitude
                val weather = if (lat != null && lon != null)
                    runCatching { repo.getWeatherReport(lat, lon) }.getOrNull()
                else null
                val quake = if (entry.statKind == "quake" &&
                    lat != null && lon != null)
                    runCatching { repo.getRecentQuake(lat, lon) }.getOrNull()
                else null
                com.nicetide.tides.widget.StatWidgetBitmap.render(
                    kind = entry.statKind, data = data, weather = weather,
                    quake = quake, widthPx = 700, heightPx = 700,
                    units = units, timeFormat = tf, offset = offset,
                    windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                    distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                    config = cfg, stale = repo.lastRefreshError != null)
            } else if (entry.mini) {
                TideMiniBitmap.render(
                    data = data, widthPx = 800, heightPx = 400,
                    units = units, timeFormat = tf, offset = offset,
                    config = cfg, now = now, stale = repo.lastRefreshError != null)
            } else if (cfg.style == "clock") {
                com.nicetide.tides.widget.TideClockBitmap.render(
                    data = data, widthPx = 1100, heightPx = 300,
                    units = units, timeFormat = tf, offset = offset,
                    config = cfg)
            } else {
                val from = now - (5.5 * 3600_000).toLong()
                TideWidgetBitmap.render(
                    context = context,
                    data = data,
                    fromMillis = from,
                    toMillis = from + 48 * 3600_000L,
                    widthPx = 1100,
                    heightPx = 300,
                    units = units,
                    timeFormat = tf,
                    offset = offset,
                    config = cfg,
                    dateFormat = cfg.dateFormat ?: repo.dateFormat,
                ).bitmap
            }
        }
        value = data to bmp
    }
    val (data, bmp) = state

    Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            // pixel-true preview of this widget's current render — aspect
            // matches the 1100x300 bitmap so Fit fills it edge to edge
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(if (entry.dashTemplate != null) 1100f / 550f
                        else if (entry.statKind != null) 1f
                        else if (entry.mini) 800f / 400f else 1100f / 300f)
                    .clip(RoundedCornerShape(10.dp)),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Widget preview",
                        modifier = Modifier.fillMaxSize()
                            .background(
                                androidx.compose.ui.graphics.Color(
                                    cfg.resolvedBg.toInt())),
                    )
                } else {
                    Box(
                        Modifier.fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .then(Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (data == null) Text(
                            "No tide data",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) else CircularProgressIndicator()
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        cfg.locationName ?: data?.locationName?.substringBefore(",")
                            ?: repo.displayName(cfg.locationSlug)
                            ?: "App location",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val nexts = nextTideLine(data, cfg, repo)
                    if (nexts != null) {
                        Text(
                            nexts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        listOfNotNull(
                            cfg.theme.replaceFirstChar { it.uppercase() },
                            entry.dashTemplate?.let {
                                com.nicetide.tides.widget.DashBitmap
                                    .TEMPLATE_NAMES[it] },
                            if (entry.mini) "mini"
                            else if (entry.dashTemplate == null &&
                                cfg.style == "clock") "clock" else null,
                            cfg.units?.uppercase() ?: "app units",
                            if (cfg.timeZone == "device") "device time" else "station time",
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { confirmRemove = true }) {
                    Icon(Icons.Outlined.Delete, "Remove widget entry",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.size(4.dp))
                OutlinedButton(onClick = {
                    context.startActivity(
                        Intent(context, TideWidgetConfigActivity::class.java)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, entry.appWidgetId)
                    )
                }) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Edit")
                }
            }
        }
    }
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove this widget entry?") },
        text = { Text(
            "Launchers sometimes keep a record of a widget you've removed. " +
                "This forgets its stored settings and hides it here. If it is " +
                "still on a home screen it keeps working — remove it there to " +
                "delete it completely.") },
        confirmButton = {
            TextButton(onClick = {
                WidgetConfigStore.dismiss(context, entry.appWidgetId)
                confirmRemove = false
                onRemoved()
            }) { Text("Remove") }
        },
        dismissButton = {
            TextButton(onClick = { confirmRemove = false }) { Text("Cancel") }
        },
    )
}

/** "High 8:42 AM · Low 3:17 PM" from the widget's own data/config. */
private fun nextTideLine(data: TideData?, cfg: WidgetConfig, repo: TideRepository): String? {
    if (data == null) return null
    val now = System.currentTimeMillis()
    val offset = if (cfg.timeZone == "device")
        java.time.ZoneId.systemDefault()
    else Format.stationZone(data)
    val units = cfg.units ?: repo.units
    val tf = cfg.timeFormat ?: repo.timeFormat
    val upcoming = data.allEvents.filter { it.epochMillis > now }.sortedBy { it.epochMillis }
    val high = upcoming.firstOrNull { it.type == TideType.HIGH }
    val low = upcoming.firstOrNull { it.type == TideType.LOW }
    fun fmt(e: com.nicetide.tides.data.TideEvent) =
        "${Format.time(e.epochMillis, offset, tf)} · ${Format.height(e.heightMeters, units)}"
    return listOfNotNull(
        high?.let { "High ${fmt(it)}" },
        low?.let { "Low ${fmt(it)}" },
    ).joinToString("   ").ifEmpty { null }
}

/** The full widget catalogue grouped by category — every picker entry the
 *  launcher offers, pinned through the same requestPinWidget flow. */
@Composable
private fun WidgetPickerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val groups = listOf(
        "At a glance" to listOf(
            Triple("Conditions", "Air, sea, wind, waves, and tide state",
                com.nicetide.tides.widget.DashConditionsReceiver::class.java),
            Triple("Today", "The full coastal picture in one glance",
                com.nicetide.tides.widget.DashTodayReceiver::class.java),
            Triple("Activity", "Alerts, storms, quakes, and sky events",
                com.nicetide.tides.widget.DashEnvReceiver::class.java),
            Triple("Custom dashboard", "Your own grid — pick the fields",
                com.nicetide.tides.widget.DashCustomReceiver::class.java),
        ),
        "Tides" to listOf(
            Triple("Tide chart", "Curve, markers, events — grows with space",
                TideWidgetReceiver::class.java),
            Triple("Tide mini", "Just the height, direction, and next tide",
                com.nicetide.tides.widget.TideWidgetMiniReceiver::class.java),
            Triple("Tide table", "Upcoming highs and lows, times and heights",
                com.nicetide.tides.widget.DashTableReceiver::class.java),
            Triple("Tide countdown", "Time until the next high or low",
                com.nicetide.tides.widget.DashCountdownReceiver::class.java),
        ),
        "Marine & weather" to listOf(
            Triple("Marine", "Waves, swell, wind waves, sea temperature",
                com.nicetide.tides.widget.DashMarineReceiver::class.java),
            Triple("Surf & swell", "Swell period and direction, wind waves",
                com.nicetide.tides.widget.DashSurfReceiver::class.java),
            Triple("Wind dial", "Compass dial, gusts, direction shifts",
                com.nicetide.tides.widget.DashWindReceiver::class.java),
            Triple("Weather", "Temp, humidity, cloud, UV, air quality",
                com.nicetide.tides.widget.DashWeatherReceiver::class.java),
            Triple("Rain outlook", "Probability, amounts, next hours",
                com.nicetide.tides.widget.DashRainReceiver::class.java),
        ),
        "Forecasts & charts" to listOf(
            Triple("Hourly forecast", "The next hours of a variable you choose",
                com.nicetide.tides.widget.DashForecastReceiver::class.java),
            Triple("6-day outlook", "Week ahead — condition, high, and low",
                com.nicetide.tides.widget.DashWeekReceiver::class.java),
            Triple("Forecast chart", "A variable chart you configure",
                com.nicetide.tides.widget.DashChartVarReceiver::class.java),
        ),
        "Sky & earth" to listOf(
            Triple("Sun & moon", "Rise, set, phase, daylight",
                com.nicetide.tides.widget.DashAstroReceiver::class.java),
            Triple("Moon week", "Seven days of lunar phase",
                com.nicetide.tides.widget.DashMoonCalReceiver::class.java),
            Triple("Celestial events", "Sky events, launches, space weather",
                com.nicetide.tides.widget.DashEventsReceiver::class.java),
            Triple("Earthquakes", "Recent M4+ within 800 km — USGS",
                com.nicetide.tides.widget.DashQuakeReceiver::class.java),
        ),
        "Stat tiles" to listOf(
            Triple("Moon tile", "Phase, illumination, rise/set",
                com.nicetide.tides.widget.TideStatMoonReceiver::class.java),
            Triple("Sun tile", "Sunrise, sunset, day length",
                com.nicetide.tides.widget.TideStatSunReceiver::class.java),
            Triple("Wind tile", "Speed, direction, gusts — fits 1×1",
                com.nicetide.tides.widget.TideStatWindReceiver::class.java),
            Triple("Any stat", "Sea, air, waves, swell, clouds, UV, " +
                "air quality, pressure, earthquakes",
                com.nicetide.tides.widget.TideStatAnyReceiver::class.java),
        ),
    )
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a widget") },
        text = {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Every widget resizes to its cells and keeps its own " +
                        "location, theme, and units.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                groups.forEach { (group, items) ->
                    Text(
                        group.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                    items.forEach { (name, blurb, cls) ->
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                requestPinWidget(context, cls)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(vertical = 4.dp)
                                .fillMaxWidth()) {
                                Text(name, fontWeight = FontWeight.SemiBold)
                                Text(blurb,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun EmptyWidgets(context: Context, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.Widgets, null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text("No tide widgets yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Add a tide widget to see today's tides directly from your home screen.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAdd) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("Create widget")
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = {
            context.startActivity(
                Intent(context, TideWidgetConfigActivity::class.java))
        }) {
            Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("New widget defaults")
        }
    }
}

/** Ask the launcher to pin a new widget; falls back to a hint on old launchers. */
private fun requestPinWidget(context: Context, receiver: Class<*>) {
    val awm = AppWidgetManager.getInstance(context)
    if (awm.isRequestPinAppWidgetSupported) {
        val provider = ComponentName(context, receiver)
        val success = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, receiver)
                .setAction(com.nicetide.tides.widget.ACTION_WIDGET_PINNED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        awm.requestPinAppWidget(provider, null, success)
    } else {
        Toast.makeText(
            context,
            "Long-press your home screen → Widgets → NiceTide",
            Toast.LENGTH_LONG,
        ).show()
    }
}
