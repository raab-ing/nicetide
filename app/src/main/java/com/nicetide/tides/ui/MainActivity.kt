package com.nicetide.tides.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nicetide.tides.BuildConfig
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.YearSeries
import com.nicetide.tides.notify.TideAlerts
import com.nicetide.tides.ui.theme.NiceTideTheme
import com.nicetide.tides.ui.theme.TideRadius
import com.nicetide.tides.ui.theme.TideTokens
import com.nicetide.tides.ui.theme.gradientStops
import com.nicetide.tides.widget.WidgetUpdateWorker
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A widget bound to its own station opens the app at that location. */
    private val pendingLocation =
        kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** A widget tap's target tab — chart widgets open Charts, moon opens
     *  Solunar, etc.; null → land wherever the app was left. */
    private val pendingRoute =
        kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // full bleed — no translucent scrim band behind the system bars
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        // refresh/alerts worker runs even with no widgets placed
        WidgetUpdateWorker.schedule(this)
        TideAlerts.ensureChannel(this)
        com.nicetide.tides.notify.SkyAlerts.ensureChannel(this)
        // long-press launcher shortcuts — Today / Charts / Forecast quick
        // actions riding the same EXTRA_ROUTE deep links the widgets use
        com.nicetide.tides.AppShortcuts.install(this)
        pendingLocation.value = intent?.getStringExtra(
            com.nicetide.tides.widget.EXTRA_LOCATION_SLUG)
        pendingRoute.value = intent?.getStringExtra(
            com.nicetide.tides.widget.EXTRA_ROUTE)
        // preview export — renders each widget type to PNG for the launcher's
        // picker screenshots: am start --ez nicetide_export_previews true
        // DEBUG-only: the activity is exported, so without the gate any app
        // could poke this intent and write PNGs to external storage
        if (BuildConfig.DEBUG &&
            intent?.getBooleanExtra("nicetide_export_previews", false) == true) {
            lifecycleScope.launch {
                com.nicetide.tides.widget.PreviewExport.run(this@MainActivity)
                finish()
            }
        } else {
            setContent { NiceTideApp(deepLink = pendingLocation,
                deepLinkRoute = pendingRoute) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        pendingLocation.value = intent.getStringExtra(
            com.nicetide.tides.widget.EXTRA_LOCATION_SLUG)
        pendingRoute.value = intent.getStringExtra(
            com.nicetide.tides.widget.EXTRA_ROUTE)
    }
}

private val TAB_ROUTES = setOf("today", "charts", "weather", "wonder", "tables", "solunar")

/** Destinations that only make sense with tide data — hidden from the nav
 *  and redirected away from when the loaded place has no tide coverage. */
private val TIDE_ROUTES = setOf("charts", "tables")
// ordered — drives the directional slide between tabs
private val TAB_ORDER = listOf("today", "charts", "weather", "wonder", "tables", "solunar")

