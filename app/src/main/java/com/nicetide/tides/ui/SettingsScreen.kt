package com.nicetide.tides.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nicetide.tides.data.AlertRule
import com.nicetide.tides.data.Appearance
import com.nicetide.tides.ui.theme.THEME_PRESETS
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideSpace
import com.nicetide.tides.ui.theme.TideTokens
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: TideViewModel,
    state: TideViewModel.UiState,
    modifier: Modifier = Modifier,
    onOpenWidgets: (() -> Unit)? = null,
) {
    // "system" has no fixed widget palette so picking it never prompts —
    // concrete presets map through WidgetConfig.themeKeyFor, shared with
    // the notification surfaces
    val themeCtx = androidx.compose.ui.platform.LocalContext.current
    val themeScope = androidx.compose.runtime.rememberCoroutineScope()
    var pendingWidgetTheme by remember {
        mutableStateOf<com.nicetide.tides.ui.theme.ThemePreset?>(null) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = CONTENT_MAX_W).fillMaxWidth()) {

        // ---- Appearance studio ------------------------------------------
        StudioHeader("Appearance", "The palette follows you everywhere")

        // theme gallery — presets are starting points, not the ceiling
        val systemDark = isSystemInDarkTheme()
        // custom colors — progressive disclosure behind one row
        var colorLabOpen by remember { mutableStateOf(false) }
        val hasCustom = state.appearance.hasOverrides
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TideSpace.ScreenEdge),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            maxItemsInEachRow = 2,
        ) {
            THEME_PRESETS.forEach { preset ->
                ThemeCard(
                    preset = preset,
                    selected = state.theme == preset.id,
                    systemDark = systemDark,
                    appearance = state.appearance,
                    onSelect = {
                        vm.setTheme(preset.id)
                        if (preset.id != "system")
                            pendingWidgetTheme = preset
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            // odd preset count leaves a full-width orphan — the color lab
            // fills the sibling slot and doubles as its doorway
            if (THEME_PRESETS.size % 2 == 1) {
                val cs = MaterialTheme.colorScheme
                Column(
                    Modifier.weight(1f)
                        .clickable { colorLabOpen = true }
                        .semantics {
                            contentDescription =
                                "Custom palette — opens color editor" },
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(84.dp)
                            .clip(RoundedCornerShape(TideRadius.M))
                            .border(1.dp, cs.onSurface.copy(alpha = 0.14f),
                                RoundedCornerShape(TideRadius.M)),
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Brush.linearGradient(listOf(
                                Color(0xFF5E9CF5), Color(0xFF43C6DB),
                                Color(0xFF4CC38A), Color(0xFFF5B84C),
                                Color(0xFFF0734F), Color(0xFF7B4FE0))))
                        }
                        Icon(Icons.Outlined.Tune, null,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.align(Alignment.Center)
                                .size(26.dp))
                    }
                    Text("Custom palette",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 5.dp))
                    Text(
                        if (hasCustom) "Overrides active"
                        else "Paint any role",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurface.copy(alpha = 0.55f), maxLines = 1)
                }
            }
        }

        // live swatch — renders with the effective colors right now
        AppearancePreview(
            Modifier.padding(horizontal = TideSpace.ScreenEdge, vertical = 10.dp),
            imperial = state.units == "ft",
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            shape = RoundedCornerShape(TideRadius.M),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TideSpace.ScreenEdge)
                .clickable { colorLabOpen = !colorLabOpen },
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Tune, null,
                    tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Customize colors",
                        style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (hasCustom) "Custom palette active"
                        else "Paint any role — presets stay the base",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(
                    if (colorLabOpen) Icons.Outlined.ExpandLess
                    else Icons.Outlined.ExpandMore,
                    contentDescription = if (colorLabOpen) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = colorLabOpen,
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
            Column {
                ContrastWarning(contrastProblems(
                    state.appearance, MaterialTheme.colorScheme))
                COLOR_ROLES.forEach { role ->
                    ColorRoleRow(role, state.appearance) { vm.setAppearance(it) }
                }
                if (hasCustom) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = TideSpace.ScreenEdge,
                                vertical = 2.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = vm::resetAppearance) {
                            Icon(Icons.Outlined.RestartAlt, null,
                                modifier = Modifier.padding(end = 4.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Reset all colors")
                        }
                    }
                }
            }
        }

        // ---- Chart --------------------------------------------------------
        StudioHeader("Chart", "How the curve presents itself")

        // presets bundle the fine controls for people who just want a look
        SettingSub("Style preset") {
            SegmentedSetting(
                options = listOf(
                    "designed" to "Designed", "clean" to "Clean",
                    "precise" to "Precise"),
                selected = chartPreset(state),
                onSelect = { vm.setChartPreset(it) },
            )
        }
        SettingSub("Water fill") {
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = TideSpace.ScreenEdge),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Dim", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = state.chartFill,
                    onValueChange = vm::setChartFill,
                    valueRange = 0.3f..1.5f,
                    modifier = Modifier.weight(1f)
                        .padding(horizontal = 10.dp),
                )
                Text("Vivid", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SettingSub("Extrema labels") {
            SegmentedSetting(
                options = listOf(
                    "full" to "Full", "compact" to "Compact",
                    "hidden" to "Hidden"),
                selected = state.chartLabels,
                onSelect = vm::setChartLabels,
            )
        }
        SettingSub("High/low markers") {
            SegmentedSetting(
                options = listOf("on" to "Shown", "off" to "Hidden"),
                selected = if (state.chartMarkers) "on" else "off",
                onSelect = { vm.setChartMarkers(it == "on") },
            )
        }
        SettingSub("Now indicator") {
            SegmentedSetting(
                options = listOf("on" to "Shown", "off" to "Hidden"),
                selected = if (state.chartNowline) "on" else "off",
                onSelect = { vm.setChartNowline(it == "on") },
            )
        }
        SettingSub("Sun & moon markers") {
            SegmentedSetting(
                options = listOf("on" to "Shown", "off" to "Hidden"),
                selected = if (state.showSunMoon) "on" else "off",
                onSelect = { vm.setShowSunMoon(it == "on") },
            )
        }
        SettingSub("Night bands") {
            SegmentedSetting(
                options = listOf("on" to "Shown", "off" to "Hidden"),
                selected = if (state.chartNight) "on" else "off",
                onSelect = { vm.setChartNight(it == "on") },
            )
        }
        SettingSub("Gridlines") {
            SegmentedSetting(
                options = listOf("on" to "Shown", "off" to "Hidden"),
                selected = if (state.chartGrid) "on" else "off",
                onSelect = { vm.setChartGrid(it == "on") },
            )
        }

        // ---- Display -------------------------------------------------------
        StudioHeader("Display", "Type and motion")

        SettingSub("Text size") {
            val scaleKey = when {
                state.textScale <= 0.95f -> "0.9"
                state.textScale <= 1.07f -> "1.0"
                state.textScale <= 1.22f -> "1.15"
                else -> "1.3"
            }
            SegmentedSetting(
                options = listOf(
                    "0.9" to "Compact", "1.0" to "Default",
                    "1.15" to "Large", "1.3" to "XL"),
                selected = scaleKey,
                onSelect = { vm.setTextScale(it.toFloat()) },
            )
        }
        SettingSub("Animation") {
            SegmentedSetting(
                options = listOf(
                    "full" to "Full", "subtle" to "Subtle", "off" to "Off"),
                selected = state.motion,
                onSelect = vm::setMotion,
            )
            Text(
                "Subtle keeps transitions but stills the living ocean scenes; Off lands everything instantly.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )
        }

        // ---- Measurements --------------------------------------------------
        StudioHeader("Measurements", "Each unit, its own choice")

        SettingSub("Tide height") {
            SegmentedSetting(
                options = listOf("ft" to "Feet", "m" to "Meters"),
                selected = state.units,
                onSelect = vm::setUnits,
            )
        }
        SettingSub("Wind speed") {
            SegmentedSetting(
                options = listOf(
                    "auto" to "Auto", "mph" to "mph",
                    "kmh" to "km/h", "kn" to "Knots"),
                selected = state.windUnit,
                onSelect = vm::setWindUnit,
            )
        }
        SettingSub("Temperature") {
            SegmentedSetting(
                options = listOf(
                    "auto" to "Auto", "f" to "°F", "c" to "°C"),
                selected = state.tempUnit,
                onSelect = vm::setTempUnit,
            )
        }
        SettingSub("Distance & visibility") {
            SegmentedSetting(
                options = listOf(
                    "auto" to "Auto", "mi" to "mi", "km" to "km",
                    "nmi" to "nmi"),
                selected = state.distUnit,
                onSelect = vm::setDistUnit,
            )
        }
        SettingSub("Pressure") {
            SegmentedSetting(
                options = listOf(
                    "auto" to "Auto", "hpa" to "hPa", "inhg" to "inHg"),
                selected = state.pressureUnit,
                onSelect = vm::setPressureUnit,
            )
        }
        SettingSub("Time format") {
            SegmentedSetting(
                options = listOf("12" to "12-hour", "24" to "24-hour"),
                selected = state.timeFormat,
                onSelect = vm::setTimeFormat,
            )
        }
        SettingSub("Date order") {
            SegmentedSetting(
                options = listOf(
                    "us" to "Oct 14", "intl" to "14 Oct"),
                selected = state.dateFormat,
                onSelect = vm::setDateFormat,
            )
        }
        SettingSub("Time zone") {
            SegmentedSetting(
                options = listOf("station" to "Station local", "device" to "Device"),
                selected = state.timeZone,
                onSelect = vm::setTimeZone,
            )
        }

        // ---- Alerts (existing machinery, restyled header) -------------------
        StudioHeader("Tide alerts")
        AlertControls(vm, state)

        // ---- Sky events & rocket launches -----------------------------------
        StudioHeader("Sky events & launches")
        SkyLaunchAlertControls(vm, state)

        // shown only while Data Saver restricts this app's background data
        val context = androidx.compose.ui.platform.LocalContext.current
        val bgRestricted = androidx.compose.runtime.remember {
            com.nicetide.tides.data.TideRepository.get(context)
                .backgroundDataRestricted()
        }
        if (bgRestricted) {
            StudioHeader("Cellular updates")
            Surface(
                color = Color(TideTokens.WARNING).copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TideSpace.ScreenEdge),
            ) {
                ListItem(
                    headlineContent = { Text("Data Saver is blocking updates") },
                    supportingContent = {
                        Text("Widgets and alerts may not refresh on cellular. Tap to allow NiceTide unrestricted data.")
                    },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        context.startActivity(android.content.Intent(
                            android.provider.Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS))
                    },
                )
            }
        }

        // ---- Widgets + About -----------------------------------------------
        if (onOpenWidgets != null) {
            StudioHeader("Home screen")
            ListItem(
                headlineContent = { Text("Widgets") },
                supportingContent = {
                    Text("Each widget has its own look — themes, colors, opacity",
                        style = MaterialTheme.typography.bodySmall)
                },
                leadingContent = {
                    Icon(Icons.Outlined.GridView,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary)
                },
                trailingContent = {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                colors = androidx.compose.material3.ListItemDefaults.colors(
                    containerColor = Color.Transparent),
                modifier = Modifier.clickable { onOpenWidgets() },
            )
        }

        StudioHeader("About")
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TideSpace.ScreenEdge),
        ) {
            Column {
                // the whole provider-preference panel lives behind this row —
                // most people never need it since fallbacks auto-pick what a
                // location can actually serve
                var sourcesOpen by androidx.compose.runtime.saveable.rememberSaveable {
                    androidx.compose.runtime.mutableStateOf(false) }
                ListItem(
                    headlineContent = { Text("Data sources") },
                    supportingContent = { Text("Tides: tide-forecast.com → NOAA CO-OPS → openwaters.io → UKHO → Stormglass → on-device estimate → cache. Weather: Open-Meteo (or NWS) → MET Norway. Also: USGS quakes, NHC + JTWC storms, RainViewer radar, Weather Underground stations, Launch Library 2, NOAA SWPC. The header pill shows which source served the current data.") },
                    trailingContent = {
                        Icon(
                            if (sourcesOpen) Icons.Outlined.ExpandLess
                            else Icons.Outlined.ExpandMore,
                            contentDescription = if (sourcesOpen) "Collapse" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent),
                    modifier = Modifier.clickable { sourcesOpen = !sourcesOpen },
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = sourcesOpen,
                    enter = androidx.compose.animation.expandVertically(
                        animationSpec = motionSpec(androidx.compose.animation.core.tween(
                            TideMotion.MORPH, easing = TideMotion.EaseOut))) +
                        androidx.compose.animation.fadeIn(
                            motionSpec(androidx.compose.animation.core.tween(
                                TideMotion.MORPH))),
                    exit = androidx.compose.animation.shrinkVertically(
                        animationSpec = motionSpec(androidx.compose.animation.core.tween(
                            TideMotion.MORPH, easing = TideMotion.EaseOut))) +
                        androidx.compose.animation.fadeOut(
                            motionSpec(androidx.compose.animation.core.tween(
                                TideMotion.SNAPPY))),
                ) {
                    Column(Modifier.padding(bottom = 10.dp)) {
                        SettingSub("Tide predictions") {
                            ChoicePills(
                                options = com.nicetide.tides.data.TideSourceId.entries
                                    .map { it.name.lowercase() to it.label },
                                selected = state.tideSource,
                                onSelect = vm::setTideSource,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Text(
                                when (state.tideSource) {
                                    "noaa" -> "Official US CO-OPS predictions at the nearest " +
                                        "station. Falls back to the global chain off-coverage."
                                    "ukho" -> "Official UK Hydrographic Office predictions — " +
                                        "needs a free Admiralty API key below."
                                    "slackwater" -> "Open harmonic-constituent predictions " +
                                        "(~20k stations). Falls back to the site table."
                                    "forecast" -> "The 30-day site table with moon phases and " +
                                        "marine weather. Falls back to official feeds."
                                    else -> "Site table first for moon & weather, then NOAA " +
                                        "and Openwaters — whichever can serve the location."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }

                        if (state.tideSource == "ukho") {
                            SettingSub("Admiralty API key") {
                                KeyField(
                                    value = state.ukhoApiKey,
                                    onChange = vm::setUkhoApiKey,
                                    hint = "Ocp-Apim key from admiralryapi… developer portal",
                                )
                            }
                        }

                        SettingSub("Weather & marine") {
                            ChoicePills(
                                options = com.nicetide.tides.data.WeatherSourceId.entries
                                    .map { it.name.lowercase() to it.label },
                                selected = state.weatherSource,
                                onSelect = vm::setWeatherSource,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Text(
                                when (state.weatherSource) {
                                    "nws" -> "Official US gridded forecast — marine fields " +
                                        "filled by Open-Meteo. Global fallback stays armed."
                                    "openmeteo" -> "Global model + wave/swell fields, " +
                                        "with MET Norway as the fallback."
                                    else -> "Open-Meteo first, MET Norway if it falters. " +
                                        "Airport METARs fill in measured air temperature."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }

                        SettingSub("Weather Underground key (optional)") {
                            KeyField(
                                value = state.wuApiKey,
                                onChange = vm::setWuApiKey,
                                hint = "Blank uses the built-in key — or paste a free key from wunderground.com/member/api-keys",
                            )
                        }

                        SettingSub("Backup data keys (optional)") {
                            Column(Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Every feed already has a free fallback. " +
                                        "These keys arm two more: Stormglass " +
                                        "(worldwide tide model) and WAQI " +
                                        "(air quality).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant)
                                KeyField(
                                    value = state.sgApiKey,
                                    onChange = vm::setSgApiKey,
                                    hint = "Stormglass key — worldwide tide backup",
                                )
                                KeyField(
                                    value = state.waqiKey,
                                    onChange = vm::setWaqiKey,
                                    hint = "WAQI token — air quality backup",
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    Modifier.padding(start = 16.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                ListItem(
                    headlineContent = { Text("Disclaimer") },
                    supportingContent = { Text("Predicted tides may differ from actual conditions. Not for navigation.") },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent),
                )
                HorizontalDivider(
                    Modifier.padding(start = 16.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                ListItem(
                    headlineContent = {
                        Text("NiceTide ${com.nicetide.tides.BuildConfig.VERSION_NAME}") },
                    supportingContent = { Text("Open source · MIT license · no ads, no tracking") },
                    colors = androidx.compose.material3.ListItemDefaults.colors(
                        containerColor = Color.Transparent),
                )
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 12.dp))
        }
    }

    // offer to paint every placed widget with the palette just picked —
    // "No" leaves each widget's own theme untouched
    val dialogSystemDark = isSystemInDarkTheme()
    pendingWidgetTheme?.let { preset ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingWidgetTheme = null },
            title = { Text("Match widgets to ${preset.title}?") },
            text = { Text(
                "Update every widget on your home screen to this theme? " +
                    "Widgets keep their location, size, and other settings.") },
            confirmButton = {
                TextButton(onClick = {
                    val key = com.nicetide.tides.widget.WidgetConfig
                        .themeKeyFor(preset.id, dialogSystemDark)
                    pendingWidgetTheme = null
                    themeScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            com.nicetide.tides.widget.WidgetUpdateWorker
                                .applyThemeToAll(themeCtx, key) }
                    }
                }) { Text("Match widgets") }
            },
            dismissButton = {
                TextButton(onClick = { pendingWidgetTheme = null }) {
                    Text("Keep widget themes") }
            },
        )
    }
}

// ------------------------------------------------------------------ parts

/** Gallery-level header — bigger presence than the old section labels. */
@Composable
private fun StudioHeader(title: String, subtitle: String? = null) {
    Column(Modifier.padding(
        start = TideSpace.ScreenEdge, top = 22.dp, bottom = 8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        if (subtitle != null) Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingSub(label: String, content: @Composable () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 5.dp),
    )
    content()
}

/** Which bundled look the fine controls currently match — a label, not a
 *  stored value, so tweaking any knob naturally leaves the preset. */
private fun chartPreset(state: TideViewModel.UiState): String = when {
    !state.chartGrid && !state.chartMarkers && state.chartLabels == "hidden"
        && state.chartFill >= 1.2f -> "clean"
    state.chartGrid && state.chartMarkers && state.chartLabels == "full"
        && state.chartFill <= 0.9f -> "precise"
    else -> "designed"
}

/** Chart style bundles — one tap re-tunes the four knobs coherently. */
private fun TideViewModel.setChartPreset(id: String) {
    when (id) {
        "clean" -> {
            setChartGrid(false); setChartMarkers(false)
            setChartLabels("hidden"); setChartFill(1.3f)
        }
        "precise" -> {
            setChartGrid(true); setChartMarkers(true)
            setChartLabels("full"); setChartFill(0.8f)
        }
        else -> {
            setChartGrid(true); setChartMarkers(true)
            setChartLabels("full"); setChartFill(1f)
        }
    }
}

@Composable
private fun AlertControls(vm: TideViewModel, state: TideViewModel.UiState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* if denied, the alert check no-ops quietly */ }
    SegmentedSetting(
        options = listOf("on" to "On", "off" to "Off"),
        selected = if (state.alertsEnabled) "on" else "off",
        onSelect = { v ->
            val on = v == "on"
            vm.setAlertsEnabled(on)
            if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        },
    )
    if (state.alertsEnabled) {
        SettingSub("Remind me before") {
            SegmentedSetting(
                options = listOf(
                    "15" to "15 min", "30" to "30 min", "45" to "45 min",
                    "60" to "1 hour", "120" to "2 hours",
                ),
                selected = state.alertsLeadMin.toString(),
                onSelect = { vm.setAlertsLeadMin(it.toInt()) },
            )
        }
        SettingSub("For") {
            SegmentedSetting(
                options = listOf(
                    "all" to "High & low", "high" to "Highs only", "low" to "Lows only",
                ),
                selected = state.alertsKinds,
                onSelect = vm::setAlertsKinds,
            )
        }
        SettingSub("High tide at least") {
            // stored in meters; labels follow the height-unit preference
            val highOpts = listOf(0f, 3.05f, 3.66f, 4.27f, 4.88f)
            SegmentedSetting(
                options = highOpts.map { v ->
                    v.toString() to if (v == 0f) "Any"
                    else if (state.units == "ft")
                        "${kotlin.math.round(v * 3.28084f).toInt()} ft"
                    else "${v} m"
                },
                selected = state.alertsMinHighM.toString(),
                onSelect = { vm.setAlertsMinHighM(it.toFloat()) },
            )
        }
        SettingSub("Exceptional tides only") {
            SegmentedSetting(
                options = listOf("off" to "Off", "on" to "Top ~10% of highs"),
                selected = if (state.alertsExceptional) "on" else "off",
                onSelect = { vm.setAlertsExceptional(it == "on") },
            )
        }
        AlertRulesSection(vm, state)
        Text(
            "Alerts are generated on-device — no account, no server.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp),
        )
    }

    SettingSub("On the lock screen") {
        SegmentedSetting(
            options = listOf("on" to "On", "off" to "Off"),
            selected = if (state.liveUpdateEnabled) "on" else "off",
            onSelect = { v ->
                val on = v == "on"
                vm.setLiveUpdateEnabled(on)
                if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    permLauncher.launch(
                        android.Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
    }
    Text(
        "A live tide tracker — next event, live countdown, and the tide " +
        "curve — pinned on the lock screen and notification shade. " +
        "Android doesn't promote custom-drawn cards to Samsung's Now Bar.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp),
    )
}

/** Sky-event and launch reminders — independent of the tide-alert master
 *  switch; each posts on the shared "sky_alerts" channel. */
@Composable
private fun SkyLaunchAlertControls(vm: TideViewModel, state: TideViewModel.UiState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* if denied, the alert check no-ops quietly */ }

    fun toggle(v: Boolean, set: (Boolean) -> Unit) {
        set(v)
        if (v && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    SettingSub("Sky events") {
        SegmentedSetting(
            options = listOf("on" to "On", "off" to "Off"),
            selected = if (state.skyEventAlertsEnabled) "on" else "off",
            onSelect = { toggle(it == "on", vm::setSkyEventAlertsEnabled) },
        )
    }
    SettingSub("Rocket launches") {
        SegmentedSetting(
            options = listOf("on" to "On", "off" to "Off"),
            selected = if (state.launchAlertsEnabled) "on" else "off",
            onSelect = { toggle(it == "on", vm::setLaunchAlertsEnabled) },
        )
    }
    Text(
        "Heads-ups for meteor showers, eclipses, named full moons, and " +
        "upcoming launches at Vandenberg, Cape Canaveral, and Kennedy. " +
        "Alerts are generated on-device — no account, no server.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp),
    )
}

/** Custom alert rules — list of live rules plus an add-rule composer. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AlertRulesSection(vm: TideViewModel, state: TideViewModel.UiState) {
    var adding by remember { mutableStateOf(false) }
    var addType by remember { mutableStateOf("tide_above") }
    var addThreshold by remember { mutableStateOf(0.0) }
    var addDaylight by remember { mutableStateOf(false) }

    SettingSub("Custom rules") {
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.alertRules.forEach { rule ->
                Surface(
                    color = glassColor(),
                    border = glassBorder(),
                    shape = RoundedCornerShape(TideRadius.M),
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ruleLabel(rule, state.units, state.windUnit),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        // daylight gate — meaningful for the timed rules
                        if (rule.type in setOf("tide_above", "tide_below",
                                "swell_above", "wind_above")) {
                            val dl = rule.daylightOnly
                            Surface(
                                color = if (dl) MaterialTheme.colorScheme
                                    .primary.copy(alpha = 0.22f)
                                else glassColor(),
                                border = glassBorder(),
                                shape = RoundedCornerShape(TideRadius.M),
                                modifier = Modifier.clickable {
                                    vm.setAlertRuleDaylight(rule.id, !dl)
                                },
                            ) {
                                Text(
                                    "☀",
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    color = if (dl) MaterialTheme.colorScheme
                                        .primary else MaterialTheme.colorScheme
                                        .onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(
                                        horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                        Icon(
                            Icons.Outlined.Close, "Remove rule",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { vm.removeAlertRule(rule.id) }
                                .padding(8.dp),
                        )
                    }
                }
            }

            if (!adding) {
                TextButton(onClick = {
                    addType = "tide_above"
                    addThreshold =
                        AlertRule.thresholdPresets("tide_above").first()
                    adding = true
                }) { Text("+ Add a rule") }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlertRule.TYPES.forEach { (type, label) ->
                        val sel = type == addType
                        Surface(
                            color = if (sel)
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else glassColor(),
                            border = glassBorder(),
                            shape = RoundedCornerShape(TideRadius.M),
                            modifier = Modifier.clickable {
                                addType = type
                                if (AlertRule.needsThreshold(type))
                                    addThreshold =
                                        AlertRule.thresholdPresets(type).first()
                            },
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(
                                    horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (AlertRule.needsThreshold(addType)) {
                    val presets = AlertRule.thresholdPresets(addType)
                    SegmentedSetting(
                        options = presets.map { v ->
                            v.toString() to thresholdLabel(
                                addType, v, state.units, state.windUnit)
                        },
                        selected = addThreshold.toString(),
                        onSelect = { addThreshold = it.toDouble() },
                    )
                }
                if (addType in setOf("tide_above", "tide_below",
                        "swell_above", "wind_above")) {
                    val dl = addDaylight
                    Surface(
                        color = if (dl) MaterialTheme.colorScheme.primary
                            .copy(alpha = 0.22f) else glassColor(),
                        border = glassBorder(),
                        shape = RoundedCornerShape(TideRadius.M),
                        modifier = Modifier.clickable { addDaylight = !dl },
                    ) {
                        Text(
                            "☀ Daylight hours only",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(
                                horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        vm.addAlertRule(addType,
                            if (AlertRule.needsThreshold(addType))
                                addThreshold else null,
                            daylightOnly = addDaylight)
                        adding = false
                        addDaylight = false
                    }) { Text("Add") }
                    TextButton(onClick = { adding = false }) { Text("Cancel") }
                }
            }
        }
    }
}

private fun ruleLabel(rule: AlertRule, units: String, windUnit: String): String {
    val t = rule.threshold ?: 0.0
    val base = when (rule.type) {
        "tide_above" -> "High tide ≥ ${Format.heightWithUnit(t, units)}"
        "tide_below" -> "Low tide ≤ ${Format.heightWithUnit(t, units)}"
        "swell_above" -> "Swell ≥ ${Format.heightWithUnit(t, units)}"
        "wind_above" -> "Wind ≥ ${Format.windSpeed(t, units, windUnit)}"
        "solunar_major" -> "Solunar major window starts"
        "advisory" -> "Weather advisory issued"
        else -> AlertRule.TYPES[rule.type] ?: rule.type
    }
    return if (rule.daylightOnly) "$base · daylight only" else base
}

private fun thresholdLabel(
    type: String, v: Double, units: String, windUnit: String,
): String = when (type) {
    "wind_above" -> Format.windSpeed(v, units, windUnit)
    else -> Format.heightWithUnit(v, units)
}

@Composable
private fun SegmentedSetting(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    SegControl(options, selected, onSelect, Modifier.padding(horizontal = 16.dp))
}

/** Single-line API-key field — persists on every edit, no confirm step. */
@Composable
private fun KeyField(value: String, onChange: (String) -> Unit, hint: String) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(hint, style = MaterialTheme.typography.bodySmall) },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    )
}
