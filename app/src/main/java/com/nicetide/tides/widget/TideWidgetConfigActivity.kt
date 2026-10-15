package com.nicetide.tides.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.ChoicePills
import com.nicetide.tides.ui.SegControl
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.theme.NiceTideTheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Shown when the widget is placed (android:configure) and re-opened from the
 * widget's gear icon. Options apply to every NiceTide widget instance.
 */
class TideWidgetConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        // if the user backs out while adding, the widget must not be created
        setResult(RESULT_CANCELED)

        // which provider is being configured — the mini widget previews at
        // its own cell size; stat widgets show a metric picker
        val provider = runCatching {
            AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)
                ?.provider?.className
        }.getOrNull() ?: ""
        val isMini = provider.contains("Mini")
        val isStat = provider.contains("Stat")
        val statDefault = when {
            provider.contains("Moon") -> "moon"
            provider.contains("Sun") -> "sun"
            provider.contains("Wind") -> "wind"
            else -> "conditions"
        }
        // dashboard-family providers expose their template through the
        // receiver name (DashConditionsReceiver → "conditions")
        val dashTemplate = provider.substringAfterLast(".")
            .let { DASH_TEMPLATES[it] }

        setContent {
            val repo0 = TideRepository.get(this)
            NiceTideTheme(theme = repo0.theme, appearance = repo0.appearance) {
                ConfigScreen(
                    initial = WidgetConfigStore.load(this, appWidgetId),
                    isMini = isMini,
                    isStat = isStat,
                    statDefault = statDefault,
                    dashTemplate = dashTemplate,
                    onDone = { cfg ->
                        WidgetConfigStore.save(this, appWidgetId, cfg)
                        // repaint before finish() — lifecycleScope dies with the
                        // activity, so the update must complete inside it
                        lifecycleScope.launch {
                            runCatching {
                                WidgetUpdateWorker.updateAll(
                                    this@TideWidgetConfigActivity)
                            }
                            setResult(RESULT_OK, Intent().putExtra(
                                AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                            finish()
                        }
                    },
                    onReset = { WidgetConfig.DEFAULT },
                )
            }
        }
    }
}

/** The preview cell sizes the config screen offers — matched to the tiers
 *  the widget family renders at (approximate launcher cell aspect). The
 *  cell counts also describe the logical tile the bitmap emulates: dash
 *  previews scale their dp-derived layout bounds by them. */