/** Tab hops slide horizontally at ~1/6 parallax in the direction travelled;
 *  pushes (settings/places/widgets) rise from below; pops mirror both.
 *  Under reduced motion navigation degrades to a pure crossfade — direction
 *  without translation. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.navEnter(
    pop: Boolean, ambient: Boolean,
): EnterTransition {
    val from = TAB_ORDER.indexOf(initialState.destination.route)
    val to = TAB_ORDER.indexOf(targetState.destination.route)
    if (!ambient) return fadeIn(tween(TideMotion.SNAPPY))
    return when {
        from >= 0 && to >= 0 && !pop -> {
            val dir = if (to > from) 1 else -1
            slideInHorizontally(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { dir * it / 6 } +
                fadeIn(tween(TideMotion.SETTLE))
        }
        from >= 0 && to >= 0 -> {   // pop between tabs — reverse direction
            val dir = if (to > from) 1 else -1
            slideInHorizontally(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { dir * it / 6 } +
                fadeIn(tween(TideMotion.SETTLE))
        }
        else -> if (pop)
            slideInVertically(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { -it / 12 } +
                fadeIn(tween(TideMotion.SETTLE))
        else
            slideInVertically(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { it / 10 } +
                fadeIn(tween(TideMotion.SETTLE))
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.navExit(
    pop: Boolean, ambient: Boolean,
): ExitTransition {
    val from = TAB_ORDER.indexOf(initialState.destination.route)
    val to = TAB_ORDER.indexOf(targetState.destination.route)
    if (!ambient) return fadeOut(tween(TideMotion.SNAPPY))
    return when {
        from >= 0 && to >= 0 -> {
            val dir = if (to > from) 1 else -1
            slideOutHorizontally(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { -dir * it / 10 } +
                fadeOut(tween(TideMotion.SETTLE))
        }
        else -> if (pop)
            slideOutVertically(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)) { it / 10 } +
                fadeOut(tween(TideMotion.SETTLE))
        else
            fadeOut(tween(TideMotion.SNAPPY))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NiceTideApp(
    vm: TideViewModel = viewModel(),
    deepLink: kotlinx.coroutines.flow.MutableStateFlow<String?>? = null,
    deepLinkRoute: kotlinx.coroutines.flow.MutableStateFlow<String?>? = null,
) {
    val state by vm.state.collectAsState()
    val nav = rememberNavController()
    // a widget carrying its own station switches the app to it once data is up
    val pending = deepLink?.collectAsState()?.value
    androidx.compose.runtime.LaunchedEffect(pending) {
        if (pending != null) {
            vm.openLocationSlug(pending)
            deepLink.value = null
        }
    }
    // a widget tap lands on its own screen — tide table → Tables,
    // moon widget → Solunar, marine tiles → Forecast
    val pendingTab = deepLinkRoute?.collectAsState()?.value
    androidx.compose.runtime.LaunchedEffect(pendingTab) {
        if (pendingTab != null && pendingTab in TAB_ROUTES) {
            nav.navigate(pendingTab) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            deepLinkRoute.value = null
        }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    // places with no tide coverage hide the tide tabs entirely — a
    // loaded TideData with zero events is the single source of truth
    // (default true so the bar doesn't flicker during initial load)
    val hasTides = state.data?.hasTides ?: true
    androidx.compose.runtime.LaunchedEffect(hasTides, route) {
        if (!hasTides && route in TIDE_ROUTES) {
            nav.navigate("today") {
                popUpTo(nav.graph.findStartDestination().id)
                launchSingleTop = true
            }
        }
    }

    NiceTideTheme(theme = state.theme, appearance = state.appearance) {
        // signature gradient behind everything — derived from the active
        // preset, or generated from a custom background color
        val systemDark = isSystemInDarkTheme()
        val stops = gradientStops(state.theme, state.appearance, systemDark)
        // theme changes wash over the ocean rather than flashing — each stop
        // lerps to its target and the draw-phase read means zero recomposition
        val spec = motionSpec<Color>(tween(TideMotion.MORPH, easing = TideMotion.EaseOut))
        val g0 by animateColorAsState(stops[0], spec, label = "g0")
        val g1 by animateColorAsState(stops[1], spec, label = "g1")
        val g2 by animateColorAsState(stops[2], spec, label = "g2")

        // screen-level sun — only Today mounts it. Sits behind every other
        // layer (header pills, ocean window, nav) so the bloom can wash
        // down from the top-right corner instead of starting mid-screen
        // inside the clipped chart window. Report is repo-cached ~30 min.
        val skyReport by androidx.compose.runtime.produceState<
            com.nicetide.tides.data.WeatherReport?>(
            null, route, state.data?.locationSlug, state.data?.fetchedAt,
            state.motion) {
            val d = state.data
            value = if (route == "today" && state.motion == "full" &&
                d?.latitude != null && d?.longitude != null)
                vm.loadWeather(d.latitude!!, d.longitude!!) else null
        }

        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.verticalGradient(listOf(g0, g1, g2)))
        }) {
            if (route == "today") {
                state.data?.let { d ->
                    SkySunGlow(
                        scene = androidx.compose.runtime.remember(
                            skyReport, state.now) {
                            com.nicetide.tides.data.sceneWeather(
                                skyReport, state.now) },
                        daylight = com.nicetide.tides.data.daylightNow(
                            d.days, state.now,
                            Format.displayOffset(d, state.timeZone)),
                        modifier = Modifier.fillMaxSize())
                }
            }
            // transparent Surface sets LocalContentColor — without a Surface
            // ancestor, unstyled Text defaults to black on the dark gradient.
            // fontScale override applies the user's Text-size setting to every
            // `sp` consumer at once — Compose text and .sp.toPx() canvas text.
            CompositionLocalProvider(
                LocalDensity provides Density(
                    LocalDensity.current.density,
                    LocalDensity.current.fontScale * state.textScale),
                LocalMotionLevel provides state.motion,
            ) {
            Surface(color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                AppHeader(route, state, vm,
                    onOpenLocations = { nav.navigate("locations") { launchSingleTop = true } },
                    onOpenSettings = { nav.navigate("settings") { launchSingleTop = true } },
                    onBack = { nav.popBackStack() })

                // short viewports (phone landscape): the bottom bar can't fit —
                // it moves to a left rail inside the content row
                val compactHeight = LocalConfiguration.current.screenHeightDp < 500
                Row(Modifier.weight(1f)) {
                if (compactHeight && route in TAB_ROUTES) {
                    FloatingNav(route = route, hasTides = hasTides,
                        onNavigate = { dest ->
                            nav.navigate(dest) {
                                popUpTo(nav.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                        }, vertical = true)
                }
                Box(Modifier.weight(1f)) {
                    val ambient = motionEnabled()
                    // first run — push the picker before any tide UI so a
                    // new user lands on their own coast, not Peñasco
                    LaunchedEffect(Unit) {
                        if (!vm.locationPicked)
                            nav.navigate("locations") {
                                launchSingleTop = true }
                    }
                    NavHost(
                        nav,
                        startDestination = "today",
                        enterTransition = { navEnter(pop = false, ambient) },
                        exitTransition = { navExit(pop = false, ambient) },
                        popEnterTransition = { navEnter(pop = true, ambient) },
                        popExitTransition = { navExit(pop = true, ambient) },
                    ) {
                        composable("today") {
                            ScreenBody(state, vm) { d ->
                                TodayScreen(
                                    d, state.units, state.timeFormat,
                                    Format.displayOffset(d, state.timeZone), state.now,
                                    windUnit = state.windUnit,
                                    tempUnit = state.tempUnit,
                                    dateFormat = state.dateFormat,
                                    chartFill = state.chartFill,
                                    chartLabels = state.chartLabels,
                                    chartMarkers = state.chartMarkers,
                                    chartNowline = state.chartNowline,
                                    chartNight = state.chartNight,
                                    placeName = state.location.name,
                                    stale = state.error != null,
                                    onNightToggle = {
                                        vm.setChartNight(!state.chartNight) },
                                    onWeather = {
                                        nav.navigate("weather") {
                                            popUpTo(nav.graph.findStartDestination().id)
                                            launchSingleTop = true
                                        }
                                    },
                                    onSolunar = {
                                        nav.navigate("solunar") {
                                            popUpTo(nav.graph.findStartDestination().id)
                                            launchSingleTop = true
                                        }
                                    },
                                    onTables = {
                                        nav.navigate("tables") {
                                            popUpTo(nav.graph.findStartDestination().id)
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenLocations = {
                                        nav.navigate("locations") {
                                            launchSingleTop = true }
                                    },
                                    loadWeather = vm::loadWeather,
                                    loadNearestTide = { la, lo ->
                                        runCatching { vm.nearestLocation(la, lo) }
                                            .getOrNull() },
                                    onExploreTides = { loc -> vm.selectLocation(loc) })
                            }
                        }
                        composable("charts") {
                            ScreenBody(state, vm) { d ->
                                Column(Modifier.fillMaxSize()) {
                                    if (d.weather.isNotEmpty()) {
                                        // pull the strip's grab bar down to
                                        // grow the forecast cells — the
                                        // density scales, so text + icons +
                                        // padding all enlarge together
                                        var stripScale by androidx.compose.runtime
                                            .remember {
                                            androidx.compose.runtime
                                                .mutableFloatStateOf(1f) }
                                        WeatherStrip(
                                            data = d, units = state.units,
                                            windUnit = state.windUnit,
                                            tempUnit = state.tempUnit,
                                            timeFormat = state.timeFormat,
                                            offset = Format.displayOffset(d, state.timeZone),
                                            nowMillis = state.now,
                                            scale = stripScale)
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(14.dp)
                                                .semantics {
                                                    contentDescription =
                                                        "Drag down to enlarge the " +
                                                        "forecast cells; tap to toggle" }
                                                .clickable {
                                                    stripScale =
                                                        if (stripScale > 1.05f) 1f else 1.6f }
                                                .pointerInput(Unit) {
                                                    detectVerticalDragGestures { _, drag ->
                                                        stripScale = (stripScale +
                                                            drag / 340.dp.toPx())
                                                            .coerceIn(1f, 1.9f)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                Modifier
                                                    .width(44.dp).height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(MaterialTheme.colorScheme
                                                        .onSurface.copy(alpha = 0.22f)))
                                        }
                                    }
                                    // mode chips + a lanes toggle own one row —
                                    // the lane pickers expand under it instead
                                    // of stacking a second permanent row
                                    Row(Modifier.fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp,
                                            bottom = 4.dp),
                                        verticalAlignment =
                                            Alignment.CenterVertically) {
                                        ChartModeChips(
                                            mode = state.chartMode,
                                            onMode = vm::setChartMode,
                                            modifier = Modifier.weight(1f))
                                        val lanesMode = state.chartMode in
                                            setOf("auto", "curve", "range")
                                        if (lanesMode) {
                                            Spacer(Modifier.width(8.dp))
                                            val (lSrc, lScale) =
                                                rememberPressScale()
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (state.chartLanesOpen)
                                                    MaterialTheme.colorScheme
                                                        .primary.copy(alpha = 0.22f)
                                                else glassColor(),
                                                border = glassBorder(),
                                                onClick = {
                                                    vm.setChartLanesOpen(
                                                        !state.chartLanesOpen) },
                                                interactionSource = lSrc,
                                                modifier = Modifier
                                                    .height(46.dp)
                                                    .graphicsLayer {
                                                        scaleX = lScale.value
                                                        scaleY = lScale.value },
                                            ) {
                                                Icon(
                                                    Icons.Outlined.Tune,
                                                    contentDescription =
                                                        if (state.chartLanesOpen)
                                                            "Hide chart layers"
                                                        else "Show chart layers",
                                                    tint = if (state.chartLanesOpen)
                                                        MaterialTheme.colorScheme
                                                            .primary
                                                    else MaterialTheme.colorScheme
                                                        .onSurface.copy(
                                                            alpha = 0.65f),
                                                    modifier = Modifier
                                                        .padding(horizontal = 12.dp)
                                                        .size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                    // lanes only make sense against the
                                    // continuous-time modes (curve/range)
                                    val lanesMode = state.chartMode in
                                        setOf("auto", "curve", "range")
                                    if (lanesMode && state.chartLanesOpen) {
                                        androidx.compose.foundation.layout.FlowRow(
                                            Modifier.fillMaxWidth()
                                                .padding(start = 16.dp, end = 16.dp,
                                                    bottom = 2.dp),
                                            horizontalArrangement =
                                                Arrangement.spacedBy(6.dp,
                                                    Alignment.End),
                                            verticalArrangement =
                                                Arrangement.spacedBy(6.dp),
                                        ) {
                                            for ((id, lbl) in CHART_LANES) {
                                                // gauge overlay only exists
                                                // where a same-datum CO-OPS
                                                // series actually loaded
                                                if (id == "gauge" &&
                                                    state.observedSeries
                                                        .isEmpty()) continue
                                                LayerChip(lbl,
                                                    on = id in state.chartLanes,
                                                    onClick = {
                                                        vm.toggleLane(id) })
                                            }
                                        }
                                    }
                                    var laneWindow by androidx.compose.runtime
                                        .remember {
                                        androidx.compose.runtime.mutableStateOf(
                                            0L to 48L * 3600_000L) }
                                    var laneCursor by androidx.compose.runtime
                                        .remember {
                                        androidx.compose.runtime.mutableStateOf<
                                            Long?>(null) }
                                    val laneReport by androidx.compose.runtime
                                        .produceState<
                                            com.nicetide.tides.data.WeatherReport?>(
                                            null, d.locationSlug, d.fetchedAt,
                                            "temp" in state.chartLanes,
                                            "humidity" in state.chartLanes,
                                            state.motion == "full") {
                                        // lanes need it for temp/humidity;
                                        // motion=="full" wants it for the
                                        // ambient weather scene — the repo
                                        // caches the report 30 min either way
                                        if (("temp" in state.chartLanes ||
                                            "humidity" in state.chartLanes ||
                                            state.motion == "full") &&
                                            d.latitude != null &&
                                            d.longitude != null) {
                                            value = vm.loadWeather(
                                                d.latitude!!, d.longitude!!)
                                        }
                                    }
                                    // the chart takes everything that's left
                                    Box(Modifier.fillMaxWidth().weight(1f)) {
                                        androidx.compose.animation.Crossfade(
                                            state.chartMode,
                                            animationSpec = motionSpec(
                                                tween(TideMotion.MORPH)),
                                            label = "chartCross",
                                        ) { mode ->
                                            when (mode) {
                                                "year" -> {
                                                    val year by androidx.compose.runtime
                                                        .produceState<YearSeries?>(
                                                        null, d.locationSlug,
                                                        d.fetchedAt) {
                                                        value = vm.loadYearSeries(d)
                                                    }
                                                    YearTideChart(
                                                        data = d, series = year,
                                                        units = state.units,
                                                        nowMillis = state.now,
                                                        modifier =
                                                            Modifier.fillMaxSize())
                                                }
                                                "grid" -> TideGrid(
                                                    data = d,
                                                    units = state.units,
                                                    timeFormat = state.timeFormat,
                                                    nowMillis = state.now,
                                                    modifier =
                                                        Modifier.fillMaxSize())
                                                else -> TideChart(
                                                    data = d, units = state.units,
                                                    timeFormat = state.timeFormat,
                                                    timeZone = state.timeZone,
                                                    showSunMoon = state.showSunMoon,
                                                    nowMillis = state.now,
                                                    chartMode = mode,
                                                    showGrid = state.chartGrid,
                                                    labelDensity = state.chartLabels,
                                                    fillScale = state.chartFill,
                                                    showMarkers = state.chartMarkers,
                                                    showNowLine = state.chartNowline,
                                                    showNight = state.chartNight,
                                                    onWindow = { s, l ->
                                                        laneWindow = s to l },
                                                    onCursor = { c ->
                                                        laneCursor = c },
                                                    modifier = Modifier.fillMaxSize())
                                            }
                                        }
                                    }
                                    if (lanesMode) ChartLanes(
                                        lanes = state.chartLanes,
                                        data = d,
                                        report = laneReport,
                                        observed = state.observedSeries,
                                        wStart = laneWindow.first,
                                        wLen = laneWindow.second,
                                        offset = Format.displayOffset(
                                            d, state.timeZone),
                                        cursorMillis = laneCursor,
                                        nowMillis = state.now,
                                        units = state.units,
                                        windUnit = state.windUnit,
                                        tempUnit = state.tempUnit,
                                        timeFormat = state.timeFormat,
                                        modifier = Modifier.padding(
                                            bottom = 4.dp))
                                }
                            }
                        }
                        composable("weather") {
                            ScreenBody(state, vm) { d ->
                                WeatherScreen(
                                    data = d, units = state.units,
                                    windUnit = state.windUnit,
                                    tempUnit = state.tempUnit,
                                    distUnit = state.distUnit,
                                    pressureUnit = state.pressureUnit,
                                    timeFormat = state.timeFormat,
                                    offset = Format.displayOffset(d, state.timeZone),
                                    loadWeather = vm::loadWeather,
                                    tileLoader = vm::loadTile,
                                    loadRadarPath = vm::loadRadarPath,
                                    loadStorms = vm::loadStorms,
                                    loadStormTrack = vm::loadStormTrack,
                                    dateFormat = state.dateFormat)
                            }
                        }
                        composable("wonder") {
                            ScreenBody(state, vm) { d ->
                                WonderMapScreen(
                                    data = d, units = state.units,
                                    windUnit = state.windUnit,
                                    tempUnit = state.tempUnit,
                                    distUnit = state.distUnit,
                                    pressureUnit = state.pressureUnit,
                                    metric = state.liveMapMetric,
                                    onMetric = vm::setLiveMapMetric,
                                    timeFormat = state.timeFormat,
                                    offset = Format.displayOffset(d, state.timeZone),
                                    loadStations = vm::loadPwsStations,
                                    loadObs = vm::loadPwsObs,
                                    loadHistory = vm::loadPwsHistory,
                                    loadDayHistory = vm::loadPwsDay,
                                    loadDailyRange = vm::loadPwsDailyRange,
                                    tileLoader = vm::loadTile,
                                    loadWeather = vm::loadWeather,
                                    loadRadarPath = vm::loadRadarPath,
                                    loadQuakes = vm::loadQuakes)
                            }
                        }
                        composable("tables") {
                            ScreenBody(state, vm) { d ->
                                TablesScreen(
                                    d, state.units, state.timeFormat,
                                    Format.displayOffset(d, state.timeZone), state.now,
                                    windUnit = state.windUnit,
                                    dateFormat = state.dateFormat,
                                    chartFill = state.chartFill,
                                    chartLabels = state.chartLabels,
                                    chartMarkers = state.chartMarkers,
                                    chartNowline = state.chartNowline,
                                    loadYear = vm::loadYearSeries,
                                    loadPast = vm::loadPastDays,
                                    loadCurrents = vm::loadCurrents,
                                    onAddAlertRule = { t, th ->
                                        vm.addAlertRule(t, th)
                                        if (!state.alertsEnabled)
                                            vm.setAlertsEnabled(true)
                                    })
                            }
                        }
                        composable("solunar") {
                            ScreenBody(state, vm) { d ->
                                SolunarScreen(
                                    d, state.timeFormat,
                                    Format.displayOffset(d, state.timeZone),
                                    state.now,
                                    loadLaunches = vm::loadLaunches,
                                    loadSpaceWeather = vm::loadSpaceWeather)
                            }
                        }
                        composable("locations") {
                            LocationsScreen(
                                vm = vm,
                                selectedSlug = state.location.slug,
                                tileLoader = vm::loadTile,
                                startLat = state.data?.latitude,
                                startLon = state.data?.longitude,
                                onPicked = {
                                    nav.navigate("today") { popUpTo("today") { inclusive = true } }
                                },
                            )
                        }
                        composable("widgets") { WidgetsScreen() }
                        composable("settings") {
                            SettingsScreen(
                                vm, state,
                                onOpenWidgets = {
                                    nav.navigate("widgets") { launchSingleTop = true }
                                })
                        }
                    }
                }
                }

                if (!compactHeight && route in TAB_ROUTES) {
                    Box(Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center) {
                    FloatingNav(route = route, hasTides = hasTides,
                        onNavigate = { dest ->
                            nav.navigate(dest) {
                                popUpTo(nav.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                        })
                    }
                }
            }
            }
            }
        }
    }
}

/**
 * Compact header — glass circle buttons flank a centered location pill on the
 * four tab routes; pushed routes get back + title instead.
 */
