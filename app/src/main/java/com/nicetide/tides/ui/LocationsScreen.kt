package com.nicetide.tides.ui

import android.Manifest
import android.annotation.SuppressLint
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nicetide.tides.data.MapTiles
import com.nicetide.tides.data.NoaaCoOps
import com.nicetide.tides.data.PlaceSuggestion
import com.nicetide.tides.data.TideLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor

/**
 * Location picker. Typing debounces into the site's autocomplete feed and
 * shows tappable matches; the pin button locates via GPS → nearest station
 * (falling back to a draggable map pin when location is unavailable); below,
 * a browse tree: continent → country → locations.
 */
@Composable
fun LocationsScreen(
    vm: TideViewModel,
    selectedSlug: String,
    onPicked: () -> Unit,
    tileLoader: suspend (String, String) -> ImageBitmap?,
    startLat: Double? = null,
    startLon: Double? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ui by vm.state.collectAsState()
    var countries by remember {
        mutableStateOf<List<com.nicetide.tides.data.CountryEntry>?>(null) }
    var continent by remember { mutableStateOf<String?>(null) }
    var countryPath by remember { mutableStateOf<String?>(null) }
    var countryName by remember { mutableStateOf("") }
    var locations by remember { mutableStateOf<List<TideLocation>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var suggestions by remember {
        mutableStateOf<List<PlaceSuggestion>?>(null) }
    var suggesting by remember { mutableStateOf(false) }
    var pinMap by remember { mutableStateOf(false) }
    var atlasOpen by remember { mutableStateOf(false) }
    // saved places + which of them have a cached series (harmonic
    // synthesis keeps their tides alive without a network)
    val savedPlaces = ui.recents.filter { it.slug in ui.favorites } +
        ui.recents.filter { it.slug !in ui.favorites }
    val offlineSlugs by produceState<Set<String>>(emptySet(), savedPlaces) {
        value = withContext(Dispatchers.IO) {
            savedPlaces.filter { vm.hasOfflineData(it.slug) }
                .map { it.slug }.toSet()
        }
    }
    var pendingMatch by remember { mutableStateOf<com.nicetide.tides.data.TideLocation?>(null) }
    // geocoded offer when the tide catalog can't match — a real place with
    // weather + astronomy but no tide coverage
    var pendingGeo by remember { mutableStateOf<com.nicetide.tides.data.TideLocation?>(null) }

    fun doSearch() {
        if (query.isBlank() || searching) return
        searching = true
        error = null
        scope.launch {
            runCatching { vm.searchLocation(query.trim()) }
                .onSuccess { loc ->
                    // the site's catch fuzzily resolves near-misses —
                    // "phoenix" lands on Canton Island 8,000 km away — so
                    // auto-select only when the resolved name clearly starts
                    // with the query; otherwise show it for confirmation
                    val q0 = query.trim()
                        .split(Regex("[\\s,]+")).first().lowercase()
                    if (q0.isBlank() || loc.name.lowercase().startsWith(q0))
                        { vm.selectLocation(loc); onPicked() }
                    else {
                        pendingMatch = loc
                        // the fuzzy hit may be unrelated — offer the real
                        // place as a no-tide location alongside it
                        pendingGeo = runCatching {
                            vm.geocodePlace(query.trim()) }.getOrNull()
                    }
                }
                .onFailure {
                    // no tide location at all — geocode the place itself so
                    // it can still load weather + astronomy
                    val geo = runCatching {
                        vm.geocodePlace(query.trim()) }.getOrNull()
                    if (geo != null) pendingGeo = geo
                    else error = it.message ?: "Search failed"
                }
            searching = false
        }
    }

    /** Resolve a picked place through the site search → select it. */
    fun pickSuggestion(s: PlaceSuggestion) {
        if (searching) return
        searching = true
        error = null
        scope.launch {
            runCatching { vm.searchLocation(s.name) }
                .onSuccess { loc ->
                    // suggestion names usually resolve exactly, but catch can
                    // still fuzzy-redirect — same guard as doSearch
                    val q0 = s.name.split(Regex("[\\s,]+"))
                        .first().lowercase()
                    if (q0.isBlank() || loc.name.lowercase().startsWith(q0))
                        { vm.selectLocation(loc); onPicked() }
                    else pendingMatch = loc
                }
                .onFailure { error = it.message ?: "Search failed" }
            searching = false
        }
    }

    /** Coords → nearest real station via /locations/nearest. */
    fun pickNearest(lat: Double, lon: Double) {
        if (locating) return
        locating = true
        error = null
        scope.launch {
            runCatching { vm.nearestLocation(lat, lon) }
                .onSuccess { vm.selectLocation(it); onPicked() }
                .onFailure {
                    error = "Couldn't reach the station index — drop the " +
                        "pin on the map instead"
                    pinMap = true
                }
            locating = false
        }
    }

    /** GPS fix → [pickNearest]; any failure opens the map-pin dialog. */
    @SuppressLint("MissingPermission") // permission checked by the launcher
    fun locate() {
        locating = true
        val lm = context.getSystemService(LocationManager::class.java)
        if (lm == null) { locating = false; pinMap = true; return }
        val last = lm.getProviders(true).firstNotNullOfOrNull {
            runCatching { lm.getLastKnownLocation(it) }.getOrNull()
        }
        if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000L) {
            locating = false
            pickNearest(last.latitude, last.longitude)
            return
        }
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) { locating = false; pinMap = true; return }
        runCatching {
            lm.getCurrentLocation(provider, CancellationSignal(),
                { it.run() }) { loc ->
                locating = false
                if (loc != null) pickNearest(loc.latitude, loc.longitude)
                else pinMap = true
            }
        }.onFailure { locating = false; pinMap = true }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) locate()
        else pinMap = true
    }

    // type → debounce → site autocomplete
    LaunchedEffect(query) {
        if (query.trim().length < 2) { suggestions = null; suggesting = false }
        else {
            suggesting = true
            delay(400)
            suggestions = vm.searchSuggestions(query.trim())
            suggesting = false
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        runCatching { vm.loadCountries() }
            .onSuccess { countries = it }
            .onFailure { error = it.message }
        loading = false
    }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!vm.locationPicked) {
            // first-run prompt — the current data is Peñasco by default
            // until the user claims a coast; honest about the stand-in
            GlassCard(Modifier.fillMaxWidth().widthIn(max = CONTENT_MAX_W)
                .padding(top = 8.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Pick your coast",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Showing Puerto Peñasco for now — search, use " +
                            "your location, or browse the atlas to set a " +
                            "home station.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it; pendingMatch = null; pendingGeo = null },
            label = { Text("Search locations") },
            placeholder = { Text("City, port, or station") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                when {
                    suggesting || locating -> CircularProgressIndicator(
                        Modifier.size(26.dp).padding(2.dp), strokeWidth = 2.dp)
                    else -> IconButton(onClick = {
                        permissionLauncher.launch(arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION))
                    }) {
                        Icon(Icons.Outlined.MyLocation,
                            "Use my location",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { doSearch() }),
            modifier = Modifier.widthIn(max = CONTENT_MAX_W)
                .fillMaxWidth().padding(vertical = 8.dp)
        )

        // Station Atlas — browse every NOAA prediction station on a map
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(max = CONTENT_MAX_W)
                .fillMaxWidth().padding(bottom = 8.dp)
                .clickable { atlasOpen = true },
        ) {
            ListItem(
                headlineContent = { Text("Station atlas") },
                supportingContent = {
                    Text("Browse ~3,500 NOAA tide stations on a map",
                        style = MaterialTheme.typography.bodySmall)
                },
                leadingContent = { Icon(Icons.Outlined.Map, null) },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent),
            )
        }

        if (loading) {
            Box(Modifier.widthIn(max = CONTENT_MAX_W).fillMaxWidth()
                .padding(24.dp),
                contentAlignment = Alignment.Center) {
                WaterlineLoader()
            }
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(8.dp))
        }

        LazyColumn(Modifier.widthIn(max = CONTENT_MAX_W).fillMaxSize()) {
            // catch resolved to a different place — confirm before selecting
            pendingMatch?.let { loc ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        ListItem(
                            headlineContent = {
                                Text("No exact match — use " +
                                    loc.slug.replace('-', ' ') + "?")
                            },
                            supportingContent = {
                                Text("Tapped search resolved to this station",
                                    style = MaterialTheme.typography.bodySmall)
                            },
                            leadingContent = { Icon(Icons.Outlined.Place, null) },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                pendingMatch = null
                                vm.selectLocation(loc); onPicked()
                            }
                        )
                    }
                }
            }
            // no tide coverage at this place — still loadable: weather,
            // astronomy, forecast and live stations, tide surfaces hidden
            pendingGeo?.let { loc ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        ListItem(
                            headlineContent = {
                                Text("Add " + loc.name +
                                    " — no tide coverage")
                            },
                            supportingContent = {
                                Text("Weather, astronomy & forecasts only — " +
                                    "tide features hidden",
                                    style = MaterialTheme.typography.bodySmall)
                            },
                            leadingContent = {
                                Icon(Icons.Outlined.Public, null) },
                            colors = ListItemDefaults.colors(
                                containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                pendingGeo = null
                                vm.selectLocation(loc); onPicked()
                            }
                        )
                    }
                }
            }
            if (query.isNotBlank()) {
                // live suggestions while typing — tap a row and done
                val sugs = suggestions.orEmpty()
                if (!suggesting && sugs.isEmpty() && query.trim().length >= 2) {
                    item {
                        Text("No matches — press search to try anyway",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp))
                    }
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            sugs.forEachIndexed { i, s ->
                                if (i > 0) HorizontalDivider(
                                    Modifier.padding(start = 48.dp),
                                    color = MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.25f))
                                ListItem(
                                    headlineContent = { Text(s.name) },
                                    supportingContent = {
                                        if (s.country.isNotBlank())
                                            Text(s.country,
                                                style = MaterialTheme
                                                    .typography.bodySmall)
                                    },
                                    leadingContent = {
                                        Icon(Icons.Outlined.Place, null) },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent),
                                    modifier = Modifier.clickable(
                                        enabled = !searching) {
                                        pickSuggestion(s)
                                    }
                                )
                            }
                        }
                    }
                }
                return@LazyColumn
            }

            if (countryPath == null && continent == null) {
                // level 0 — Saved (favorites + recents), then continents
                val favs = ui.favorites
                val saved = savedPlaces
                if (saved.isNotEmpty()) {
                    item {
                        Text("Saved",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp,
                                bottom = 2.dp))
                    }
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant
                                .copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                saved.forEachIndexed { i, loc ->
                                    if (i > 0) HorizontalDivider(
                                        Modifier.padding(start = 48.dp),
                                        color = MaterialTheme.colorScheme
                                            .outline.copy(alpha = 0.25f))
                                    val fav = loc.slug in favs
                                    ListItem(
                                        headlineContent = { Text(loc.name) },
                                        supportingContent = {
                                            Row(verticalAlignment =
                                                Alignment.CenterVertically) {
                                                if (loc.country.isNotBlank())
                                                    Text(
                                                        // atlas saves carry
                                                        // the index's slugged
                                                        // region text
                                                        loc.country
                                                            .replace('-', ' '),
                                                        style = MaterialTheme
                                                            .typography
                                                            .bodySmall,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = androidx
                                                            .compose.ui.text
                                                            .style.TextOverflow
                                                            .Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f,
                                                                fill = false))
                                                if (loc.slug in offlineSlugs) {
                                                    if (loc.country
                                                        .isNotBlank())
                                                        Text("  ·  ",
                                                            style = MaterialTheme
                                                                .typography
                                                                .bodySmall,
                                                            color = MaterialTheme
                                                                .colorScheme
                                                                .onSurfaceVariant,
                                                            maxLines = 1)
                                                    Text("offline ready",
                                                        style = MaterialTheme
                                                            .typography
                                                            .bodySmall,
                                                        color = MaterialTheme
                                                            .colorScheme
                                                            .primary,
                                                        maxLines = 1,
                                                        softWrap = false)
                                                }
                                            }
                                        },
                                        leadingContent = {
                                            Icon(
                                                if (fav) Icons.Filled.Star
                                                else Icons.Outlined.History,
                                                null,
                                                tint = if (fav)
                                                    MaterialTheme.colorScheme
                                                        .primary
                                                else MaterialTheme.colorScheme
                                                    .onSurfaceVariant)
                                        },
                                        trailingContent = {
                                            IconButton(onClick = {
                                                vm.toggleFavorite(loc.slug) }) {
                                                Icon(
                                                    if (fav) Icons.Filled.Star
                                                    else Icons.Outlined.Star,
                                                    if (fav) "Remove favorite"
                                                    else "Add favorite",
                                                    tint = if (fav)
                                                        MaterialTheme
                                                            .colorScheme.primary
                                                    else MaterialTheme
                                                        .colorScheme
                                                        .onSurfaceVariant)
                                            }
                                        },
                                        colors = ListItemDefaults.colors(
                                            containerColor = Color.Transparent),
                                        modifier = Modifier.clickable {
                                            vm.selectLocation(loc); onPicked() }
                                    )
                                }
                            }
                        }
                    }
                }
                val groups = countries.orEmpty()
                    .groupBy { it.continent.ifBlank { "Other" } }
                item {
                    Text("Browse by continent",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            groups.entries.forEachIndexed { i, (cont, list) ->
                                if (i > 0) HorizontalDivider(
                                    Modifier.padding(start = 48.dp),
                                    color = MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.25f))
                                ListItem(
                                    headlineContent = { Text(cont) },
                                    supportingContent = {
                                        Text("${list.size} countries",
                                            style = MaterialTheme.typography
                                                .bodySmall)
                                    },
                                    leadingContent = {
                                        Icon(Icons.Outlined.Public, null) },
                                    trailingContent = {
                                        Icon(Icons.AutoMirrored.Outlined
                                            .KeyboardArrowRight, null,
                                            tint = MaterialTheme.colorScheme
                                                .onSurfaceVariant)
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent),
                                    modifier = Modifier.clickable {
                                        continent = cont
                                    }
                                )
                            }
                        }
                    }
                }
            } else if (countryPath == null) {
                // level 1 — countries within the chosen continent
                val list = countries.orEmpty()
                    .filter { it.continent.ifBlank { "Other" } == continent }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { continent = null }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                        }
                        Text(continent.orEmpty(),
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            list.forEachIndexed { i, c ->
                                if (i > 0) HorizontalDivider(
                                    Modifier.padding(start = 48.dp),
                                    color = MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.25f))
                                ListItem(
                                    headlineContent = { Text(c.name) },
                                    leadingContent = {
                                        Icon(Icons.Outlined.Place, null) },
                                    trailingContent = {
                                        Icon(Icons.AutoMirrored.Outlined
                                            .KeyboardArrowRight, null,
                                            tint = MaterialTheme.colorScheme
                                                .onSurfaceVariant)
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent),
                                    modifier = Modifier.clickable {
                                        countryPath = c.path
                                        countryName = c.name
                                        locations = null
                                        loading = true
                                        error = null
                                        scope.launch {
                                            runCatching {
                                                vm.loadLocations(c.path) }
                                                .onSuccess { locations = it }
                                                .onFailure {
                                                    error = it.message }
                                            loading = false
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                // level 2 — locations within the chosen country
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            countryPath = null; locations = null
                        }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                        }
                        Text(countryName,
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
                val list = locations.orEmpty()
                if (!loading && list.isEmpty() && error == null) {
                    item {
                        Text("No locations listed for this country — " +
                            "try search instead.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp))
                    }
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant
                            .copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            list.forEachIndexed { i, loc ->
                                if (i > 0) HorizontalDivider(
                                    Modifier.padding(start = 16.dp),
                                    color = MaterialTheme.colorScheme.outline
                                        .copy(alpha = 0.25f))
                                ListItem(
                                    headlineContent = { Text(loc.name) },
                                    supportingContent = {
                                        Text(loc.slug,
                                            style = MaterialTheme.typography
                                                .bodySmall) },
                                    trailingContent = {
                                        if (loc.slug == selectedSlug)
                                            Icon(Icons.Outlined.Check, null,
                                                tint = MaterialTheme.colorScheme
                                                    .primary)
                                    },
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent),
                                    modifier = Modifier.clickable {
                                        vm.selectLocation(loc); onPicked() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (atlasOpen) {
        val stations by produceState<List<NoaaCoOps.Station>?>(
            null, atlasOpen) {
            value = vm.loadStationIndex()
        }
        AtlasScreen(
            stations = stations,
            tileLoader = tileLoader,
            startLat = startLat ?: 20.0,
            startLon = startLon ?: 0.0,
            homeLat = startLat, homeLon = startLon,
            distUnit = ui.distUnit,
            onSave = { s ->
                atlasOpen = false
                vm.selectLocation(
                    com.nicetide.tides.data.TideLocation(
                        slug = "noaa-${s.id}",
                        name = s.name,
                        country = s.state?.takeIf { it.isNotBlank() }
                            ?.replace('-', ' ') ?: "United States",
                        latitude = s.lat, longitude = s.lon))
                onPicked()
            },
            onDismiss = { atlasOpen = false },
        )
    }

    if (pinMap) {
        PinMapDialog(
            tileLoader = tileLoader,
            startLat = startLat ?: 20.0,
            startLon = startLon ?: 0.0,
            startZoom = if (startLat != null) 8 else 2,
            busy = locating,
            onUse = { lat, lon ->
                pinMap = false
                pickNearest(lat, lon)
            },
            onDismiss = { pinMap = false },
        )
    }
}

/**
 * Draggable pin picker: a slippy map the user pans under a fixed center pin.
 * Confirm hands the pin's lat/lon back so the caller can resolve the nearest
 * tide station. Reuses the disk-cached OSM tile pipeline from the Weather tab.
 */
@Composable
private fun PinMapDialog(
    tileLoader: suspend (String, String) -> ImageBitmap?,
    startLat: Double,
    startLon: Double,
    startZoom: Int,
    busy: Boolean,
    onUse: (Double, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface) {
            var zInt by remember { mutableIntStateOf(startZoom) }
            var cx by remember {
                mutableFloatStateOf(MapTiles.lonToX(startLon, zInt).toFloat()) }
            var cy by remember {
                mutableFloatStateOf(MapTiles.latToY(startLat, zInt).toFloat()) }
            val tiles = remember { mutableStateMapOf<String, ImageBitmap>() }
            var tileTick by remember { mutableIntStateOf(0) }
            var canvasSize by remember { mutableStateOf(IntSize(0, 0)) }
            val scope = rememberCoroutineScope()

            fun zoomBy(dz: Int) {
                val nz = (zInt + dz).coerceIn(2, 15)
                if (nz == zInt) return
                val f = if (nz > zInt) 2f else 0.5f
                cx *= f; cy *= f; zInt = nz
                // re-clamp for the new zoom's viewport height
                val world = (1 shl zInt).toFloat()
                cy = MapTiles.clampViewportCenter(
                    cy, canvasSize.height / MapTiles.TILE.toFloat() / 2f, world)
            }

            Box(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                Canvas(
                    Modifier.fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(zInt) {
                            detectDragGestures { _, drag ->
                                val ts = MapTiles.TILE.toFloat()
                                cx -= drag.x / ts
                                cy -= drag.y / ts
                                // keep the viewport inside the Mercator world
                                val world = (1 shl zInt).toFloat()
                                cy = MapTiles.clampViewportCenter(
                                    cy, size.height / ts / 2f, world)
                            }
                        }
                ) {
                    @Suppress("UNUSED_EXPRESSION") tileTick
                    val w = size.width
                    val h = size.height
                    val ts = MapTiles.TILE.toFloat()
                    val t0x = floor(cx - w / 2 / ts).toInt()
                    val t0y = floor(cy - h / 2 / ts).toInt()
                    val t1x = floor(cx + w / 2 / ts).toInt()
                    val t1y = floor(cy + h / 2 / ts).toInt()
                    val maxT = (1 shl zInt) - 1
                    for (tx in t0x..t1x) for (ty in t0y..t1y) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, maxT + 1)
                        tiles["$zInt/$txw/$ty"]?.let { bmp ->
                            val px = (tx - cx) * ts + w / 2
                            val py = (ty - cy) * ts + h / 2
                            drawImage(bmp,
                                dstOffset = IntOffset(px.toInt(), py.toInt()),
                                dstSize = IntSize(ts.toInt(), ts.toInt()))
                        }
                    }
                }

                // tile fetches for the current viewport — same bounds the
                // draw loop derives from the real canvas (the old fixed ±3
                // window over-fetched on phones and under-fetched on tablets)
                LaunchedEffect(zInt, canvasSize, tileTick,
                    (cx * 8).toInt(), (cy * 8).toInt()) {
                    if (canvasSize.width <= 0 || canvasSize.height <= 0)
                        return@LaunchedEffect
                    val ts = MapTiles.TILE.toFloat()
                    val t0x = floor(cx - canvasSize.width / 2f / ts - 1).toInt()
                    val t0y = floor(cy - canvasSize.height / 2f / ts - 1).toInt()
                    val t1x = floor(cx + canvasSize.width / 2f / ts + 1).toInt()
                    val t1y = floor(cy + canvasSize.height / 2f / ts + 1).toInt()
                    val maxT = (1 shl zInt) - 1
                    val nT = maxT + 1
                    for (tx in t0x..t1x) for (ty in t0y..t1y) {
                        if (ty < 0 || ty > maxT) continue
                        val txw = MapTiles.wrapTile(tx, nT)
                        val k = "$zInt/$txw/$ty"
                        if (!tiles.containsKey(k)) {
                            launch {
                                tileLoader(MapTiles.osmUrl(zInt, txw, ty),
                                    "pin_${zInt}_${txw}_$ty")
                                    ?.let { tiles[k] = it; tileTick++ }
                            }
                        }
                    }
                    // bound the decoded-tile cache (~256KB per bitmap) —
                    // viewport+2 rings stays; evicted tiles reload from disk
                    if (tiles.size > 400) {
                        val keep = HashSet<String>()
                        for (tx in (t0x - 2)..(t1x + 2))
                            for (ty in (t0y - 2)..(t1y + 2)) {
                                if (ty < 0 || ty > maxT) continue
                                keep += "$zInt/${MapTiles.wrapTile(tx, nT)}/$ty"
                            }
                        (tiles.keys - keep).forEach { tiles.remove(it) }
                    }
                }

                // center pin — teardrop + shadow ellipse
                val pinTint = MaterialTheme.colorScheme.primary
                val pinStroke = MaterialTheme.colorScheme.surface
                Canvas(Modifier.fillMaxSize()) {
                    val px = size.width / 2
                    val py = size.height / 2
                    val r = with(density) { 11.dp.toPx() }
                    val tip = py + r * 2.2f
                    drawOval(Color(0x55000000),
                        topLeft = Offset(px - r * 0.9f, tip - r * 0.22f),
                        size = androidx.compose.ui.geometry.Size(
                            r * 1.8f, r * 0.5f))
                    drawCircle(pinTint, r, Offset(px, py))
                    drawCircle(pinStroke, r, Offset(px, py),
                        style = Stroke(with(density) { 2.5.dp.toPx() }))
                    drawCircle(pinTint, r * 0.34f,
                        Offset(px, py + r * 0.28f))
                    // stem
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(px - r * 0.62f, py + r * 0.55f)
                        lineTo(px + r * 0.62f, py + r * 0.55f)
                        lineTo(px, tip)
                        close()
                    }
                    drawPath(path, pinTint)
                    drawCircle(pinTint, r * 0.34f, Offset(px, py))
                }

                // zoom buttons
                Column(
                    Modifier.align(Alignment.CenterEnd).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(color = MaterialTheme.colorScheme.surface
                        .copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp)) {
                        IconButton(onClick = { zoomBy(1) },
                            modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Add, "Zoom in")
                        }
                    }
                    Surface(color = MaterialTheme.colorScheme.surface
                        .copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp)) {
                        IconButton(onClick = { zoomBy(-1) },
                            modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Remove, "Zoom out")
                        }
                    }
                }

                // bottom bar: coord readout + confirm
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(18.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface
                            .copy(alpha = 0.94f),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            val lat = MapTiles.yToLat(cy.toDouble(), zInt)
                            val lon = MapTiles.xToLon(cx.toDouble(), zInt)
                            Text("Drop the pin where you want tide data",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.6f))
                            Text(
                                "${"%.3f".format(kotlin.math.abs(lat))}°" +
                                    (if (lat < 0) "S" else "N") + "  " +
                                    "${"%.3f".format(kotlin.math.abs(lon))}°" +
                                    (if (lon < 0) "W" else "E"),
                                style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = onDismiss,
                                    enabled = !busy) { Text("Cancel") }
                                Button(onClick = { onUse(lat, lon) },
                                    enabled = !busy) {
                                    if (busy) CircularProgressIndicator(
                                        Modifier.size(16.dp).padding(
                                            end = 4.dp), strokeWidth = 2.dp)
                                    Text("Use this point")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