private enum class PreviewSize(val label: String, val aspect: Float,
                               val cellX: Int, val cellY: Int) {
    SQUARE("1×1", 1.0f, 1, 1), MINI("2×1", 1.9f, 2, 1),
    COMPACT("4×1", 4.0f, 4, 1), STANDARD("4×2", 2.0f, 4, 2),
    DETAILED("4×4", 1.05f, 4, 4),
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ConfigScreen(
    initial: WidgetConfig,
    isMini: Boolean = false,
    isStat: Boolean = false,
    statDefault: String = "conditions",
    dashTemplate: String? = null,
    onDone: (WidgetConfig) -> Unit,
    onReset: () -> WidgetConfig,
) {
    var cfg by remember { mutableStateOf(initial) }
    var showLocPicker by remember { mutableStateOf(false) }
    var previewSize by remember {
        mutableStateOf(
            if (isStat) PreviewSize.SQUARE
            else if (isMini) PreviewSize.MINI
            else PreviewSize.STANDARD)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = remember { TideRepository.get(context) }

    // live preview — the exact bitmaps the widget draws at each tier, with
    // Compose replicas of the native text rows for compact/detailed
    val previewW = 1100
    val previewH = (previewW / previewSize.aspect).toInt()
    val preview by produceState<WidgetPreview?>(null, cfg, previewSize) {
        val data = runCatching { repo.getTides(cfg.locationSlug) }.getOrNull()
        if (data == null) { value = WidgetPreview(null, null, null); return@produceState }
        val offset = if (cfg.timeZone == "device")
            ZoneId.systemDefault()
        else Format.stationZone(data)
        val now = System.currentTimeMillis()
        val units = cfg.units ?: repo.units
        val timeFormat = cfg.timeFormat ?: repo.timeFormat
        val dateFormat = cfg.dateFormat ?: repo.dateFormat
        if (dashTemplate != null) {
            val lat = data.latitude; val lon = data.longitude
            val weather = if (lat != null && lon != null &&
                dashTemplate !in setOf("mooncal", "astro", "table", "quake",
                    "events", "env"))
                runCatching { repo.getWeatherReport(lat, lon) }.getOrNull()
            else null
            val extra = fetchDashExtras(repo, data, dashTemplate, cfg.fields)
            // ~72 dp per launcher cell — the bitmap is upscaled for
            // display, but layout decisions use the tile's true dp size
            val scale = previewW / (previewSize.cellX * 72f)
            value = WidgetPreview(data, DashBitmap.render(
                dashTemplate, DashBitmap.Ctx(
                    data = data, weather = weather, extra = extra,
                    w = previewW, h = previewH,
                    units = units, timeFormat = timeFormat, offset = offset,
                    windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                    distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                    config = cfg, now = now, stale = false,
                    scale = scale)), null)
            return@produceState
        }
        if (isStat) {
            val kind = cfg.statKind ?: statDefault
            val lat = data.latitude; val lon = data.longitude
            val weather = if (lat != null && lon != null)
                runCatching { repo.getWeatherReport(lat, lon) }.getOrNull()
            else null
            val quake = if (kind == "quake" && lat != null && lon != null)
                runCatching { repo.getRecentQuake(lat, lon) }.getOrNull()
            else null
            val sbmp = StatWidgetBitmap.render(
                kind = kind, data = data, weather = weather, quake = quake,
                widthPx = previewW, heightPx = previewH,
                units = units, timeFormat = timeFormat, offset = offset,
                windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                distUnit = repo.distUnit, pressureUnit = repo.pressureUnit,
                config = cfg)
            value = WidgetPreview(data, sbmp, null)
            return@produceState
        }
        val bmp: Bitmap? = when (previewSize) {
            PreviewSize.SQUARE -> TideMiniBitmap.render(
                data = data, widthPx = previewW, heightPx = previewH,
                units = units, timeFormat = timeFormat, offset = offset,
                config = cfg, now = now, stale = false)
            // the mini provider keeps its own identity at 2×1; the chart
            // provider renders its compact tier (text + sparkline) there
            PreviewSize.MINI -> if (isMini) TideMiniBitmap.render(
                data = data, widthPx = previewW, heightPx = previewH,
                units = units, timeFormat = timeFormat, offset = offset,
                config = cfg, now = now, stale = false)
            else TideChartBitmap.render(
                data = data, fromMillis = now - 6 * 3600_000L,
                toMillis = now + 24 * 3600_000L,
                widthPx = (previewW * 0.62f).toInt(), heightPx = previewH,
                units = units, timeFormat = timeFormat, offset = offset,
                config = cfg, dateFormat = dateFormat)
            PreviewSize.COMPACT -> TideChartBitmap.render(
                data = data, fromMillis = now - 6 * 3600_000L,
                toMillis = now + 24 * 3600_000L,
                widthPx = (previewW * 0.62f).toInt(), heightPx = previewH,
                units = units, timeFormat = timeFormat, offset = offset,
                config = cfg, dateFormat = dateFormat)
            PreviewSize.STANDARD, PreviewSize.DETAILED -> {
                if (cfg.style == "clock") TideClockBitmap.render(
                    data = data, widthPx = previewW,
                    heightPx = previewH, units = units,
                    timeFormat = timeFormat, offset = offset, config = cfg)
                else {
                    val from = now - (5.5 * 3600_000).toLong()
                    TideWidgetBitmap.render(
                        context = context, data = data,
                        fromMillis = from, toMillis = from + 48 * 3600_000L,
                        widthPx = previewW,
                        heightPx = if (previewSize == PreviewSize.DETAILED)
                            (previewH * 0.64f).toInt() else previewH,
                        units = units, timeFormat = timeFormat, offset = offset,
                        config = cfg, dateFormat = dateFormat).bitmap
                }
            }
        }
        val band = if (previewSize == PreviewSize.DETAILED &&
            cfg.style != "clock")
            detailBandModel(data, repo, cfg, offset, timeFormat, units, now, false)
        else null
        value = WidgetPreview(data, bmp, band)
    }

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = androidx.compose.ui.Alignment
                .CenterHorizontally,
        ) {
        Column(
            Modifier
                .widthIn(max = com.nicetide.tides.ui.CONTENT_MAX_W)
                .fillMaxWidth(),
        ) {
            // header — compact title in the app's vocabulary
            Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
                Text("Widget setup", style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text(
                    if (dashTemplate != null)
                        (DashBitmap.TEMPLATE_NAMES[dashTemplate] ?: "") +
                            " · preview updates as you change options"
                    else "Preview updates as you change options",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // preview card — the real widget render at each family size;
            // translucent bgs composite over the app canvas, approximating
            // wallpaper bleed
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                SegControl(
                    PreviewSize.entries.filter {
                        when {
                            isStat -> it != PreviewSize.MINI &&
                                it != PreviewSize.COMPACT
                            dashTemplate != null -> true
                            else -> it != PreviewSize.SQUARE
                        }
                    }.map { it.name to it.label },
                    previewSize.name,
                    { previewSize = PreviewSize.valueOf(it) },
                    modifier = Modifier.width(250.dp),
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    // the preview keeps the tier's real aspect so bitmaps
                    // fill edge-to-edge without distortion
                    .aspectRatio(previewSize.aspect, matchHeightConstraintsFirst = false)
                    .background(Color(cfg.resolvedBg.toInt())),
            ) {
                val data = preview?.data
                val bmp = preview?.bitmap
                if (bmp != null) {
                    // dash widgets render a single self-contained bitmap at
                    // every tier — none of the chart family's text replicas
                    if (dashTemplate != null) Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Preview",
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize())
                    else when (previewSize) {
                        PreviewSize.MINI -> if (isMini) Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview",
                            contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize())
                        else Row(Modifier.fillMaxSize()) {
                            CompactTextPreview(cfg, repo, data,
                                Modifier.width(92.dp).padding(
                                    start = 10.dp, top = 10.dp, bottom = 10.dp))
                            Image(bitmap = bmp.asImageBitmap(),
                                contentDescription = "Preview",
                                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                                modifier = Modifier.weight(1f).fillMaxSize())
                        }
                        PreviewSize.COMPACT -> Row(Modifier.fillMaxSize()) {
                            // replica of the compact tier's native text column
                            CompactTextPreview(cfg, repo, data,
                                Modifier.width(92.dp).padding(
                                    start = 10.dp, top = 10.dp, bottom = 10.dp))
                            Image(bitmap = bmp.asImageBitmap(),
                                contentDescription = "Preview",
                                contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                                modifier = Modifier.weight(1f).fillMaxSize())
                        }
                        PreviewSize.DETAILED -> Column(Modifier.fillMaxSize()) {
                            Image(bitmap = bmp.asImageBitmap(),
                                contentDescription = "Preview",
                                modifier = Modifier.fillMaxWidth()
                                    .weight(0.64f))
                            val band = preview?.band
                            if (band != null)
                                DetailBandPreview(band,
                                    cfg.resolvedText.toInt(),
                                    cfg.resolvedGraph.toInt())
                        }
                        else -> Image(bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview",
                            contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize())
                    }
                } else Box(Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center) {
                    Text("No tide data", style = MaterialTheme.typography.bodySmall,
                        color = Color(cfg.resolvedText.toInt()))
                }
            }

            Section("Location") {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            cfg.locationName
                                ?: "${repo.selectedLocation.name} (app default)",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (cfg.locationSlug != null) {
                            Text(
                                cfg.locationSlug!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(onClick = { showLocPicker = true }) { Text("Change") }
                }
            }

            if (isStat) {
                Section("Widget shows") {
                    com.nicetide.tides.ui.ChoicePills(
                        options = WidgetConfig.STAT_KINDS.map {
                            it.key to it.value },
                        selected = cfg.statKind ?: statDefault,
                        onSelect = { cfg = cfg.copy(statKind = it) },
                    )
                }
            }

            // --- dashboard-family options --------------------------------
            if (dashTemplate == "custom") {
                Section("Fields") {
                    val effective = cfg.fields.ifEmpty {
                        WidgetConfig.DEFAULT_CUSTOM_FIELDS }
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WidgetConfig.DASH_FIELDS.forEach { (id, label) ->
                            val on = id in effective
                            com.nicetide.tides.ui.LayerChip(label, on) {
                                val next = if (on) effective - id else
                                    if (effective.size < 12) effective + id
                                    else effective
                                cfg = cfg.copy(fields = next)
                            }
                        }
                    }
                    Text(
                        "Pick up to 12 — larger widgets show them all, " +
                            "smaller ones prioritize the first few.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            if (dashTemplate == "forecast" || dashTemplate == "chartvar") {
                Section("Variable") {
                    com.nicetide.tides.ui.ChoicePills(
                        options = WidgetConfig.CHART_VARS.map {
                            it.key to it.value },
                        selected = cfg.chartVar,
                        onSelect = { cfg = cfg.copy(chartVar = it) },
                    )
                }
                Section("Range") {
                    SegRow(
                        listOf("12" to "12 h", "24" to "24 h", "48" to "2 d",
                            "72" to "3 d", "168" to "7 d"),
                        cfg.rangeH.toString(),
                    ) { cfg = cfg.copy(rangeH = it.toInt()) }
                }
            }

            if (!isStat && dashTemplate == null) Section("Style") {
                SegRow(
                    options = WidgetConfig.STYLES.map { it.key to it.value },
                    selected = cfg.style,
                ) { cfg = cfg.copy(style = it) }
            }

            Section("Theme") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    WidgetConfig.THEMES.forEach { (name, t) ->
                        // "ocean" is the seafoam-on-navy app identity
                        val label = if (name == "ocean") "seafoam" else name
                        ThemeSwatch(label, t, cfg.theme == name) {
                            cfg = cfg.copy(theme = name)
                        }
                    }
                }
            }

            Section("Font size") {
                SegRow(
                    options = WidgetConfig.FONT_SCALES.map { it.key to it.key },
                    selected = WidgetConfig.FONT_SCALES.entries
                        .firstOrNull { it.value == cfg.fontScale }?.key ?: "M",
                ) { label ->
                    cfg = cfg.copy(fontScale = WidgetConfig.FONT_SCALES[label] ?: 1f)
                }
            }

            Section("Font color") {
                SwatchRow(WidgetConfig.FONT_COLORS, cfg.fontColor) {
                    cfg = cfg.copy(fontColor = it)
                }
                if (contrastRatio(cfg.resolvedText, cfg.resolvedBg) < 2.5) {
                    Text(
                        "Low contrast — text may be hard to read",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            Section("Background color") {
                SwatchRow(WidgetConfig.BG_COLORS, cfg.backgroundColor) {
                    cfg = cfg.copy(backgroundColor = it)
                }
            }

            Section("Graph color") {
                SwatchRow(WidgetConfig.GRAPH_COLORS, cfg.graphColor) {
                    cfg = cfg.copy(graphColor = it)
                }
            }

            Section("Background opacity") {
                SegRow(
                    options = WidgetConfig.OPACITIES.map { it.key to it.key },
                    selected = WidgetConfig.OPACITIES.entries
                        .firstOrNull { it.value == (cfg.bgOpacity ?: 1f) }
                        ?.key ?: "100%",
                ) { label ->
                    cfg = cfg.copy(bgOpacity = WidgetConfig.OPACITIES[label])
                }
            }

            if (!isStat && dashTemplate == null) Section("High & low events") {
                SegRow(
                    listOf("on" to "Shown", "off" to "Hidden"),
                    if (cfg.showEvents) "on" else "off",
                ) { cfg = cfg.copy(showEvents = it == "on") }
            }

            Section("Units") {
                SegRow(listOf("default" to "App default", "ft" to "Feet", "m" to "Meters"),
                    cfg.units ?: "default") { v ->
                    cfg = cfg.copy(units = if (v == "default") null else v)
                }
            }

            Section("Time format") {
                SegRow(listOf("default" to "App default", "12" to "12-hour", "24" to "24-hour"),
                    cfg.timeFormat ?: "default") { v ->
                    cfg = cfg.copy(timeFormat = if (v == "default") null else v)
                }
            }

            Section("Date order") {
                SegRow(listOf("default" to "App default", "us" to "Oct 14",
                    "intl" to "14 Oct"), cfg.dateFormat ?: "default") { v ->
                    cfg = cfg.copy(dateFormat = if (v == "default") null else v)
                }
            }

            Section("Time zone") {
                SegRow(listOf("station" to "Station local", "device" to "Device"),
                    cfg.timeZone) { v -> cfg = cfg.copy(timeZone = v) }
            }

            HorizontalDivider(
                Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            )

            Row(
                Modifier.fillMaxWidth().padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = { cfg = onReset() }) { Text("Reset to defaults") }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { onDone(cfg) }) { Text("Done") }
                }
            }
        }
        }
    }

    if (showLocPicker) {
        LocationPickerDialog(
            repo = repo,
            onPick = { loc ->
                cfg = cfg.copy(locationSlug = loc.slug, locationName = loc.name)
                showLocPicker = false
            },
            onUseAppDefault = {
                cfg = cfg.copy(locationSlug = null, locationName = null)
                showLocPicker = false
            },
            onDismiss = { showLocPicker = false },
        )
    }
}