@Composable
private fun AppHeader(
    route: String?,
    state: TideViewModel.UiState,
    vm: TideViewModel,
    onOpenLocations: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (route in TAB_ROUTES || route == null) {
            GlassIconButton(Icons.Outlined.Refresh, "Refresh",
                onClick = { vm.refresh(force = true) },
                spinning = state.refreshing)
            Spacer(Modifier.width(10.dp))
            val stale = state.data != null && state.error != null
            LocationPill(
                title = state.location.name,
                subtitle = state.data?.let { d ->
                    val region = d.locationName.substringAfter(",", "").trim()
                    listOfNotNull(
                        // station-local time first — when the pill truncates
                        // it must eat the tail, not the middle of the clock
                        Format.time(System.currentTimeMillis(),
                            Format.displayOffset(d, state.timeZone),
                            state.timeFormat),
                        region.takeIf { it.isNotEmpty() },
                        Format.provenance(d, stale, state.location.name)
                            .takeIf { it.isNotEmpty() },
                    ).joinToString(" · ")
                } ?: "Loading…",
                onClick = onOpenLocations,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            val ctx = LocalContext.current
            val shareScope = rememberCoroutineScope()
            state.data?.let { d ->
                GlassIconButton(Icons.Outlined.Share, "Share tide card",
                    onClick = {
                        shareScope.launch {
                            runCatching {
                                val intent = ShareCard.shareIntent(
                                    ctx, d, state.units, state.timeFormat,
                                    Format.displayOffset(d, state.timeZone))
                                ctx.startActivity(Intent.createChooser(
                                    intent, "Share tide card"))
                            }
                        }
                    })
                Spacer(Modifier.width(10.dp))
            }
            GlassIconButton(Icons.Outlined.Settings, "Settings", onClick = onOpenSettings)
        } else {
            GlassIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(14.dp))
            Text(
                when (route) {
                    "settings" -> "Settings"
                    "widgets" -> "Widgets"
                    "locations" -> "Places"
                    else -> ""
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Shared route body: pull-to-refresh + stale banner + loading/error state. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScreenBody(
    state: TideViewModel.UiState,
    vm: TideViewModel,
    content: @Composable (TideData) -> Unit,
) {
    val data = state.data
    val prState = androidx.compose.material3.pulltorefresh
        .rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = { vm.refresh(true) },
        state = prState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            // the house indicator: a travelling waterline in a glass pill,
            // surfacing as the pull deepens — not M3's stock spinner.
            // Suppressed while data==null (the centered loader owns the
            // initial-load state) and while refreshing (the frost veil
            // owns it) — two indicators read as a bug.
            val a = if (data == null || state.refreshing) 0f
                else prState.distanceFraction.coerceIn(0f, 1f)
            if (a > 0f) {
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .graphicsLayer {
                            alpha = a
                            val s = 0.7f + 0.3f * a
                            scaleX = s; scaleY = s
                        },
                ) {
                    Surface(
                        shape = RoundedCornerShape(TideRadius.Pill),
                        color = glassColor(),
                        border = glassBorder(),
                    ) {
                        WaterlineLoader(Modifier.padding(4.dp))
                    }
                }
            }
        },
    ) {
        // refresh veil — while a reload is in flight the page frosts over
        // (real backdrop blur on API 31+, theme-tint scrim everywhere) and
        // a centered glass card owns the "working" state
        val scrimmed = data != null && state.refreshing
        val scrimAlpha by animateFloatAsState(
            if (scrimmed) 1f else 0f,
            motionSpec(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut)),
            label = "refreshVeil")
        val blurRadius by animateDpAsState(
            if (scrimmed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                24.dp else 0.dp,
            motionSpec(tween(TideMotion.MORPH, easing = TideMotion.EaseOut)),
            label = "refreshBlur")
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        Modifier.blur(blurRadius) else Modifier),
            ) {
                StaleBanner(state, onRetry = { vm.refresh(true) })
                // Debounced loader: a warm-cache open lands content with zero
                // spinner flash — the loader only earns the screen after ~350ms.
                // Once visible it holds ≥1.4s so a status line actually reads
                // instead of vanishing mid-quip. Errors show immediately.
                var loaderUp by remember { mutableStateOf(false) }
                var loaderShownAt by remember { mutableLongStateOf(0L) }
                androidx.compose.runtime.LaunchedEffect(data == null) {
                    if (data == null) {
                        kotlinx.coroutines.delay(350)
                        loaderShownAt = System.currentTimeMillis()
                        loaderUp = true
                    } else if (loaderUp) {
                        val hold = 1400L -
                            (System.currentTimeMillis() - loaderShownAt)
                        if (hold > 0) kotlinx.coroutines.delay(hold)
                        loaderUp = false
                    }
                }
                if (data != null && !loaderUp) {
                    Box(Modifier.weight(1f)) { content(data) }
                } else if (loaderUp || state.error != null) {
                    LoadingOrError(state, onRetry = { vm.refresh(true) })
                } else {
                    Spacer(Modifier.weight(1f))   // debounce window — blank
                }
            }
            if (scrimAlpha > 0f) RefreshVeil(scrimAlpha)
        }
    }
}

