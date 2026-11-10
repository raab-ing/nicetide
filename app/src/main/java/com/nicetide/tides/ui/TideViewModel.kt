package com.nicetide.tides.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.nicetide.tides.AppIconSync
import com.nicetide.tides.data.AlertRule
import com.nicetide.tides.data.Appearance
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideLocation
import com.nicetide.tides.data.TideRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TideViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = TideRepository.get(app)

    /** First-run gate — true until the user explicitly picks a station
     *  (search, atlas, recents, or a widget deep link). */
    val locationPicked: Boolean get() = repo.locationPicked

    data class UiState(
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val data: TideData? = null,
        val error: String? = null,
        val location: TideLocation = TideRepository.DEFAULT_LOCATION,
        val units: String = "ft",
        val timeFormat: String = "12",
        val theme: String = "dark",
        val timeZone: String = "station",
        val showSunMoon: Boolean = true,
        val alertsEnabled: Boolean = false,
        val liveUpdateEnabled: Boolean = false,
        val alertsLeadMin: Int = 45,
        val alertsKinds: String = "all",
        val alertsMinHighM: Float = 0f,
        val alertsExceptional: Boolean = false,
        val skyEventAlertsEnabled: Boolean = false,
        val launchAlertsEnabled: Boolean = false,
        val alertRules: List<AlertRule> = emptyList(),
        val textScale: Float = 1.0f,
        val chartMode: String = "auto",
        val appearance: Appearance = Appearance.DEFAULT,
        val windUnit: String = "auto",
        val tempUnit: String = "auto",
        val distUnit: String = "auto",
        val pressureUnit: String = "auto",
        /** Live map marker metric — "temp" | "wind" | "gust" | "humidity". */
        val liveMapMetric: String = "temp",
        val dateFormat: String = "us",
        val chartGrid: Boolean = true,
        val chartLabels: String = "full",
        val chartFill: Float = 1.0f,
        val chartMarkers: Boolean = true,
        val chartNowline: Boolean = true,
        val chartNight: Boolean = true,
        val chartLanes: Set<String> = setOf("sun", "moon"),
        val chartLanesOpen: Boolean = true,
        val motion: String = "full",
        val tideSource: String = "auto",
        val weatherSource: String = "auto",
        val ukhoApiKey: String = "",
        val wuApiKey: String = "",
        val sgApiKey: String = "",
        val waqiKey: String = "",
        /** Recently picked stations + starred slugs — the picker's Saved row. */
        val recents: List<TideLocation> = emptyList(),
        val favorites: Set<String> = emptySet(),
        /** Shared clock — every "now" display ticks off this same instant. */
        val now: Long = System.currentTimeMillis(),
        /** Hourly measured water levels (millis, meters-MLLW) from the
         *  nearest CO-OPS gauge — the surge overlay lane's series; empty
         *  when the location has no US gauge in range or it hasn't loaded. */
        val observedSeries: List<Pair<Long, Double>> = emptyList(),
    )

    private val _state = MutableStateFlow(
        UiState(
            location = repo.selectedLocation,
            units = repo.units,
            timeFormat = repo.timeFormat,
            theme = repo.theme,
            timeZone = repo.timeZone,
            showSunMoon = repo.showSunMoon,
            alertsEnabled = repo.alertsEnabled,
            liveUpdateEnabled = repo.liveUpdateEnabled,
            alertsLeadMin = repo.alertsLeadMin,
            alertsKinds = repo.alertsKinds,
            alertsMinHighM = repo.alertsMinHighM,
            alertsExceptional = repo.alertsExceptional,
            skyEventAlertsEnabled = repo.skyEventAlertsEnabled,
            launchAlertsEnabled = repo.launchAlertsEnabled,
            alertRules = repo.alertRules,
            textScale = repo.textScale,
            chartMode = repo.chartMode,
            appearance = repo.appearance,
            windUnit = repo.windUnit,
            tempUnit = repo.tempUnit,
            distUnit = repo.distUnit,
            pressureUnit = repo.pressureUnit,
            liveMapMetric = repo.liveMapMetric,
            dateFormat = repo.dateFormat,
            chartGrid = repo.chartGrid,
            chartLabels = repo.chartLabels,
            chartFill = repo.chartFill,
            chartMarkers = repo.chartMarkers,
            chartNowline = repo.chartNowline,
            chartNight = repo.chartNight,
            chartLanes = repo.chartLanes,
            chartLanesOpen = repo.chartLanesOpen,
            motion = repo.motion,
            tideSource = repo.tideSource,
            weatherSource = repo.weatherSource,
            ukhoApiKey = repo.ukhoApiKey,
            wuApiKey = repo.wuApiKey,
            sgApiKey = repo.sgApiKey,
            waqiKey = repo.waqiKey,
            recents = repo.recentLocations,
            favorites = repo.favoriteSlugs,
        )
    )
    val state: StateFlow<UiState> = _state

    init {
        // reconcile the launcher icon/splash with the persisted theme — covers
        // backup restores and theme migrations that happened off-app
        AppIconSync.apply(getApplication(), repo.theme)
        viewModelScope.launch {
            // "now" only ticks while the app is on screen — a backgrounded
            // app must not wake the main thread 2,880×/day for a countdown
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle
                .repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                    while (true) {
                        _state.update {
                            it.copy(now = System.currentTimeMillis()) }
                        kotlinx.coroutines.delay(30_000)
                    }
                }
        }
        loadInitial()
    }

    /** Cold start: paint this location's disk cache instantly — the stale
     *  banner already labels it honestly — then let [refresh] replace it
     *  in place. A returning user never waits on the provider chain. */
    private fun loadInitial() {
        viewModelScope.launch {
            val slug = _state.value.location.slug
            runCatching { repo.peekDiskCache(slug) }.getOrNull()?.let { disk ->
                if (_state.value.data == null &&
                    _state.value.location.slug == slug)
                    _state.update { it.copy(loading = false, data = disk) }
            }
            refresh()
        }
    }

    fun refresh(force: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true, error = null) }
            try {
                // enrich=false: advisories/obs temps merge post-paint via
                // enrichTides — a slow gauge or alert feed must not hold the
                // chart (and the refresh veil) hostage for tens of seconds
                val data = repo.getTides(forceRefresh = force, enrich = false)
                // a non-null lastRefreshError here means the repo served stale
                // cache — surface it as a warning while the data stays usable
                _state.update {
                    it.copy(loading = false, refreshing = false, data = data,
                        location = repo.selectedLocation,
                        error = repo.lastRefreshError)
                }
                viewModelScope.launch {
                    val enriched = repo.enrichTides(data)
                    if (enriched != data) _state.update { s ->
                        // a location switch mid-flight must not let the old
                        // station's enrichment land on the new one
                        if (s.data?.locationSlug == data.locationSlug)
                            s.copy(data = enriched) else s
                    }
                }
                runCatching {
                    com.nicetide.tides.notify.TideLiveUpdate.update(
                        getApplication(), data)
                }
                // surge overlay — lazy, off the critical path; only when a
                // same-datum NOAA gauge is already known to be in range
                if (data.observedStation != null) {
                    viewModelScope.launch {
                        repo.observedSeries(data)?.let { s ->
                            _state.update {
                                // a station switch mid-flight must not let
                                // the old gauge's series land on the new one
                                if (it.data?.locationSlug == data.locationSlug)
                                    it.copy(observedSeries = s) else it
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, refreshing = false,
                        error = if (e is TideRepository.TideParseException)
                            "The tide source changed format — showing nothing until it can be read again"
                        else e.message ?: "Failed to load tides")
                }
            }
        }
    }

    fun selectLocation(loc: TideLocation) {
        repo.selectedLocation = loc
        repo.pushRecent(loc)
        _state.update { it.copy(location = loc, loading = true, data = null,
            recents = repo.recentLocations, observedSeries = emptyList()) }
        // app-following widgets flip to the new station immediately — their
        // own getTides() call serves the disk cache while the fresh fetch
        // runs; without this the old station's frame stays up for the whole
        // fetch (or until the next worker tick when the fetch fails)
        repaintWidgets()
        viewModelScope.launch {
            // disk cache paints instantly while the network fetch runs —
            // a station the user visited before never shows a spinner
            runCatching { repo.peekDiskCache(loc.slug) }.getOrNull()
                ?.let { disk ->
                    if (_state.value.location.slug == loc.slug &&
                        _state.value.data == null)
                        _state.update {
                            it.copy(loading = false, data = disk) }
                }
            // freshness-gated: a recently-fetched station serves its cache
            // instead of burning a forced network round-trip
            runCatching { repo.getTides() }
                .onSuccess {
                    _state.update { s -> s.copy(loading = false, data = it,
                        error = repo.lastRefreshError) }
                    // widgets following "app location" repaint with the new
                    // station; per-station widgets are untouched by it
                    repaintWidgets()
                }
                .onFailure { e ->
                    _state.update { s -> s.copy(loading = false, refreshing = false,
                        error = if (e is TideRepository.TideParseException)
                            "The tide source changed format — showing nothing until it can be read again"
                        else e.message ?: "Failed to load tides") }
                    // the failed fetch must still drop the old station's
                    // frame — widgets repaint to the new station's cache or
                    // their honest empty state rather than a ghost location
                    repaintWidgets()
                }
        }
    }

    fun toggleFavorite(slug: String) {
        repo.toggleFavorite(slug)
        _state.update { it.copy(favorites = repo.favoriteSlugs) }
    }

    /** A widget carrying its own station opens the app at that location. */
    fun openLocationSlug(slug: String) {
        if (repo.selectedLocation.slug == slug) return
        selectLocation(
            TideLocation(slug, repo.displayName(slug) ?: slug, ""))
    }

    /** Widgets that follow the app (units/time/date prefs unset on the
     *  instance) must repaint when a followed pref changes — cached data,
     *  no fetch. */
    private fun repaintWidgets() {
        viewModelScope.launch {
            runCatching {
                com.nicetide.tides.widget.WidgetUpdateWorker
                    .updateAll(getApplication()) }
        }
    }

    fun setUnits(v: String) {
        repo.units = v
        _state.update { it.copy(units = v) }
        repaintWidgets()
    }

    fun setTimeFormat(v: String) {
        repo.timeFormat = v
        _state.update { it.copy(timeFormat = v) }
        repaintWidgets()
    }

    fun setTheme(v: String) {
        repo.theme = v
        _state.update { it.copy(theme = v) }
        AppIconSync.apply(getApplication(), v)
        // the tide-tracking card follows the app theme — repaint it now
        // rather than waiting for the next worker tick
        val d = _state.value.data
        if (repo.liveUpdateEnabled && d != null) viewModelScope.launch {
            runCatching {
                com.nicetide.tides.notify.TideLiveUpdate.update(
                    getApplication(), d)
            }
        }
    }

    fun setTimeZone(v: String) {
        repo.timeZone = v
        _state.update { it.copy(timeZone = v) }
    }

    fun setTextScale(v: Float) {
        repo.textScale = v
        _state.update { it.copy(textScale = v) }
    }

    fun setChartMode(v: String) {
        repo.chartMode = v
        _state.update { it.copy(chartMode = v) }
    }

    fun setShowSunMoon(v: Boolean) {
        repo.showSunMoon = v
        _state.update { it.copy(showSunMoon = v) }
    }

    fun setAppearance(a: Appearance) {
        repo.appearance = a
        _state.update { it.copy(appearance = a) }
        AppIconSync.apply(getApplication(), repo.theme)
    }

    fun resetAppearance() {
        repo.resetAppearance()
        _state.update { it.copy(appearance = Appearance.DEFAULT) }
        AppIconSync.apply(getApplication(), repo.theme)
    }

    fun setWindUnit(v: String) {
        repo.windUnit = v
        _state.update { it.copy(windUnit = v) }
        repaintWidgets()
    }

    fun setTempUnit(v: String) {
        repo.tempUnit = v
        _state.update { it.copy(tempUnit = v) }
        repaintWidgets()
    }

    fun setLiveMapMetric(v: String) {
        repo.liveMapMetric = v
        _state.update { it.copy(liveMapMetric = v) }
    }

    fun setDistUnit(v: String) {
        repo.distUnit = v
        _state.update { it.copy(distUnit = v) }
        repaintWidgets()
    }

    fun setPressureUnit(v: String) {
        repo.pressureUnit = v
        _state.update { it.copy(pressureUnit = v) }
        repaintWidgets()
    }

    fun setDateFormat(v: String) {
        repo.dateFormat = v
        _state.update { it.copy(dateFormat = v) }
        repaintWidgets()
    }

    fun setChartGrid(v: Boolean) {
        repo.chartGrid = v
        _state.update { it.copy(chartGrid = v) }
    }

    fun setChartLabels(v: String) {
        repo.chartLabels = v
        _state.update { it.copy(chartLabels = v) }
    }

    fun setChartFill(v: Float) {
        repo.chartFill = v
        _state.update { it.copy(chartFill = v) }
    }

    fun setChartMarkers(v: Boolean) {
        repo.chartMarkers = v
        _state.update { it.copy(chartMarkers = v) }
    }

    fun setChartNowline(v: Boolean) {
        repo.chartNowline = v
        _state.update { it.copy(chartNowline = v) }
    }

    fun setChartNight(v: Boolean) {
        repo.chartNight = v
        _state.update { it.copy(chartNight = v) }
    }

    fun toggleLane(id: String) {
        val next = _state.value.chartLanes.toMutableSet()
            .apply { if (!add(id)) remove(id) }
        repo.chartLanes = next
        _state.update { it.copy(chartLanes = next) }
    }

    fun setChartLanesOpen(v: Boolean) {
        repo.chartLanesOpen = v
        _state.update { it.copy(chartLanesOpen = v) }
    }

    fun setMotion(v: String) {
        repo.motion = v
        _state.update { it.copy(motion = v) }
    }

    fun setAlertsEnabled(v: Boolean) {
        repo.alertsEnabled = v
        _state.update { it.copy(alertsEnabled = v) }
    }

    fun setLiveUpdateEnabled(v: Boolean) {
        repo.liveUpdateEnabled = v
        _state.update { it.copy(liveUpdateEnabled = v) }
        if (!v) {
            runCatching {
                com.nicetide.tides.notify.TideLiveUpdate.cancel(
                    getApplication())
            }
        } else {
            // post now — don't make the toggle wait for the worker tick
            viewModelScope.launch {
                val data = _state.value.data
                    ?: runCatching { repo.getTides() }.getOrNull()
                if (data != null) runCatching {
                    com.nicetide.tides.notify.TideLiveUpdate.update(
                        getApplication(), data)
                }
            }
        }
    }

    fun setAlertsLeadMin(v: Int) {
        repo.alertsLeadMin = v
        _state.update { it.copy(alertsLeadMin = v) }
    }

    fun setAlertsKinds(v: String) {
        repo.alertsKinds = v
        _state.update { it.copy(alertsKinds = v) }
    }

    fun setAlertsMinHighM(v: Float) {
        repo.alertsMinHighM = v
        _state.update { it.copy(alertsMinHighM = v) }
    }

    fun setAlertsExceptional(v: Boolean) {
        repo.alertsExceptional = v
        _state.update { it.copy(alertsExceptional = v) }
    }

    fun setSkyEventAlertsEnabled(v: Boolean) {
        repo.skyEventAlertsEnabled = v
        _state.update { it.copy(skyEventAlertsEnabled = v) }
    }

    fun setLaunchAlertsEnabled(v: Boolean) {
        repo.launchAlertsEnabled = v
        _state.update { it.copy(launchAlertsEnabled = v) }
    }

    fun addAlertRule(type: String, threshold: Double?,
                     daylightOnly: Boolean = false) {
        val next = repo.alertRules +
            AlertRule(AlertRule.newId(), type, threshold,
                daylightOnly = daylightOnly)
        repo.alertRules = next
        _state.update { it.copy(alertRules = next) }
    }

    fun setAlertRuleDaylight(id: String, on: Boolean) {
        val next = repo.alertRules.map {
            if (it.id == id) it.copy(daylightOnly = on) else it }
        repo.alertRules = next
        _state.update { it.copy(alertRules = next) }
    }

    fun hasOfflineData(slug: String) = repo.hasOfflineData(slug)

    fun removeAlertRule(id: String) {
        val next = repo.alertRules.filterNot { it.id == id }
        repo.alertRules = next
        _state.update { it.copy(alertRules = next) }
    }

    // ---- weather tab data ----

    suspend fun loadStationIndex() = repo.stationIndex()
    suspend fun loadWeather(lat: Double, lon: Double) = repo.getWeatherReport(lat, lon)
    suspend fun loadQuakes(lat: Double, lon: Double) = repo.getRecentQuakes(lat, lon)
    suspend fun loadStorms(lat: Double, lon: Double) = repo.getStorms(lat, lon)
    suspend fun loadLaunches() = repo.getLaunches()
    suspend fun loadSpaceWeather() = repo.getSpaceWeather()
    suspend fun loadStormTrack(storm: com.nicetide.tides.data.Storm) =
        repo.getStormTrack(storm)
    suspend fun loadPastDays(data: com.nicetide.tides.data.TideData) =
        repo.getPastDays(data)
    /** Real CO-OPS current predictions (slack/max-flood/max-ebb) — null
     *  when no current station is in range; US coasts only. */
    suspend fun loadCurrents(data: com.nicetide.tides.data.TideData) =
        repo.getCurrents(data)
    suspend fun loadTile(url: String, key: String) = repo.loadTile(url, key)
    suspend fun loadRadarPath() = repo.loadRadarPath()

    // ---- location picker data ----

    suspend fun loadCountries() = repo.getCountries()
    suspend fun loadLocations(countryPath: String) = repo.getLocations(countryPath)
    suspend fun searchLocation(query: String) = repo.searchLocation(query)
    suspend fun searchSuggestions(query: String) = repo.searchSuggestions(query)
    /** Geocoded no-tide place — the fallback offer when the tide catalog
     *  can't match a search. */
    suspend fun geocodePlace(query: String) = repo.geocodePlace(query)
    suspend fun nearestLocation(lat: Double, lon: Double) =
        repo.nearestLocation(lat, lon)
    fun locationFromUrl(input: String) = repo.locationFromUrl(input)

    // ---- data sources + Wonder Map ----

    fun setTideSource(v: String) {
        repo.tideSource = v
        _state.update { it.copy(tideSource = v) }
        refresh(force = true)
    }

    fun setWeatherSource(v: String) {
        repo.weatherSource = v
        _state.update { it.copy(weatherSource = v) }
    }

    fun setUkhoApiKey(v: String) {
        repo.ukhoApiKey = v
        _state.update { it.copy(ukhoApiKey = v) }
    }

    fun setWuApiKey(v: String) {
        repo.wuApiKey = v
        _state.update { it.copy(wuApiKey = v) }
    }

    fun setSgApiKey(v: String) {
        repo.sgApiKey = v
        _state.update { it.copy(sgApiKey = v) }
    }

    fun setWaqiKey(v: String) {
        repo.waqiKey = v
        _state.update { it.copy(waqiKey = v) }
    }

    suspend fun loadPwsStations(lat: Double, lon: Double) =
        repo.getPwsStations(lat, lon)
    suspend fun loadPwsObs(stationId: String) = repo.getPwsObs(stationId)
    suspend fun loadPwsHistory(stationId: String) = repo.getPwsHistory(stationId)
    /** Daily summary + hourly rows for a PWS on one local day (yyyyMMdd). */
    suspend fun loadPwsDay(stationId: String, ymd: String) =
        repo.getPwsDay(stationId, ymd)
    /** Per-day aggregates across a range — month/year tables. */
    suspend fun loadPwsDailyRange(stationId: String, startYmd: String,
        endYmd: String) = repo.getPwsDailyRange(stationId, startYmd, endYmd)

    /** 365-day range envelope — Year chart + Tables "1 Year". */
    suspend fun loadYearSeries(data: TideData) = repo.getYearSeries(data)
}