/** Search tide-forecast.com for a station and assign it to this widget. */
@Composable
private fun LocationPickerDialog(
    repo: TideRepository,
    onPick: (com.nicetide.tides.data.TideLocation) -> Unit,
    onUseAppDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun search() {
        if (query.isBlank() || searching) return
        searching = true
        error = null
        scope.launch {
            runCatching { repo.searchLocation(query.trim()) }
                .onSuccess { onPick(it) }
                .onFailure { error = it.message ?: "Search failed" }
            searching = false
        }
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Widget location") },
        text = {
            Column {
                Text(
                    "This widget can show a different location than the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search tide locations") },
                    placeholder = { Text("e.g. Puerto Penasco") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { search() }),
                    trailingIcon = {
                        if (searching) androidx.compose.material3.CircularProgressIndicator(
                            Modifier.padding(10.dp), strokeWidth = 2.dp)
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { search() }, enabled = query.isNotBlank() && !searching) {
                Text("Search")
            }
        },
        dismissButton = {
            TextButton(onClick = onUseAppDefault) { Text("Use app location") }
        },
    )
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
    content()
}

@Composable
private fun ThemeSwatch(
    name: String,
    colors: WidgetConfig.ThemeColors,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp),
                ),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(colors.bg.toInt()))
            )
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(colors.graph.toInt()))
            )
        }
        Text(
            name.replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SwatchRow(colors: List<Long>, selected: Long?, onPick: (Long?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // "default" swatch — pill labeled Auto
        Box(
            Modifier
                .size(width = 46.dp, height = 30.dp)
                .clip(RoundedCornerShape(15.dp))
                .border(
                    width = if (selected == null) 3.dp else 1.dp,
                    color = if (selected == null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(15.dp),
                )
                .clickable { onPick(null) },
            contentAlignment = Alignment.Center,
        ) { Text("Auto", style = MaterialTheme.typography.labelSmall) }
        colors.forEach { c ->
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selected == c) 3.dp else 1.dp,
                        color = if (selected == c) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
                    .clickable { onPick(c) },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Color(c.toInt()))
                )
            }
        }
    }
}