/**
 * Frosted refresh veil — a theme-tinted scrim over the blurred page with the
 * house waterline loader in a glass card at center. iOS-style refresh
 * feedback in NiceTide's own material: the scrim is the theme's surface
 * color so the frost reads as the same water the app already lives in,
 * heavier toward the top where the eye lands first.
 */
@Composable
private fun RefreshVeil(alpha: Float) {
    val surface = MaterialTheme.colorScheme.surface
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            // swallow every touch — stale content must not be poked
            // mid-refresh; the header above stays live and keeps spinning
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            .background(
                Brush.verticalGradient(listOf(
                    surface.copy(alpha = 0.74f),
                    surface.copy(alpha = 0.56f),
                ))
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = surface.copy(alpha = 0.94f),
            border = glassBorder(),
            modifier = Modifier.graphicsLayer {
                val s = 0.9f + 0.1f * alpha
                scaleX = s; scaleY = s
            },
        ) {
            Column(
                Modifier.padding(horizontal = 30.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                WaterlineLoader()
                Spacer(Modifier.height(10.dp))
                // same rotating quips as the cold-start loader — the joke
                // pool is the app's voice; constrain the width so long
                // lines wrap inside the card instead of stretching it
                Box(Modifier.widthIn(max = 340.dp)) { LoadingQuip() }
            }
        }
    }
}

/**
 * Thin warning strip shown when cached data is being served because the last
 * refresh failed. Tapping retries the fetch.
 */
@Composable
private fun StaleBanner(state: TideViewModel.UiState, onRetry: () -> Unit) {
    val data = state.data
    val error = state.error
    androidx.compose.animation.AnimatedVisibility(
        visible = data != null && error != null,
        enter = androidx.compose.animation.expandVertically(
            motionSpec(tween(TideMotion.SETTLE, easing = TideMotion.EaseOut))) +
            androidx.compose.animation.fadeIn(motionSpec(tween(TideMotion.SETTLE))),
        exit = androidx.compose.animation.shrinkVertically(
            motionSpec(tween(TideMotion.SNAPPY))) +
            androidx.compose.animation.fadeOut(motionSpec(tween(TideMotion.SNAPPY))),
    ) {
        Surface(color = Color(TideTokens.WARNING).copy(alpha = 0.14f)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = Color(TideTokens.WARNING),
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "$error — showing data from ${Format.relTime(data!!.fetchedAt)}. Tap to retry",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Rotating quips under the waterline loader — "Reading the water…" leads
 *  the pool. The joke order is shuffled once per day (stable flavor within
 *  a day, reshuffled tomorrow) and each load starts at a random index, so
 *  fast loads still show variety instead of replaying the head entry. */
private val LOADING_LINES = listOf(
    "Reading the water…",
    "Negotiating with Neptune…",
    "Asking the seagulls for insider information…",
    "Calculating how wet you're about to get…",
    "Consulting the ancient scrolls of splash…",
    "Asking the fish what the hell is going on…",
    "Convincing the tide to sync with reality…",
    "Untangling the ocean's spaghetti code…",
    "Checking whether the Moon is up to something…",
    "Running highly questionable ocean science…",
    "Making sure the beach is still where we left it…",
    "Interrogating the fish…",
    "Checking the Moon's alibi…",
    "Calculating your chances of getting soaked…",
    "Bribing the tide to cooperate…",
    "Asking Poseidon to refresh the forecast…",
    "Downloading the ocean…",
    "Teaching the waves to behave…",
    "Checking if Mercury is messing with the tides…",
    "Measuring the ocean's emotional support needs…",
    "Waiting for the clouds to spill the tea…",
    "Consulting our highly unqualified marine biologists…",
    "Checking if the wind woke up angry…",
    "Making waves in the data department…",
    "Convincing the clouds to stop being so dramatic…",
    "Counting waves because sheep are on vacation…",
    "Asking the Moon to stop pulling everything…",
    "Looking for the fine print on Mother Nature's terms and conditions…",
    "Calculating the exact moment your flip-flops become boats…",
    "Cross-referencing the forecast with absolutely no chill…",
    "Asking Poseidon if this is a good time to talk…",
    "The ocean has been placed on hold. Your estimated wait time is 3–5 business days…",
    "Downloading 326 million trillion gallons of attitude…",
    "Trying to get a straight answer out of the wind…",
    "Checking if the tide is high or just emotionally unavailable…",
    "Teaching our weather model the difference between a breeze and a personal attack…",
    "The Moon is pulling strings again. Typical…",
    "Looking for the ocean's user manual. Apparently, it got wet…",
    "Calculating whether that cloud looks threatening or just fat…",
    "Asking a pelican to stop sitting on the weather station…",
    "Our tide predictor is having an existential crisis…",
    "Running background checks on suspicious clouds…",
    "Attempting to subpoena the Gulf of California…",
    "Checking if the wind is sponsored by a leaf blower…",
    "The waves are arguing over who gets to be dramatic…",
    "Translating dolphin gossip into useful data…",
    "Calculating the ocean's current level of nonsense…",
    "Looking for a responsible adult at the National Weather Service…",
    "The forecast says maybe. We hate maybe…",
    "Checking if the sea is being salty again…",
    "Our barometer just sighed dramatically…",
    "Trying to figure out why the wind has beef with your umbrella…",
    "Detecting 100% chance of the ocean doing whatever it wants…",
    "Asking the clouds to take this seriously for five minutes…",
    "The tide chart is buffering. The tide itself refuses to cooperate…",
    "Calculating how far your beach chair will travel without permission…",
    "Investigating reports of suspiciously wet water…",
    "Running diagnostics on the giant puddle…",
    "Checking whether the sea breeze has a valid driver's license…",
    "Aligning the planets, bribing the crabs, and refreshing the API…",
    "Asking the ocean to stop freelancing and follow the schedule…",
    "The crabs have unionized. Negotiating access to the tide data…",
    "Checking if the wind is being controlled by a guy with a leaf blower…",
    "Downloading the ocean one suspicious splash at a time…",
    "Mother Nature has left us on read…",
    "Trying to determine why the water is doing water things…",
    "Our forecast is currently arguing with a wet sock…",
    "Calling customer support for the Pacific. Estimated wait: 4 billion years…",
    "The tide is acting weird. Have you tried turning the Moon off and on again?",
    "Asking a shrimp to explain atmospheric pressure…",
    "Checking if the clouds are gathering for a staff meeting or a thunderstorm…",
    "The ocean has entered its villain era…",
    "Calculating whether that wave is coming to say hello or end your whole career…",
    "Our weather intern is outside licking the wind…",
    "Waiting for the atmosphere to finish its software update…",
    "The Moon said, \"Trust me, bro.\" We're verifying…",
    "Cross-checking the forecast with a very suspicious seagull…",
    "Trying to calculate the tide without making the ocean feel judged…",
    "The wind has submitted another strongly worded complaint…",
    "Please remain calm. The water is doing a thing…",
    "Checking if the Gulf is full of water or just commitment issues…",
    "Our algorithms are currently wet and confused…",
    "Asking the horizon for a second opinion…",
    "Forecasting chaos with unnecessarily expensive mathematics…",
    "The clouds are buffering in 144p…",
    "Looking for the off switch on this giant bathtub…",
    "The tide is late. Again. Absolutely no accountability…",
    "Calculating the precise moment your plans become maritime incidents…",
    "Our data buoy is floating around pretending to be productive…",
    "Consulting the ancient prophecy of \"It's probably windy\"…",
)

/** Joke pool for the loader — each rotation draws a fresh random line. */

@Composable
private fun LoadingOrError(state: TideViewModel.UiState, onRetry: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // error UI only owns the screen when there's no data to show — a
        // stale-serve error during the loader's hold window shouldn't flash
        // the retry panel over a state that's about to become content
        if (state.error != null && state.data == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Outlined.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(10.dp))
                Text("Couldn't load tides", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(state.error, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onRetry != null) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(14.dp),
                        onClick = onRetry,
                    ) {
                        Text("Retry",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
                    }
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                WaterlineLoader()
                Spacer(Modifier.height(10.dp))
                LoadingQuip()
            }
        }
    }
}

/** Rotating quips under the waterline loader — shared by the cold-start
 *  loader and the refresh veil. Every rotation picks a fresh random line
 *  (not a fixed shuffle walked in order), rerolling an immediate repeat;
 *  reduced motion gets one random line instead of the crossfade rotation. */
@Composable
private fun LoadingQuip() {
    val ambient = motionEnabled()
    var lineIdx by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableIntStateOf(
            LOADING_LINES.indices.random()) }
    androidx.compose.runtime.LaunchedEffect(ambient) {
        while (ambient) {
            kotlinx.coroutines.delay(3000)
            var next = LOADING_LINES.indices.random()
            while (next == lineIdx)
                next = LOADING_LINES.indices.random()
            lineIdx = next
        }
    }
    val line = LOADING_LINES[lineIdx]
    if (ambient) {
        AnimatedContent(
            targetState = line,
            transitionSpec = {
                (slideInVertically(tween(TideMotion.SNAPPY)) { it / 3 } +
                    fadeIn(tween(TideMotion.SNAPPY)))
                .togetherWith(
                    slideOutVertically(tween(TideMotion.SNAPPY)) { -it / 3 } +
                        fadeOut(tween(TideMotion.SNAPPY)))
            },
            label = "loadingLine",
        ) { txt ->
            Text(txt,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 40.dp))
        }
    } else {
        Text(line,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 40.dp))
    }
}