/** What a preview render produced — the bitmap plus the data/band needed for
 *  Compose replicas of the native Glance rows. */
private data class WidgetPreview(
    val data: com.nicetide.tides.data.TideData?,
    val bitmap: Bitmap?,
    val band: DetailBandModel?,
)

/** Compose replica of the compact tier's native text column — same numbers
 *  the widget computes, so the preview stays honest. */
@Composable
private fun CompactTextPreview(
    cfg: WidgetConfig, repo: TideRepository,
    data: com.nicetide.tides.data.TideData?,
    modifier: Modifier = Modifier,
) {
    val text = Color(cfg.resolvedText.toInt())
    val accent = Color(cfg.resolvedGraph.toInt())
    val units = cfg.units ?: repo.units
    Column(modifier) {
        Text(
            (data?.locationName ?: cfg.locationName
                ?: repo.selectedLocation.name).substringBefore(","),
            style = MaterialTheme.typography.labelSmall, color = text,
            maxLines = 1)
        if (data != null) {
            val now = System.currentTimeMillis()
            val offset = if (cfg.timeZone == "device")
                ZoneId.systemDefault()
            else Format.stationZone(data)
            val h = com.nicetide.tides.data.TideMath.heightAt(data.allEvents, now)
            val next = com.nicetide.tides.data.TideMath.nextEvent(data.allEvents, now)
            val rising = com.nicetide.tides.data.TideMath.isRising(data.allEvents, now)
            Text(
                (if (rising) "▲ " else "▼ ") +
                    (h?.let { Format.height(it, units) } ?: "—") +
                    if (units == "ft") " ft" else " m",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = accent)
            if (next != null) {
                val tf = cfg.timeFormat ?: repo.timeFormat
                Text(
                    "${if (next.type == com.nicetide.tides.data.TideType.HIGH) "H" else "L"} " +
                        Format.time(next.epochMillis, offset, tf) +
                        " · " + com.nicetide.tides.data.TideMath.formatCountdown(
                            com.nicetide.tides.data.TideMath.countdownTo(next, now)),
                    style = MaterialTheme.typography.labelSmall,
                    color = text.copy(alpha = 0.72f))
            }
        }
    }
}

@Composable
private fun DetailBandPreview(model: DetailBandModel, textC: Int, accentC: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp)
            .background(Color(textC).copy(alpha = 0.14f)))
        Spacer(Modifier.height(7.dp))
        model.events.forEach { e ->
            Row(Modifier.fillMaxWidth().padding(bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(e.arrow, color = Color(accentC),
                    style = MaterialTheme.typography.labelSmall)
                Text("  " + e.label, color = Color(textC),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 1)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    Text(e.value, color = Color(textC).copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (model.footer.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(model.footer, color = Color(textC).copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelSmall, maxLines = 2)
        }
    }
}

private fun luminance(c: Long): Double {
    fun ch(v: Long): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * ch((c shr 16) and 0xFF) +
        0.7152 * ch((c shr 8) and 0xFF) +
        0.0722 * ch(c and 0xFF)
}

private fun contrastRatio(a: Long, b: Long): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

@Composable
private fun SegRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    SegControl(options, selected, onSelect)
}