/** Small glass segmented control on the chart — Curve / Range / Year, with
 *  the same spring-animated selection pill as settings. */
@Composable
private fun ChartModeChips(
    mode: String,
    onMode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    SegControl(
        options = listOf("curve" to "Curve", "range" to "Range",
            "grid" to "Grid", "year" to "Year"),
        selected = if (mode == "auto") "curve" else mode,
        onSelect = onMode,
        modifier = modifier.width(304.dp),
    )
}

/**
 * Floating glass pill nav — four destinations over the gradient, active tab
 * gets an accent capsule that slides between positions.
 */
@Composable
private fun FloatingNav(route: String?, hasTides: Boolean,
    onNavigate: (String) -> Unit, vertical: Boolean = false) {
    data class Dest(val route: String, val label: String, val icon: ImageVector)
    val dests = listOf(
        Dest("today", "Today", Icons.Outlined.Waves),
        Dest("charts", "Charts", Icons.AutoMirrored.Outlined.ShowChart),
        Dest("weather", "Forecast", Icons.Outlined.Cloud),
        Dest("wonder", "Live", Icons.Outlined.Radar),
        Dest("tables", "Tables", Icons.Outlined.CalendarMonth),
        Dest("solunar", "Solunar", Icons.Outlined.NightsStay),
    ).filter { hasTides || it.route !in TIDE_ROUTES }
    val selectedIndex = dests.indexOfFirst { it.route == route }
        .takeIf { it >= 0 } ?: 0
    // finger-scrub across the bar: haptic tick + icon pop per button crossed,
    // capsule chases the finger, release commits the navigation
    val haptics = LocalHapticFeedback.current
    var hoverIndex by remember { mutableIntStateOf(-1) }
    val animIndex by animateFloatAsState(
        (if (hoverIndex >= 0) hoverIndex else selectedIndex).toFloat(),
        motionSpec(spring(dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow)),
        label = "navIndicator",
    )
    if (vertical) {
        // portrait-height is the scarce resource in landscape — the bar moves
        // to a left rail so the content column keeps the full pane height
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            shape = RoundedCornerShape(28.dp),
            border = glassBorder(),
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = 8.dp, top = 10.dp, bottom = 10.dp)
                .width(64.dp),
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier.fillMaxSize()) {
                val itemH = maxHeight / dests.size
                Box(
                    Modifier
                        .offset { IntOffset(0, (itemH.toPx() * animIndex).toInt()) }
                        .fillMaxWidth()
                        .height(itemH)
                        .padding(horizontal = 5.dp, vertical = 4.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            RoundedCornerShape(22.dp),
                        )
                )
                Column(
                    Modifier.fillMaxSize().pointerInput(dests.map { it.route }) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (hoverIndex >= 0)
                                    onNavigate(dests[hoverIndex].route)
                                hoverIndex = -1
                            },
                            onDragCancel = { hoverIndex = -1 },
                        ) { change, _ ->
                            val i = (change.position.y /
                                (size.height.toFloat() / dests.size))
                                .toInt().coerceIn(0, dests.size - 1)
                            if (i != hoverIndex) {
                                hoverIndex = i
                                haptics.performHapticFeedback(
                                    HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }) {
                    for ((idx, d) in dests.withIndex()) {
                        val selected = route == d.route ||
                            (route == null && d.route == "today")
                        val tint by animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            motionSpec(spring()),
                            label = "navTint",
                        )
                        val hoverAmt by animateFloatAsState(
                            if (idx == hoverIndex) 1f else 0f,
                            motionSpec(spring()), label = "navHover")
                        val (itemSrc, itemScale) = rememberPressScale()
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = itemScale.value
                                    scaleY = itemScale.value }
                                .clickable(itemSrc,
                                    androidx.compose.foundation
                                        .LocalIndication.current) {
                                    onNavigate(d.route) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(d.icon, contentDescription = null,
                                tint = androidx.compose.ui.graphics.lerp(
                                    tint, MaterialTheme.colorScheme.primary,
                                    hoverAmt),
                                modifier = Modifier.size(20.dp).graphicsLayer {
                                    scaleX = 1f + 0.35f * hoverAmt
                                    scaleY = scaleX })
                            Spacer(Modifier.height(2.dp))
                            val labelStyle = MaterialTheme.typography.labelSmall
                                .let {
                                    val fs = LocalDensity.current.fontScale
                                    it.copy(fontSize = it.fontSize *
                                        (minOf(fs, 1.15f) / fs))
                                }
                            Text(
                                d.label,
                                style = labelStyle,
                                color = tint,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style
                                    .TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        return
    }
    Surface(
        // scheme-derived glass: the bar follows the active palette rather
        // than a fixed navy — 90% opaque keeps it floating on the gradient
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(28.dp),
        border = glassBorder(),
        modifier = Modifier
            .widthIn(max = NAV_MAX_W)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxWidth().height(56.dp),
        ) {
            val itemW = maxWidth / dests.size
            // sliding accent capsule behind the active tab
            Box(
                Modifier
                    .offset { IntOffset((itemW.toPx() * animIndex).toInt(), 0) }
                    .width(itemW)
                    .height(56.dp)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        RoundedCornerShape(22.dp),
                    )
            )
            Row(
                Modifier.fillMaxSize().pointerInput(dests.map { it.route }) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (hoverIndex >= 0)
                                onNavigate(dests[hoverIndex].route)
                            hoverIndex = -1
                        },
                        onDragCancel = { hoverIndex = -1 },
                    ) { change, _ ->
                        val i = (change.position.x /
                            (size.width.toFloat() / dests.size))
                            .toInt().coerceIn(0, dests.size - 1)
                        if (i != hoverIndex) {
                            hoverIndex = i
                            haptics.performHapticFeedback(
                                HapticFeedbackType.TextHandleMove)
                        }
                    }
                }) {
                for ((idx, d) in dests.withIndex()) {
                    val selected = route == d.route || (route == null && d.route == "today")
                    val tint by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        motionSpec(spring()),
                        label = "navTint",
                    )
                    val hoverAmt by animateFloatAsState(
                        if (idx == hoverIndex) 1f else 0f,
                        motionSpec(spring()), label = "navHover")
                    val (itemSrc, itemScale) = rememberPressScale()
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = itemScale.value; scaleY = itemScale.value }
                            .clickable(itemSrc,
                                androidx.compose.foundation.LocalIndication.current) {
                                onNavigate(d.route) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(d.icon, contentDescription = null,
                            tint = androidx.compose.ui.graphics.lerp(
                                tint, MaterialTheme.colorScheme.primary,
                                hoverAmt),
                            modifier = Modifier.size(20.dp).graphicsLayer {
                                scaleX = 1f + 0.35f * hoverAmt
                                scaleY = scaleX
                                translationY = -2.5.dp.toPx() * hoverAmt })
                        Spacer(Modifier.height(2.dp))
                        // six labels share ~64dp each — they can't honor the
                        // full font scale without truncating, so growth is
                        // capped at +15%; TalkBack still reads the label
                        val labelStyle = MaterialTheme.typography.labelSmall.let {
                            val fs = LocalDensity.current.fontScale
                            it.copy(fontSize = it.fontSize *
                                (minOf(fs, 1.15f) / fs))
                        }
                        Text(
                            d.label,
                            style = labelStyle,
                            color = tint,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style
                                .TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

