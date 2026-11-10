package com.nicetide.tides.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Fetches and caches tide-forecast.com data.
 *
 * Cache policy: a fetched tide page is reused while it is < 3 h old and still
 * covers tomorrow. On any failure the last cached copy is returned so the UI
 * and widget keep working offline.
 */
class TideRepository private constructor(private val appContext: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("nicetide", Context.MODE_PRIVATE)
    private val cacheDir = File(appContext.filesDir, "tide_cache").apply { mkdirs() }

    /** The source page downloaded fine but didn't parse — likely a site
     *  format change, not a connectivity problem. */
    class TideParseException(message: String) : Exception(message)

    @Volatile private var cached: TideData? = null

    /**
     * Why the last [getTides] call served stale cache instead of fresh data,
     * or null when the last refresh succeeded. Lets the UI distinguish
     * "offline, showing 5 h-old data" from "up to date".
     */
    @Volatile var lastRefreshError: String? = null
        private set

    companion object {
        @Volatile private var instance: TideRepository? = null
        fun get(context: Context): TideRepository =
            instance ?: synchronized(this) {
                instance ?: TideRepository(context.applicationContext).also { instance = it }
            }

        val DEFAULT_LOCATION = TideLocation(
            slug = "Puerto-Penasco-Sonora-Mexico",
            name = "Puerto Penasco",
            country = "Mexico",
        )

        private const val KEY_LOC_SLUG = "loc_slug"
        private const val KEY_LOC_NAME = "loc_name"
        private const val KEY_LOC_COUNTRY = "loc_country"
        private const val KEY_LOC_LAT = "loc_lat"
        private const val KEY_LOC_LON = "loc_lon"
        private const val KEY_LOC_NOTIDES = "loc_notides"
        private const val KEY_LOC_TZ = "loc_tz"
        private const val KEY_LOC_PICKED = "loc_picked"
        const val KEY_UNITS = "units"           // "ft" | "m"
        const val KEY_TIME_FMT = "time_fmt"     // "12" | "24"
        const val KEY_THEME = "theme"           // see THEME_MIGRATION
        const val KEY_TIME_ZONE = "time_zone"   // "station" | "device"
        const val KEY_SUN_MOON = "sun_moon"     // chart sun/moon overlay
        const val KEY_APPEARANCE = "appearance_json"
        const val KEY_WIND_UNIT = "wind_unit"   // "auto" | "mph" | "kmh" | "kn"
        const val KEY_TEMP_UNIT = "temp_unit"   // "auto" | "f" | "c"
        const val KEY_DIST_UNIT = "dist_unit"   // "auto" | "mi" | "km" | "nmi"
        const val KEY_LIVE_MAP_METRIC = "live_map_metric" // "temp" | "wind" | "gust" | "humidity"
        const val KEY_PRESSURE_UNIT = "pressure_unit" // "auto" | "hpa" | "inhg"
        const val KEY_DATE_FMT = "date_fmt"     // "us" (Oct 13) | "intl" (13 Oct)
        const val KEY_CHART_GRID = "chart_grid"
        const val KEY_CHART_LABELS = "chart_labels"   // "full"|"compact"|"hidden"
        const val KEY_CHART_FILL = "chart_fill"       // 0.3..1.5 fill intensity
        const val KEY_CHART_MARKERS = "chart_markers" // extrema dots on charts
        const val KEY_CHART_NOWLINE = "chart_nowline"
        const val KEY_CHART_NIGHT = "chart_night"
        const val KEY_CHART_LANES = "chart_lanes"
        val LANE_IDS = setOf("sun", "moon", "wind", "swell", "temp")
        const val KEY_MOTION = "motion"         // "full" | "subtle" | "off"
        const val KEY_TIDE_SOURCE = "tide_source"
        const val KEY_WEATHER_SOURCE = "weather_source"
        const val KEY_UKHO_KEY = "ukho_key"
        const val KEY_WU_KEY = "wu_key"
        private const val MAX_CACHE_AGE_MS = 3 * 60 * 60 * 1000L
        /** Browser UA — tide-forecast.com endpoints are HTML-first. */
        private const val UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36"

        /** Old theme ids → new preset ids (safe to apply repeatedly). */
        private val THEME_MIGRATION = mapOf(
            "dark" to "midnight", "ocean" to "midnight",
            "light" to "arctic", "amoled" to "abyss",
        )
        val THEME_IDS = setOf(
            "system", "midnight", "abyss", "arctic", "seaglass",
            "sunset", "pacific", "aurora", "minimal",
        )
    }

    // ---------------- Settings / selected location ----------------

    var selectedLocation: TideLocation
        // getString throws ClassCastException on wrong-typed values — a
        // malformed prefs file must degrade to the default location, not
        // crash the ViewModel at startup
        get() = runCatching {
            TideLocation(
                slug = prefs.getString(KEY_LOC_SLUG, DEFAULT_LOCATION.slug)!!,
                name = prefs.getString(KEY_LOC_NAME, DEFAULT_LOCATION.name)!!,
                country = prefs.getString(KEY_LOC_COUNTRY, DEFAULT_LOCATION.country)!!,
                latitude = prefs.getString(KEY_LOC_LAT, null)?.toDoubleOrNull(),
                longitude = prefs.getString(KEY_LOC_LON, null)?.toDoubleOrNull(),
                noTides = prefs.getBoolean(KEY_LOC_NOTIDES, false),
                timeZoneId = prefs.getString(KEY_LOC_TZ, null),
            )
        }.getOrDefault(DEFAULT_LOCATION)
        set(value) {
            // merge with anything stored for this slug — deep links and
            // trimmed recents can arrive as a bare slug, but a geocoded
            // place's coverage flags must survive re-selection
            val noTides = value.noTides ||
                prefs.getBoolean("notides_${value.slug}", false)
            val storedCoords = prefs.getString("coords_${value.slug}", null)
                ?.split(",")
            val lat = value.latitude
                ?: storedCoords?.getOrNull(0)?.toDoubleOrNull()
            val lon = value.longitude
                ?: storedCoords?.getOrNull(1)?.toDoubleOrNull()
            val tz = value.timeZoneId
                ?: prefs.getString("tz_${value.slug}", null)
            prefs.edit()
                .putString(KEY_LOC_SLUG, value.slug)
                .putString(KEY_LOC_NAME, value.name)
                .putString(KEY_LOC_COUNTRY, value.country)
                .putString(KEY_LOC_LAT, lat?.toString())
                .putString(KEY_LOC_LON, lon?.toString())
                .putBoolean(KEY_LOC_NOTIDES, noTides)
                .putString(KEY_LOC_TZ, tz)
                // keyed per-slug so getTides(slug) — widget and deep-link
                // paths that never see the TideLocation — resolves the same
                .putBoolean("notides_${value.slug}", noTides)
                // any explicit selection — search, atlas, recents, deep
                // link — ends the first-run pick-a-coast prompt
                .putBoolean(KEY_LOC_PICKED, true)
                .apply()
            if (lat != null && lon != null) {
                prefs.edit()
                    .putString("coords_${value.slug}", "$lat,$lon")
                    .apply()
            }
            tz?.let { prefs.edit().putString("tz_${value.slug}", it).apply() }
        }

    /** True once the user has explicitly chosen a station — gates the
     *  first-run picker so the app never silently assumes Peñasco. */
    val locationPicked: Boolean
        get() = prefs.getBoolean(KEY_LOC_PICKED, false)

    // ---------------- Saved & recent locations ----------------

    private val locListSerializer = ListSerializer(TideLocation.serializer())

    /** Most-recently picked stations, newest first, capped at 8 — powers the
     *  "Recent" row in the picker; every select pushes here. */
    var recentLocations: List<TideLocation>
        get() = runCatching {
            json.decodeFromString(locListSerializer,
                prefs.getString("recent_locs", "[]")!!)
                // entries saved before the name scrub may carry a trailing
                // population/id — clean them at the boundary so stored
                // prefs don't need migrating
                .map { it.copy(name = TideParser.cleanPlaceName(it.name)) }
        }.getOrDefault(emptyList())
        private set(v) = prefs.edit()
            .putString("recent_locs",
                json.encodeToString(locListSerializer, v)).apply()

    fun pushRecent(loc: TideLocation) {
        recentLocations = (listOf(loc) + recentLocations)
            .distinctBy { it.slug }.take(8)
    }

    /** Starred station slugs — favorites pin to the top of the picker. */
    var favoriteSlugs: Set<String>
        get() = prefs.getStringSet("favorite_locs", emptySet())!!
        private set(v) = prefs.edit().putStringSet("favorite_locs", v).apply()

    /** Star/un-star a station; returns whether it's now a favorite. */
    fun toggleFavorite(slug: String): Boolean {
        val favs = favoriteSlugs
        val now = if (slug in favs) favs - slug else favs + slug
        favoriteSlugs = now
        return slug in now
    }

    var units: String
        get() = prefs.getString(KEY_UNITS, "ft")!!
        set(v) = prefs.edit().putString(KEY_UNITS, v).apply()

    var timeFormat: String
        get() = prefs.getString(KEY_TIME_FMT, "12")!!
        set(v) = prefs.edit().putString(KEY_TIME_FMT, v).apply()

    var theme: String
        get() {
            val raw = prefs.getString(KEY_THEME, "midnight") ?: "midnight"
            val migrated = THEME_MIGRATION[raw] ?: raw
            // persist the migration so later reads and widget code see the new id
            if (migrated != raw) theme = migrated
            return if (migrated in THEME_IDS) migrated else "midnight"
        }
        set(v) = prefs.edit().putString(KEY_THEME,
            if (v in THEME_IDS) v else "midnight").apply()

    /** Per-role color overrides; Appearance.DEFAULT when absent or corrupt. */
    var appearance: Appearance
        get() = Appearance.decode(prefs.getString(KEY_APPEARANCE, null))
        set(v) = prefs.edit().putString(KEY_APPEARANCE, Appearance.encode(v)).apply()

    fun resetAppearance() = prefs.edit().remove(KEY_APPEARANCE).apply()

    var windUnit: String
        get() = prefs.getString(KEY_WIND_UNIT, "auto")?.takeIf { it in setOf("auto", "mph", "kmh", "kn") } ?: "auto"
        set(v) = prefs.edit().putString(KEY_WIND_UNIT, v).apply()

    var tempUnit: String
        get() = prefs.getString(KEY_TEMP_UNIT, "auto")?.takeIf { it in setOf("auto", "f", "c") } ?: "auto"
        set(v) = prefs.edit().putString(KEY_TEMP_UNIT, v).apply()

    /** Long-range distance + visibility — "auto" follows the height pref. */
    var distUnit: String
        get() = prefs.getString(KEY_DIST_UNIT, "auto")?.takeIf { it in setOf("auto", "mi", "km", "nmi") } ?: "auto"
        set(v) = prefs.edit().putString(KEY_DIST_UNIT, v).apply()

    /** Which field the Live map's station markers show. */
    var liveMapMetric: String
        get() = prefs.getString(KEY_LIVE_MAP_METRIC, "temp")
            ?.takeIf { it in setOf("temp", "wind", "gust", "humidity") } ?: "temp"
        set(v) = prefs.edit().putString(KEY_LIVE_MAP_METRIC, v).apply()

    /** Sea-level pressure — "auto" follows the height pref (inHg ↔ hPa). */
    var pressureUnit: String
        get() = prefs.getString(KEY_PRESSURE_UNIT, "auto")?.takeIf { it in setOf("auto", "hpa", "inhg") } ?: "auto"
        set(v) = prefs.edit().putString(KEY_PRESSURE_UNIT, v).apply()

    var dateFormat: String
        get() = prefs.getString(KEY_DATE_FMT, "us")?.takeIf { it in setOf("us", "intl") } ?: "us"
        set(v) = prefs.edit().putString(KEY_DATE_FMT, v).apply()

    /** Forecast tab module arrangement — user drag order (CSV keys) and the
     *  hidden set, both set in the jiggle/edit mode. Unknown keys in the
     *  stored order are ignored; new modules append. */
    var forecastCardOrder: List<String>
        get() = prefs.getString("forecast_card_order", null)
            ?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit()
            .putString("forecast_card_order", v.joinToString(",")).apply()

    var forecastCardsHidden: Set<String>
        get() = prefs.getStringSet("forecast_cards_hidden", emptySet())!!
        set(v) = prefs.edit().putStringSet("forecast_cards_hidden", v).apply()

    /** Same, for the small stat tiles inside the conditions grid. */
    var forecastStatOrder: List<String>
        get() = prefs.getString("forecast_stat_order", null)
            ?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit()
            .putString("forecast_stat_order", v.joinToString(",")).apply()

    var forecastStatsHidden: Set<String>
        get() = prefs.getStringSet("forecast_stats_hidden", emptySet())!!
        set(v) = prefs.edit().putStringSet("forecast_stats_hidden", v).apply()

    /** Solunar tab module arrangement — same shape as the Forecast ones. */
    var solunarCardOrder: List<String>
        get() = prefs.getString("solunar_card_order", null)
            ?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
        set(v) = prefs.edit()
            .putString("solunar_card_order", v.joinToString(",")).apply()

    var solunarCardsHidden: Set<String>
        get() = prefs.getStringSet("solunar_cards_hidden", emptySet())!!
        set(v) = prefs.edit().putStringSet("solunar_cards_hidden", v).apply()

    var chartGrid: Boolean
        get() = prefs.getBoolean(KEY_CHART_GRID, true)
        set(v) = prefs.edit().putBoolean(KEY_CHART_GRID, v).apply()

    var chartLabels: String
        get() = prefs.getString(KEY_CHART_LABELS, "full")?.takeIf { it in setOf("full", "compact", "hidden") } ?: "full"
        set(v) = prefs.edit().putString(KEY_CHART_LABELS, v).apply()

    /** Fill strength under curves — 1.0 is the designed look. */
    var chartFill: Float
        get() = prefs.getFloat(KEY_CHART_FILL, 1f).coerceIn(0.3f, 1.5f)
        set(v) = prefs.edit().putFloat(KEY_CHART_FILL, v.coerceIn(0.3f, 1.5f)).apply()

    var chartMarkers: Boolean
        get() = prefs.getBoolean(KEY_CHART_MARKERS, true)
        set(v) = prefs.edit().putBoolean(KEY_CHART_MARKERS, v).apply()

    var chartNowline: Boolean
        get() = prefs.getBoolean(KEY_CHART_NOWLINE, true)
        set(v) = prefs.edit().putBoolean(KEY_CHART_NOWLINE, v).apply()

    /** Feathered day/night bands behind the curve — hero + full chart. */
    var chartNight: Boolean
        get() = prefs.getBoolean(KEY_CHART_NIGHT, true)
        set(v) = prefs.edit().putBoolean(KEY_CHART_NIGHT, v).apply()

    /** Auxiliary timeline lanes under the chart — "sun","moon","wind",
     *  "swell","temp". Stored CSV; unknown ids are ignored. */
    var chartLanes: Set<String>
        get() = (prefs.getString(KEY_CHART_LANES, "sun,moon") ?: "sun,moon")
            .split(',').filter { it in LANE_IDS }.toSet()
        set(v) = prefs.edit().putString(KEY_CHART_LANES,
            v.filter { it in LANE_IDS }.sorted().joinToString(",")).apply()

    /** "full" (ambient loops + entrances), "subtle" (entrances only), "off". */
    var motion: String
        get() = prefs.getString(KEY_MOTION, "full")?.takeIf { it in setOf("full", "subtle", "off") } ?: "full"
        set(v) = prefs.edit().putString(KEY_MOTION, v).apply()

    var timeZone: String
        get() = prefs.getString(KEY_TIME_ZONE, "station")!!
        set(v) = prefs.edit().putString(KEY_TIME_ZONE, v).apply()

    /** Preferred tide source — "auto" | "forecast" | "noaa" | "ukho" |
     *  "slackwater". Ordering falls through to the rest of the chain when
     *  the preferred source can't serve the location. */
    var tideSource: String
        get() = prefs.getString(KEY_TIDE_SOURCE, "auto")
            ?.takeIf { it in setOf("auto", "forecast", "noaa", "ukho", "slackwater") }
            ?: "auto"
        set(v) = prefs.edit().putString(KEY_TIDE_SOURCE, v).apply()

    /** Preferred weather source — "auto" | "openmeteo" | "nws". */
    var weatherSource: String
        get() = prefs.getString(KEY_WEATHER_SOURCE, "auto")
            ?.takeIf { it in setOf("auto", "openmeteo", "nws") } ?: "auto"
        set(v) = prefs.edit().putString(KEY_WEATHER_SOURCE, v).apply()

    /** Optional UKHO Admiralty subscription key — blank means the UKHO
     *  source is never attempted. */
    var ukhoApiKey: String
        get() = prefs.getString(KEY_UKHO_KEY, "")!!
        set(v) = prefs.edit().putString(KEY_UKHO_KEY, v.trim()).apply()

    /** Optional Weather Underground API key override — blank uses the
     *  public wunderground.com web-app key. */
    var wuApiKey: String
        get() = prefs.getString(KEY_WU_KEY, "")!!
        set(v) = prefs.edit().putString(KEY_WU_KEY, v.trim()).apply()

    /** Optional Stormglass key — blank means the worldwide tide backup is
     *  never attempted. Free tier ≈10 req/day at stormglass.io. */
    var sgApiKey: String
        get() = prefs.getString("sg_key", "")!!
        set(v) = prefs.edit().putString("sg_key", v.trim()).apply()

    /** Optional WAQI (aqicn.org) token — blank means no AQI backup; the
     *  Open-Meteo air-quality feed stays primary. */
    var waqiKey: String
        get() = prefs.getString("waqi_key", "")!!
        set(v) = prefs.edit().putString("waqi_key", v.trim()).apply()

    var showSunMoon: Boolean
        get() = prefs.getBoolean(KEY_SUN_MOON, true)
        set(v) = prefs.edit().putBoolean(KEY_SUN_MOON, v).apply()

    /** App-wide text scale — 0.9 compact / 1.0 default / 1.15 large / 1.3 XL. */
    var textScale: Float
        get() = prefs.getFloat("text_scale", 1.0f)
        set(v) = prefs.edit().putFloat("text_scale", v).apply()

    /** Zoomed-out chart render — "auto" | "curve" | "range". */
    var chartMode: String
        get() = prefs.getString("chart_mode", "auto")!!
        set(v) = prefs.edit().putString("chart_mode", v).apply()

    /** Whether the lane-toggle chip row is expanded on the Charts tab. */
    var chartLanesOpen: Boolean
        get() = prefs.getBoolean("chart_lanes_open", true)
        set(v) = prefs.edit().putBoolean("chart_lanes_open", v).apply()

    // ---------------- Tide alerts ----------------

    /** Live Update / Now Bar lock-screen tide tracker. */
    var liveUpdateEnabled: Boolean
        get() = prefs.getBoolean("live_update_enabled", false)
        set(v) = prefs.edit().putBoolean("live_update_enabled", v).apply()

    var alertsEnabled: Boolean
        get() = prefs.getBoolean("alerts_enabled", false)
        set(v) = prefs.edit().putBoolean("alerts_enabled", v).apply()

    /** Minutes before an extremum to fire the reminder. */
    var alertsLeadMin: Int
        get() = prefs.getInt("alerts_lead_min", 45)
        set(v) = prefs.edit().putInt("alerts_lead_min", v).apply()

    /** "all" | "high" | "low" */
    var alertsKinds: String
        get() = prefs.getString("alerts_kinds", "all")!!
        set(v) = prefs.edit().putString("alerts_kinds", v).apply()

    /** Meters — only alert for high tides at least this tall; 0 = any. */
    var alertsMinHighM: Float
        get() = prefs.getFloat("alerts_min_high_m", 0f)
        set(v) = prefs.edit().putFloat("alerts_min_high_m", v).apply()

    /** True → alert only for top-decile highs (spring/king tides). */
    var alertsExceptional: Boolean
        get() = prefs.getBoolean("alerts_exceptional", false)
        set(v) = prefs.edit().putBoolean("alerts_exceptional", v).apply()

    /** Epoch millis of the last alerted event — dedupe across worker wakes. */
    var alertLastEvent: Long
        get() = prefs.getLong("alert_last_event", 0L)
        set(v) = prefs.edit().putLong("alert_last_event", v).apply()

    /** Custom alert rules — JSON list, evaluated each refresh tick. */
    private val ruleListSerializer = ListSerializer(AlertRule.serializer())
    var alertRules: List<AlertRule>
        get() = runCatching {
            json.decodeFromString(ruleListSerializer,
                prefs.getString("alert_rules", "[]")!!)
        }.getOrDefault(emptyList())
        set(v) = prefs.edit()
            .putString("alert_rules",
                json.encodeToString(ruleListSerializer, v)).apply()

    /** Last dedupe key a rule fired on — prevents re-alerting the same
     *  crossing/window on every 30-min worker tick. */
    fun alertFired(ruleId: String): String? =
        prefs.getString("alert_fired_$ruleId", null)
    fun markAlertFired(ruleId: String, key: String) =
        prefs.edit().putString("alert_fired_$ruleId", key).apply()
    fun clearAlertFired(ruleId: String) =
        prefs.edit().remove("alert_fired_$ruleId").apply()

    /** Rule ids with a fired-but-unresolved alert — lets the alerter sweep
     *  notifications for rules that were deleted or disabled since. */
    fun firedRuleIds(): List<String> =
        prefs.all.keys.filter { it.startsWith("alert_fired_") }
            .map { it.removePrefix("alert_fired_") }

    // ---------------- Sky & launch alerts ----------------

    /** Meteor showers, eclipses, and named full moons. */
    var skyEventAlertsEnabled: Boolean
        get() = prefs.getBoolean("sky_event_alerts", false)
        set(v) = prefs.edit().putBoolean("sky_event_alerts", v).apply()

    /** Upcoming rocket launches at the US ranges. */
    var launchAlertsEnabled: Boolean
        get() = prefs.getBoolean("launch_alerts", false)
        set(v) = prefs.edit().putBoolean("launch_alerts", v).apply()

    /** Fired sky/launch alert dedupe records — "key|staleToken" entries so
     *  the alerter can both suppress re-fires and retire stale cards. */
    fun skyAlertFiredKeys(): Set<String> =
        prefs.getStringSet("sky_alert_fired", null)?.toSet() ?: emptySet()

    fun setSkyAlertFiredKeys(keys: Set<String>) =
        prefs.edit().putStringSet("sky_alert_fired", HashSet(keys)).apply()

    // ---------------- Weather (Open-Meteo) ----------------

    /** JSON-file cache for the secondary feeds. The in-memory tier on each
     *  getter still short-circuits inside the freshness window; this tier
     *  survives process restarts so a cold launch doesn't send every tab to
     *  the network. File mtime is the timestamp — payloads stay plain. */
    private fun <T> readJsonCache(name: String, ttl: Long,
        ser: KSerializer<T>): T? = runCatching {
        val f = File(cacheDir, name)
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > ttl)
            null
        else json.decodeFromString(ser, f.readText())
    }.getOrNull()

    private fun <T> writeJsonCache(name: String, ser: KSerializer<T>,
        value: T) {
        runCatching { File(cacheDir, name).writeText(json.encodeToString(ser, value)) }
    }

    @Volatile private var weatherCache:
        Pair<Pair<Double, Double>, WeatherReport>? = null

    /** Current + 48h weather/marine report — cached 30 min per station.
     *  Source chain per the `weatherSource` pref: Open-Meteo (primary, has
     *  marine) → MET Norway by default; "nws" tries the official US grid
     *  first with Open-Meteo filling its marine fields, then falls back. */
    suspend fun getWeatherReport(lat: Double, lon: Double): WeatherReport? =
        withContext(Dispatchers.IO) { weatherReport(lat, lon) }

    /** The 30-min cached provider chain — shared by the Forecast card and
     *  the tide-source embed so a refresh issues one weather fetch total. */
    private fun weatherReport(lat: Double, lon: Double): WeatherReport? =
        weatherCache?.takeIf {
            it.first.first == lat && it.first.second == lon &&
                System.currentTimeMillis() - it.second.fetchedAt < 30 * 60_000
        }?.second
            ?: readJsonCache(weatherFile(lat, lon), 30 * 60_000,
                WeatherReport.serializer())?.also {
                weatherCache = (lat to lon) to it
            } ?: run {
            val r = when (weatherSource) {
                "nws" -> Nws.fetch(http, json, lat, lon)?.let { nws ->
                    Nws.withMarine(nws,
                        OpenMeteo.fetch(http, json, lat, lon))
                } ?: OpenMeteo.fetch(http, json, lat, lon)
                    ?: MetNo.fetch(http, json, lat, lon)
                else -> OpenMeteo.fetch(http, json, lat, lon)
                    ?: MetNo.fetch(http, json, lat, lon)
            }
            // AQI backup — fill from WAQI when the user pasted a token
            // and the primary air-quality feed came back empty
            val filled = if (r != null && r.usAqi == null &&
                waqiKey.isNotBlank())
                Waqi.fetchAqi(http, json, lat, lon, waqiKey)
                    ?.let { r.copy(usAqi = it) } ?: r
            else r
            filled?.also {
                weatherCache = (lat to lon) to it
                writeJsonCache(weatherFile(lat, lon), WeatherReport.serializer(), it)
            }
        }

    private fun weatherFile(lat: Double, lon: Double) = "weather_${lat}_$lon.json"

    // ---------------- Earthquakes (USGS) ----------------

    @Volatile private var quakeListCache:
        Pair<Pair<Long, Long>, Pair<Long, List<Quake>>>? = null

    /** Most recent M4+ within ~800 km, past 7 days — cached 30 min per ~1°
     *  cell. null = quiet (or USGS unreachable). */
    suspend fun getRecentQuake(lat: Double, lon: Double): Quake? =
        getRecentQuakes(lat, lon).firstOrNull()

    /** Nearest M4+ within ~800 km over 7 days — the tile shows index 0, the
     *  detail sheet offers the rest. Same 30-min per-degree cache, also
     *  disk-backed (empty file = confidently quiet, same as memory). */
    suspend fun getRecentQuakes(lat: Double, lon: Double): List<Quake> =
        withContext(Dispatchers.IO) {
            val cell = (Math.round(lat)) to (Math.round(lon))
            val file = "quakes_${cell.first}_${cell.second}.json"
            val ser = ListSerializer(Quake.serializer())
            quakeListCache?.takeIf {
                it.first == cell &&
                    System.currentTimeMillis() - it.second.first < 30 * 60_000
            }?.second?.second
                ?: readJsonCache(file, 30 * 60_000, ser)?.also {
                    quakeListCache = cell to
                        (System.currentTimeMillis() to it)
                } ?: run {
                // EMSC mirrors USGS when the feed is down or says quiet —
                // quiet+quiet is a confident quiet; quiet+events catches
                // a silent outage either direction
                Usgs.fetchList(http, json, lat, lon)
                    .ifEmpty { Emsc.fetchList(http, json, lat, lon) }
                    .also {
                        quakeListCache = cell to
                            (System.currentTimeMillis() to it)
                        writeJsonCache(file, ser, it)
                    }
            }
        }

    // ---------------- Tropical systems (NHC) ----------------

    @Volatile private var stormCache: Pair<Long, List<Storm>>? = null

    /** Active tropical systems relevant to this station — same-basin storms
     *  plus anything within ~1,500 km, nearest first. NHC advisories cycle
     *  roughly every 3–6 h; a 30-min cache is plenty and keeps the feed off
     *  the hot path. Empty = quiet (or NHC unreachable). */
    suspend fun getStorms(lat: Double, lon: Double): List<Storm> =
        withContext(Dispatchers.IO) {
            val ser = ListSerializer(Storm.serializer())
            val all = stormCache?.takeIf {
                System.currentTimeMillis() - it.first < 30 * 60_000
            }?.second
                ?: readJsonCache("storms.json", 30 * 60_000, ser)?.also {
                    stormCache = System.currentTimeMillis() to it
                } ?: run {
                // NHC (Atlantic/E Pacific) + JTWC (W Pacific/Indian/S hemi) —
                // mostly disjoint, but JTWC sometimes issues a backup product
                // for an NHC-basin storm: same name within ~500 km means the
                // same system — keep NHC's richer record (pressure, watches)
                val nhc = Nhc.fetch(http, json)
                val jtwc = Jtwc.fetch(http, json).filter { j ->
                    nhc.none { n -> n.name.equals(j.name, true) &&
                        NoaaCoOps.distanceKm(n.lat, n.lon, j.lat, j.lon) < 500 }
                }
                (nhc + jtwc).also {
                    stormCache = System.currentTimeMillis() to it
                    writeJsonCache("storms.json", ser, it)
                }
            }
            Nhc.relevant(lat, lon, all)
        }

    // NHC forecast advisories cycle every ~6 h; tracks cache for an hour
    // keyed by storm + advisory number so a reissue refreshes the points.
    private val trackCache =
        java.util.concurrent.ConcurrentHashMap<String,
            Pair<Long, List<Nhc.TrackPoint>>>()

    /** Predicted center positions from the storm's TCM advisory — empty
     *  when the storm has no advisory link or the parse yields nothing. */
    suspend fun getStormTrack(storm: Storm): List<Nhc.TrackPoint> =
        withContext(Dispatchers.IO) {
            val key = "${storm.id}#${storm.advisoryNum}"
            trackCache[key]?.takeIf {
                System.currentTimeMillis() - it.first < 3600_000
            }?.second?.let { return@withContext it }
            (Nhc.fetchTrack(http, storm) ?: emptyList())
                .also { trackCache[key] = System.currentTimeMillis() to it }
        }

    // ---------------- Rocket launches (Launch Library 2) ----------------

    @Volatile private var launchCache: Pair<Long, List<RocketLaunch>>? = null

    /** Upcoming US-range launches — Vandenberg + Cape Canaveral/KSC.
     *  LL2's anonymous tier is ~15 req/hr; a 60-min cache keeps the
     *  Solunar card well under it. Empty = nothing scheduled or feed
     *  unreachable. */
    suspend fun getLaunches(): List<RocketLaunch> =
        withContext(Dispatchers.IO) {
            val ser = ListSerializer(RocketLaunch.serializer())
            launchCache?.takeIf {
                System.currentTimeMillis() - it.first < 60 * 60_000
            }?.second
                ?: readJsonCache("launches.json", 60 * 60_000, ser)?.also {
                    launchCache = System.currentTimeMillis() to it
                } ?: LaunchLibrary.fetch(http, json).also {
                launchCache = System.currentTimeMillis() to it
                writeJsonCache("launches.json", ser, it)
            }
        }

    // ---------------- Space weather (NOAA SWPC) ----------------

    @Volatile private var swpcCache: Pair<Long, SpaceWeather>? = null

    /** Kp/G-scale, 7-day flare log, 3-day outlook — SWPC updates the
     *  observed Kp every 3 h, so 30 min is more than fresh. */
    suspend fun getSpaceWeather(): SpaceWeather? =
        withContext(Dispatchers.IO) {
            val ser = SpaceWeather.serializer()
            swpcCache?.takeIf {
                System.currentTimeMillis() - it.first < 30 * 60_000
            }?.second?.let { return@withContext it }
            readJsonCache("spaceweather.json", 30 * 60_000, ser)?.let {
                swpcCache = System.currentTimeMillis() to it
                return@withContext it
            }
            Swpc.fetch(http, json)?.also {
                swpcCache = System.currentTimeMillis() to it
                writeJsonCache("spaceweather.json", ser, it)
            } ?: GfzKp.toSpaceWeather(http, json)?.also {
                // GFZ = Kp only — the card degrades to its Kp core
                swpcCache = System.currentTimeMillis() to it
                writeJsonCache("spaceweather.json", ser, it)
            } ?: swpcCache?.second
            // serve stale over nothing — memory first, then the disk copy
            // regardless of age (a Kp from yesterday beats an empty card)
            ?: readJsonCache("spaceweather.json", Long.MAX_VALUE, ser)?.also {
                swpcCache = System.currentTimeMillis() to it
            }
        }

    // ---------------- Weather Underground (Wonder Map) ----------------

    @Volatile private var pwsCache:
        Pair<Pair<Double, Double>, Pair<Long, List<Wunderground.PwsStation>>>? = null

    private fun wuKey() = wuApiKey.ifBlank { Wunderground.DEFAULT_KEY }

    /** Nearest personal weather stations — cached 10 min per ~2 km cell,
     *  disk-backed so the Wonder Map markers survive a process restart. */
    suspend fun getPwsStations(lat: Double, lon: Double): List<Wunderground.PwsStation> =
        withContext(Dispatchers.IO) {
            val cell = (Math.round(lat * 50) / 50.0) to (Math.round(lon * 50) / 50.0)
            val file = "pws_${cell.first}_${cell.second}.json"
            val ser = ListSerializer(Wunderground.PwsStation.serializer())
            pwsCache?.takeIf {
                it.first == cell &&
                    System.currentTimeMillis() - it.second.first < 10 * 60_000
            }?.second?.second
                ?: readJsonCache(file, 10 * 60_000, ser)?.also {
                    pwsCache = cell to (System.currentTimeMillis() to it)
                } ?: Wunderground.nearby(http, json, wuKey(), lat, lon)
                .also {
                    pwsCache = cell to (System.currentTimeMillis() to it)
                    writeJsonCache(file, ser, it)
                }
        }

    /** Current observations for a station. */
    suspend fun getPwsObs(stationId: String): Wunderground.PwsObs? =
        withContext(Dispatchers.IO) {
            Wunderground.current(http, json, wuKey(), stationId)
        }

    /** ~24 h sub-hourly samples for the station's sparkline. */
    suspend fun getPwsHistory(stationId: String): List<Wunderground.PwsObs> =
        withContext(Dispatchers.IO) {
            Wunderground.historyDay(http, json, wuKey(), stationId)
        }

    // PWS history tables — past days never change, so they cache hard;
    // rows touching today refresh every 10 min like the live obs.
    private val pwsDayCache =
        java.util.concurrent.ConcurrentHashMap<String,
            Pair<Long, Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>>>>()
    private val pwsRangeCache =
        java.util.concurrent.ConcurrentHashMap<String,
            Pair<Long, List<Wunderground.PwsDay>>>()

    private fun histTtl(endYmd: String): Long {
        val today = java.time.LocalDate.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
        return if (endYmd < today) 24 * 3600_000L else 10 * 60_000L
    }

    /** Daily summary + hourly breakdown for one local day ("yyyyMMdd"). */
    suspend fun getPwsDay(stationId: String, ymd: String):
        Pair<Wunderground.PwsDay?, List<Wunderground.PwsDay>> =
        withContext(Dispatchers.IO) {
            val k = "$stationId|$ymd"
            pwsDayCache[k]?.takeIf {
                System.currentTimeMillis() - it.first < histTtl(ymd)
            }?.second?.let { return@withContext it }
            (Wunderground.historyDaily(http, json, wuKey(), stationId, ymd, ymd)
                .firstOrNull()
                to Wunderground.historyHourly(http, json, wuKey(), stationId, ymd))
                .also { pwsDayCache[k] = System.currentTimeMillis() to it }
        }

    /** Daily aggregates across a range — chunked at the API's 32-day cap. */
    suspend fun getPwsDailyRange(stationId: String, startYmd: String,
        endYmd: String): List<Wunderground.PwsDay> =
        withContext(Dispatchers.IO) {
            val k = "$stationId|$startYmd|$endYmd"
            pwsRangeCache[k]?.takeIf {
                System.currentTimeMillis() - it.first < histTtl(endYmd)
            }?.second?.let { return@withContext it }
            Wunderground.historyDaily(http, json, wuKey(), stationId,
                startYmd, endYmd)
                .also { pwsRangeCache[k] = System.currentTimeMillis() to it }
        }

    /** Slippy-map tile (OSM base or RainViewer radar), disk-cached.
     *  Failed OSM tiles retry once through OpenTopoMap — base-map backup. */
    suspend fun loadTile(url: String, key: String): androidx.compose.ui.graphics.ImageBitmap? =
        withContext(Dispatchers.IO) {
            MapTiles.load(http, cacheDir, url, key)
                ?: if ("tile.openstreetmap.org" in url) {
                    val m = Regex("""/(\d+)/(\d+)/(\d+)\.png""")
                        .find(url) ?: return@withContext null
                    MapTiles.load(http, cacheDir,
                        MapTiles.topoUrl(
                            m.groupValues[1].toInt(),
                            m.groupValues[2].toInt(),
                            m.groupValues[3].toInt()),
                        "topo_$key")
                } else null
        }

    /** Latest RainViewer radar frame host+path; the "nexrad" sentinel
     *  falls back to NOAA's WMS layer when RainViewer is unreachable
     *  (callers branch on it when building tile URLs). */
    suspend fun loadRadarPath(): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            MapTiles.rainviewerPath(http) ?: ("nexrad" to "")
        }

    // ---------------- Tides ----------------

    private fun cacheFile(slug: String) = File(cacheDir, "tides_$slug.json")

    /**
     * Returns tide data for [slug] (or the selected location). Fetches when the
     * cache is stale or [forceRefresh]; falls back to stale cache on error.
     * Throws only when there is nothing cached at all.
     */
    /** NOAA CO-OPS prediction-station index for the Station Atlas. */
    suspend fun stationIndex(): List<NoaaCoOps.Station>? =
        withContext(Dispatchers.IO) { NoaaCoOps.stations(http, json, cacheDir) }

    suspend fun getTides(slug: String? = null, forceRefresh: Boolean = false,
        enrich: Boolean = true): TideData =
        withContext(Dispatchers.IO) {
            val loc = slug ?: selectedLocation.slug
            // memory cache first, then the disk cache — a restart within
            // the freshness window serves instantly with zero network
            val mem = cached?.takeIf { it.locationSlug == loc }
                ?: readCache(loc)

            val fresh = mem?.let { isFresh(it) } == true
            if (fresh && !forceRefresh) return@withContext mem!!.let {
                it.copy(locationName = nameFor(loc, it))
            }

            try {
                // geocoded no-tide places skip the provider chain entirely —
                // days carry synthesized sun/moon so astro screens still work
                val t0 = android.os.SystemClock.elapsedRealtime()
                var data = if (prefs.getBoolean("notides_$loc", false))
                    buildTideless(loc, mem) else fetchPrimary(loc, mem)
                val tPrimary = android.os.SystemClock.elapsedRealtime()
                if (enrich) {
                    // advisories + obs enrichment only need the coords — run
                    // them concurrently instead of stacking their latencies
                    val advDeferred = async { fetchAdvisories(data) }
                    val obsDeferred = async { fetchTemps(data) }
                    val tEnrichStart = android.os.SystemClock.elapsedRealtime()
                    val advisories = advDeferred.await()
                    val tAdv = android.os.SystemClock.elapsedRealtime()
                    val obs = obsDeferred.await()
                    val tEnrich = android.os.SystemClock.elapsedRealtime()
                    android.util.Log.i("TideRepo",
                        "getTides[$loc] primary=${tPrimary - t0}ms " +
                        "advisories=${tAdv - tEnrichStart}ms " +
                        "temps=${tEnrich - tAdv}ms")
                    if (advisories.isNotEmpty()) data = data.copy(advisories = advisories)
                    if (obs.waterTempC != null) data = data.copy(waterTempC = obs.waterTempC)
                    if (obs.airTempC != null) data = data.copy(airTempC = obs.airTempC)
                    if (obs.levelM != null) data = data.copy(
                        observedLevelM = obs.levelM,
                        observedAt = obs.levelAt,
                        observedStation = obs.levelStation)
                } else {
                    android.util.Log.i("TideRepo",
                        "getTides[$loc] primary=${tPrimary - t0}ms (enrich deferred)")
                }
                // scrape pages may lack fields the model has ("n/a" swell,
                // or a transiently-failed atmosphere block that fabricated
                // wind) — backfill gaps from the report (cached, usually
                // free) rather than leaving lanes empty while data exists.
                // The page's own weather table also stops ~48h out while
                // the report goes ~8d — append its 3-hourly periods beyond
                // the scraped span so wind/swell lanes cover the window.
                if (data.latitude != null && data.longitude != null) {
                    val lastW = data.weather.maxOfOrNull { it.startMillis } ?: 0L
                    val short = lastW < System.currentTimeMillis() +
                        96L * 3600_000
                    val gaps = data.weather.any {
                        it.swellHeightM == null || it.windSpeedKmh == null }
                    if (short || gaps) {
                        val w0 = android.os.SystemClock.elapsedRealtime()
                        val rep = runCatching {
                            getWeatherReport(data.latitude!!, data.longitude!!)
                        }.getOrNull()
                        android.util.Log.i("TideRepo",
                            "weather backfill=${android.os.SystemClock.elapsedRealtime() - w0}ms")
                        if (rep != null) {
                            val filled = fillWeather(data.weather, rep)
                            val last = filled.maxOfOrNull { it.startMillis }
                                ?: 0L
                            val extended = if (last > 0) {
                                filled + weatherPeriodsFromReport(rep)
                                    .filter { it.startMillis > last }
                            } else weatherPeriodsFromReport(rep)
                            data = data.copy(weather = extended)
                        }
                    }
                }
                cached = data
                cacheFile(loc).writeText(json.encodeToString(TideData.serializer(), data))
                // coords remembered per-slug — the Slackwater fallback needs
                // them even when the primary page is down
                if (data.latitude != null && data.longitude != null) {
                    prefs.edit().putString("coords_$loc",
                        "${data.latitude},${data.longitude}").apply()
                }
                lastRefreshError = null
                prefs.edit().remove("last_err").remove("last_err_at").apply()
                data
            } catch (e: Exception) {
                lastRefreshError = describeError(e)
                // persisted so failures in background paths (widget worker) can
                // be inspected after the fact, not just while the app is open
                prefs.edit()
                    .putString("last_err", lastRefreshError)
                    .putLong("last_err_at", System.currentTimeMillis())
                    .apply()
                val base = (mem ?: readCache(loc))?.let {
                    it.copy(locationName = nameFor(loc, it))
                }
                // tier 3: re-synthesize fresh extrema from the last good series
                // — the fitted constituents extrapolate cleanly ~30d out
                val estimated = base?.let { synthesizeFallback(it) }
                estimated ?: base ?: failoverCache(loc) ?: throw e
            }
        }

    /**
     * Post-paint enrichment for the interactive refresh path: advisories +
     * observed temps/level merge into [d] off the critical path, then the
     * memory and disk caches are updated so widgets and the next launch see
     * the enriched record. Callers paint [d] first and swap in the result —
     * a slow gauge/alert feed can no longer hold the tide chart hostage.
     */
    suspend fun enrichTides(d: TideData): TideData =
        withContext(Dispatchers.IO) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val advDeferred = async { fetchAdvisories(d) }
            val obsDeferred = async { fetchTemps(d) }
            val advisories = advDeferred.await()
            val obs = obsDeferred.await()
            var data = d
            if (advisories.isNotEmpty()) data = data.copy(advisories = advisories)
            if (obs.waterTempC != null) data = data.copy(waterTempC = obs.waterTempC)
            if (obs.airTempC != null) data = data.copy(airTempC = obs.airTempC)
            if (obs.levelM != null) data = data.copy(
                observedLevelM = obs.levelM,
                observedAt = obs.levelAt,
                observedStation = obs.levelStation)
            android.util.Log.i("TideRepo",
                "enrichTides[${d.locationSlug}] took " +
                "${android.os.SystemClock.elapsedRealtime() - t0}ms")
            if (data != d) {
                if (cached?.locationSlug == data.locationSlug) cached = data
                runCatching {
                    cacheFile(data.locationSlug).writeText(
                        json.encodeToString(TideData.serializer(), data))
                }
            }
            data
        }

    /**
     * Last resort when the network is down AND this slug was never cached:
     * serve the geographically nearest *cached* station instead of an
     * error screen. Position comes from the requested place's remembered
     * coords, then the phone's last GPS fix (hardware — works offline).
     * Clearly labeled: the banner says which station's cache was served
     * and how far away it is.
     */
    private fun failoverCache(loc: String): TideData? {
        val pos = positionFor(loc) ?: return null
        val files = cacheDir.listFiles { f ->
            f.name.startsWith("tides_") && f.name.endsWith(".json") }
            ?: return null
        var bestSlug: String? = null
        var bestKm = Double.MAX_VALUE
        for (f in files) {
            val slug = f.name.removePrefix("tides_").removeSuffix(".json")
            if (slug == loc) continue
            val (slat, slon) = rememberedCoords(slug) ?: continue
            val km = NoaaCoOps.distanceKm(pos.first, pos.second, slat, slon)
            if (km < bestKm) { bestKm = km; bestSlug = slug }
        }
        // beyond ~300 km a different station's tidal regime is a different
        // tide — an honest "no data" beats a confidently wrong curve
        val slug = bestSlug?.takeIf { bestKm <= 300.0 } ?: return null
        val data = runCatching {
            json.decodeFromString(TideData.serializer(),
                cacheFile(slug).readText())
        }.getOrNull() ?: return null
        val km = bestKm.toInt()
        lastRefreshError = "Offline — showing the nearest cached station " +
            "(${km} km away)"
        return data.copy(
            locationName = "${data.locationName} · ${km} km away")
    }

    /** lat/lon for a slug: remembered per-slug prefs, else the last GPS
     *  fix (passive read — no network needed). */
    private fun positionFor(loc: String): Pair<Double, Double>? {
        rememberedCoords(loc)?.let { return it }
        return runCatching {
            val granted = androidx.core.content.ContextCompat
                .checkSelfPermission(appContext,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED ||
                androidx.core.content.ContextCompat
                    .checkSelfPermission(appContext,
                        android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return@runCatching null
            val lm = appContext.getSystemService(
                Context.LOCATION_SERVICE) as android.location.LocationManager
            val l = lm.getProviders(true).firstNotNullOfOrNull {
                runCatching { lm.getLastKnownLocation(it) }.getOrNull()
            } ?: return@runCatching null
            l.latitude to l.longitude
        }.getOrNull()
    }

    /** "lat,lon" remembered for [slug] during its last successful fetch. */
    private fun rememberedCoords(slug: String): Pair<Double, Double>? =
        prefs.getString("coords_$slug", null)?.split(",")
            ?.let { p ->
                val a = p.getOrNull(0)?.toDoubleOrNull()
                val b = p.getOrNull(1)?.toDoubleOrNull()
                if (a != null && b != null) a to b else null
            }

    /** File-age freshness for the silent background sync — a saved
     *  location's cache is re-fetched about twice a day while online. */
    fun cacheNeedsSync(slug: String): Boolean {
        val f = cacheFile(slug)
        return !f.exists() ||
            System.currentTimeMillis() - f.lastModified() > 12 * 3600_000L
    }

    /**
     * Multi-source primary fetch. The user's `tideSource` preference picks
     * the starting provider; every remaining source follows in coverage
     * order, so a preferred source degrades gracefully instead of failing.
     * Chain terminus: harmonic estimate → stale cache (in [getTides]).
     */
    private fun fetchPrimary(loc: String, mem: TideData?): TideData {
        // Atlas-saved stations carry a "noaa-" slug — the tide-forecast
        // scrape can't serve them, so start at CO-OPS directly
        val order = if (loc.startsWith("noaa-")) when (tideSource) {
            "slackwater" -> listOf("slackwater", "noaa", "ukho", "stormglass")
            "ukho" -> listOf("ukho", "noaa", "slackwater", "stormglass")
            else -> listOf("noaa", "slackwater", "ukho", "stormglass")
        } else when (tideSource) {
            "noaa" -> listOf("noaa", "forecast", "slackwater", "ukho", "stormglass")
            "ukho" -> listOf("ukho", "noaa", "slackwater", "forecast", "stormglass")
            "slackwater" -> listOf("slackwater", "noaa", "forecast", "ukho", "stormglass")
            "forecast" -> listOf("forecast", "slackwater", "noaa", "ukho", "stormglass")
            else -> listOf("forecast", "noaa", "slackwater", "ukho", "stormglass")
        }
        var firstErr: Exception? = null
        for (src in order) {
            val s0 = android.os.SystemClock.elapsedRealtime()
            val d = try {
                when (src) {
                    "forecast" -> fetchTideForecast(loc)
                    "noaa" -> fetchNoaa(loc, mem)
                    "slackwater" -> fetchSlackwater(loc, mem)
                    "ukho" -> fetchUkho(loc, mem)
                    "stormglass" -> fetchStormglass(loc, mem)
                    else -> null
                }
            } catch (e: Exception) {
                android.util.Log.w("TideRepo", "tide source '$src' failed", e)
                if (firstErr == null) firstErr = e
                null
            }
            val dt = android.os.SystemClock.elapsedRealtime() - s0
            if (d != null) {
                android.util.Log.i("TideRepo",
                    "tide source '$src' OK in ${dt}ms")
                return d
            }
            android.util.Log.i("TideRepo",
                "tide source '$src' gave up after ${dt}ms")
        }
        throw firstErr ?: TideParseException(
            "no tide source could serve $loc")
    }

    /**
     * A geocoded place with no tide coverage — no provider can serve it, so
     * the data carries synthesized sun/moon days (the same NOAA equations
     * the Slackwater tier uses), Open-Meteo weather, and zero events.
     * [TideData.hasTides] hides every tide surface downstream rather than
     * rendering empty shells; advisories/temps enrich normally via coords.
     */
    private fun buildTideless(loc: String, mem: TideData?): TideData {
        val coords = coordsFor(loc, mem)
            ?: throw java.io.IOException("no stored coordinates for $loc")
        val (lat, lon) = coords
        val zone = prefs.getString("tz_$loc", null)
            ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
            ?: java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        // one day of lookback so "yesterday" still pages; ~5 weeks forward
        // matches the prediction sources' horizon. Sun/moon are computed
        // under the zone's offset *on that date* — a fixed offset would
        // land synthesized times an hour wrong across a DST boundary.
        val days = (-1L..34L).map { d ->
            val date = today.plusDays(d)
            val offset = zone.rules.getOffset(
                date.atTime(12, 0).atZone(zone).toInstant())
            val sunrise = SolarMath.sunTime(date, lat, lon,
                SolarMath.ZENITH_SUN, true, offset)
            val sunset = SolarMath.sunTime(date, lat, lon,
                SolarMath.ZENITH_SUN, false, offset)
            val (mr, ms) = SolarMath.moonTimes(date, lat, lon, offset)
            val age = SolarMath.lunarAge(date)
            DayTides(
                date = date.toString(),
                events = emptyList(),
                sunrise = sunrise?.let {
                    date.atTime(it).toEpochSecond(offset) * 1000 },
                sunset = sunset?.let {
                    date.atTime(it).toEpochSecond(offset) * 1000 },
                moonrise = mr, moonset = ms,
                moonPhase = MoonPhase.fromAge(age),
                moonIllumination = MoonPhase.illumFromAge(age),
                moonAgeDays = age.toInt(),
            )
        }
        return TideData(
            locationSlug = loc,
            locationName = nameFor(loc, mem),
            utcOffsetHours = zone.rules.getOffset(
                java.time.Instant.now()).totalSeconds / 3600.0,
            fetchedAt = System.currentTimeMillis(),
            days = days,
            weather = weatherPeriodsFromReport(
                OpenMeteo.fetch(http, json, lat, lon)),
            latitude = lat,
            longitude = lon,
            source = "Open-Meteo",
            tzId = zone.id,
        )
    }

    /** The tide-forecast.com scrape — rich table with sun/moon/weather. */
    private fun fetchTideForecast(loc: String): TideData {
        val html = fetch("https://www.tide-forecast.com/locations/$loc/tides/latest")
        val parsed = TideParser.parseTides(html, loc)
        if (parsed.days.isEmpty()) throw TideParseException(
            "tide-forecast.com page yielded no tide days — site format may have changed")
        return parsed
    }

    /** Weather for a tide source's coordinates, run through the same
     *  cached provider chain as the Forecast card — downstream can't tell
     *  which source served the tides, and a refresh fetches once total. */
    private fun liveWeather(coords: Pair<Double, Double>) =
        weatherPeriodsFromReport(
            weatherReport(coords.first, coords.second))

    /** NOAA CO-OPS hilo predictions at the nearest prediction station
     *  (≤200 km — beyond that the tidal regime can differ). */
    private fun fetchNoaa(loc: String, mem: TideData?): TideData? {
        val coords = coordsFor(loc, mem) ?: run {
            android.util.Log.i("TideRepo", "noaa: no coords for $loc")
            return null
        }
        val station = NoaaCoOps.nearest(http, json, cacheDir,
            coords.first, coords.second, predictions = true) ?: run {
            android.util.Log.i("TideRepo", "noaa: no station near $coords")
            return null
        }
        val now = System.currentTimeMillis()
        val r = NoaaCoOps.fetchExtremes(http, json, station,
            NoaaCoOps.stationDistanceKm(station, coords.first, coords.second),
            now - 48L * 3600_000, now + 31L * 24 * 3600_000) ?: run {
            android.util.Log.i("TideRepo", "noaa: extremes fetch failed for ${station.id}")
            return null
        }
        return NoaaCoOps.toTideData(r, loc,
            nameFor(loc, mem),
            coords.first, coords.second,
            weather = liveWeather(coords),
        )
    }

    /** Slackwater/openwaters.io harmonic extremes nearest the coordinates. */
    private fun fetchSlackwater(loc: String, mem: TideData?): TideData? {
        val coords = coordsFor(loc, mem) ?: return null
        val now = System.currentTimeMillis()
        val r = Slackwater.fetchExtremes(http, json,
            coords.first, coords.second,
            now - 48L * 3600_000, now + 31L * 24 * 3600_000) ?: return null
        return Slackwater.toTideData(
            r, loc,
            nameFor(loc, mem),
            coords.first, coords.second,
            weather = liveWeather(coords),
        )
    }

    /** Stormglass modeled extremes — worldwide key-based backup, only
     *  attempted when the user has pasted a key. Free tier ≈10 req/day:
     *  one call covers 14 days of extrema. */
    private fun fetchStormglass(loc: String, mem: TideData?): TideData? {
        val key = sgApiKey
        if (key.isBlank()) return null
        val coords = coordsFor(loc, mem) ?: return null
        val events = Stormglass.fetchExtremes(http, json,
            coords.first, coords.second, key) ?: return null
        val zone = NoaaCoOps.zoneIdFor(null, coords.second)
        return extremesToTideData(events, zone, loc,
            nameFor(loc, mem),
            coords.first, coords.second,
            source = "Stormglass",
            weather = liveWeather(coords),
        )
    }

    /** UKHO Admiralty — only attempted when the user has pasted a key. */
    private fun fetchUkho(loc: String, mem: TideData?): TideData? {
        val key = ukhoApiKey
        if (key.isBlank()) return null
        val coords = coordsFor(loc, mem) ?: return null
        val station = UkhoAdmiralty.nearest(http, json, cacheDir,
            coords.first, coords.second, key) ?: return null
        val events = UkhoAdmiralty.fetchExtremes(http, json, station.id, key)
            ?: return null
        val zone = if ((station.state ?: "").contains("United Kingdom", true))
            java.time.ZoneId.of("Europe/London")
        else NoaaCoOps.zoneIdFor(station.state, station.lon)
        return extremesToTideData(events, zone, loc,
            nameFor(loc, mem),
            coords.first, coords.second,
            source = "UKHO ${station.name}",
            weather = liveWeather(coords),
        )
    }

    // ---------------- Year series ----------------

    private var yearCache: Pair<String, Pair<Long, YearSeries>>? = null

    /**
     * 365 days of daily low→high envelopes for the Year chart and the
     * Tables "1 Year" view. Prefers real predictions — NOAA hilo serves a
     * full year, Slackwater constituents extrapolate indefinitely — and
     * falls back to the on-device harmonic fit when neither can serve.
     */
    suspend fun getYearSeries(data: TideData): YearSeries? =
        withContext(Dispatchers.IO) {
            val key = data.locationSlug
            yearCache?.takeIf {
                it.first == key &&
                    System.currentTimeMillis() - it.second.first < 30 * 60_000
            }?.second?.second?.let { return@withContext it }

            val offset = java.time.ZoneOffset.ofTotalSeconds(
                (data.utcOffsetHours * 3600).toInt())
            val today = java.time.LocalDate.now(offset)
            val startMs = today.atStartOfDay().toInstant(offset).toEpochMilli()
            val endMs = today.plusDays(365).atStartOfDay()
                .toInstant(offset).toEpochMilli()
            val lat = data.latitude
            val lon = data.longitude

            fun fromEvents(events: List<TideEvent>, zone: java.time.ZoneId,
                           source: String): YearSeries =
                YearSeries(eventsToYearDays(events, zone, today), source,
                    estimated = false)

            var series: YearSeries? = null
            if (lat != null && lon != null) {
                // NOAA real year of hilo predictions (≤200 km gate applies)
                val st = NoaaCoOps.nearest(http, json, cacheDir, lat, lon,
                    predictions = true)
                if (st != null) {
                    NoaaCoOps.fetchExtremes(http, json, st,
                        NoaaCoOps.stationDistanceKm(st, lat, lon),
                        startMs, endMs)?.let { r ->
                        series = fromEvents(r.events, r.zone,
                            "NOAA ${st.name}")
                    }
                }
                // Slackwater constituents — arbitrary range
                if (series == null) {
                    Slackwater.fetchExtremes(http, json, lat, lon,
                        startMs, endMs)?.let { r ->
                        val zone = runCatching {
                            r.stationTzId?.let { java.time.ZoneId.of(it) }
                        }.getOrNull() ?: java.time.ZoneId.ofOffset("UTC", offset)
                        series = fromEvents(r.events, zone,
                            "Slackwater ${r.stationName}")
                    }
                }
            }
            // last resort: the on-device harmonic fit of the 30-day series
            if (series == null) {
                series = HarmonicFit.fit(data.allEvents)?.let { m ->
                    YearSeries((0 until 365).map { i ->
                        val d = today.plusDays(i.toLong())
                        val r = m.dayRange(d.atStartOfDay()
                            .toInstant(offset).toEpochMilli())
                        YearDay(d.toString(), r.first, r.second, real = false)
                    }, "Estimate", estimated = true)
                }
            }
            series?.also { yearCache = key to (System.currentTimeMillis() to it) }
            series
        }

    // ---------------- Past days ----------------

    private var pastCache:
        Pair<String, Pair<Long, TideData>>? = null

    /**
     * The [count] days immediately before [data]'s table as a full
     * [TideData] — real NOAA hilo predictions (the API serves any date
     * range) or Slackwater constituents, never estimates dressed as
     * history. The returned data carries `source`/`estimated` so the UI
     * can label it; sun/moon fields are SolarMath truth. Null when no
     * source can reach this location.
     */
    suspend fun getPastDays(data: TideData, count: Int = 14): TideData? =
        withContext(Dispatchers.IO) {
            val key = "${data.locationSlug}|$count|${data.fetchedAt / 3600_000}"
            pastCache?.takeIf {
                it.first == key &&
                    System.currentTimeMillis() - it.second.first < 6 * 3600_000L
            }?.second?.second?.let { return@withContext it }

            val lat = data.latitude ?: return@withContext null
            val lon = data.longitude ?: return@withContext null
            val locName = data.locationName.ifBlank { data.locationSlug }
            // stop where the live table starts — no duplicated day cards
            val firstDay = data.days.minOfOrNull { it.date }
                ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                ?: java.time.LocalDate.now()
            val zone = java.time.ZoneOffset.ofTotalSeconds(
                (data.utcOffsetHours * 3600).toInt())
            val endMs = firstDay.atStartOfDay().toInstant(zone).toEpochMilli() - 1
            val startMs = firstDay.minusDays(count.toLong())
                .atStartOfDay().toInstant(zone).toEpochMilli()
            if (endMs <= startMs) return@withContext null

            var past: TideData? = null
            // NOAA hilo — official past predictions, same station as live
            NoaaCoOps.nearest(http, json, cacheDir, lat, lon,
                predictions = true)?.let { st ->
                NoaaCoOps.fetchExtremes(http, json, st,
                    NoaaCoOps.stationDistanceKm(st, lat, lon),
                    startMs, endMs)?.let { r ->
                    past = extremesToTideData(r.events, r.zone,
                        data.locationSlug, locName, lat, lon,
                        source = "NOAA ${r.station.name}")
                }
            }
            if (past == null) {
                Slackwater.fetchExtremes(http, json, lat, lon,
                    startMs, endMs)?.let { r ->
                    past = Slackwater.toTideData(r, data.locationSlug,
                        locName, lat, lon)
                }
            }
            // last resort — the harmonic fit extrapolates backward too
            if (past == null) {
                past = HarmonicFit.fit(data.allEvents)?.let { m ->
                    val evs = m.extrema(startMs, endMs)
                    if (evs.isEmpty()) null else extremesToTideData(evs,
                        java.time.ZoneId.ofOffset("UTC", zone),
                        data.locationSlug, locName, lat, lon,
                        source = "Estimate").copy(estimated = true)
                }
            }
            past?.also {
                pastCache = key to (System.currentTimeMillis() to it) }
        }

    /** Last-known station coordinates: live data → cached file → prefs. */
    private fun coordsFor(loc: String, mem: TideData?): Pair<Double, Double>? {
        mem?.let { if (it.latitude != null && it.longitude != null)
            return it.latitude!! to it.longitude!! }
        prefs.getString("coords_$loc", null)?.let { s ->
            val p = s.split(",")
            val lat = p.getOrNull(0)?.toDoubleOrNull()
            val lon = p.getOrNull(1)?.toDoubleOrNull()
            if (lat != null && lon != null) return lat to lon
        }
        return readCache(loc)?.let {
            if (it.latitude != null && it.longitude != null)
                it.latitude!! to it.longitude!! else null
        }
    }

    /**
     * Tier 3 (offline): refit the last good event series and synthesize the
     * next 30 days of extrema on-device. Sun times come from SolarMath; moon
     * phase/age extrapolate from the cached table's last known age. Everything
     * downstream reads [TideData.estimated] and labels accordingly.
     */
    private fun synthesizeFallback(base: TideData): TideData? {
        val model = HarmonicFit.fit(base.allEvents) ?: return null
        val now = System.currentTimeMillis()
        val events = model.extrema(now - 48L * 3600_000, now + 31L * 24 * 3600_000)
        if (events.size < 4) return null
        val offset = java.time.ZoneOffset.ofTotalSeconds(
            (base.utcOffsetHours * 3600).toInt())
        val lat = base.latitude ?: return null
        val lon = base.longitude ?: return null

        // moon age anchor — extrapolate ~1 day/day from the last table entry
        val anchor = base.days.lastOrNull { it.moonAgeDays != null }
        val anchorDate = anchor?.let {
            runCatching { java.time.LocalDate.parse(it.date) }.getOrNull()
        }

        val byDay = events.groupBy {
            java.time.Instant.ofEpochMilli(it.epochMillis)
                .atOffset(offset).toLocalDate()
        }
        val days = byDay.entries.sortedBy { it.key }.map { (date, evs) ->
            val sr = SolarMath.sunTime(date, lat, lon,
                SolarMath.ZENITH_SUN, true, offset)
            val ss = SolarMath.sunTime(date, lat, lon,
                SolarMath.ZENITH_SUN, false, offset)
            val age = anchorDate?.let { a ->
                val d = java.time.temporal.ChronoUnit.DAYS.between(a, date)
                ((anchor!!.moonAgeDays!! + d) % 29.53 + 29.53) % 29.53
            }
            val (mr, ms) = SolarMath.moonTimes(date, lat, lon, offset)
            DayTides(
                date = date.toString(),
                events = evs,
                sunrise = sr?.let { date.atTime(it).toEpochSecond(offset) * 1000 },
                sunset = ss?.let { date.atTime(it).toEpochSecond(offset) * 1000 },
                moonrise = mr,
                moonset = ms,
                moonPhase = age?.let { MoonPhase.fromAge(it) },
                moonIllumination = age?.let { MoonPhase.illumFromAge(it) },
                moonAgeDays = age?.toInt(),
            )
        }
        return base.copy(
            days = days,
            weather = emptyList(),
            advisories = emptyList(),
            fetchedAt = now,
            source = "Estimate",
            estimated = true,
        )
    }

    /** Open-Meteo hourly → WeatherPeriod cells so the strip survives a
     *  tide-source fallback (the page's own weather table is unavailable). */
    private fun weatherPeriodsFromReport(r: WeatherReport?): List<WeatherPeriod> {
        r ?: return emptyList()
        return r.hourly.filterIndexed { i, _ -> i % 3 == 0 }.map { h ->
            WeatherPeriod(
                startMillis = h.millis,
                durationSeconds = 3 * 3600,
                summary = cloudSummary(h.cloudCover),
                windSpeedKmh = h.windKmh,
                windAngleDeg = h.windDirDeg,
                swellHeightM = h.swellHeightM,
                swellPeriodS = h.swellPeriodS ?: 0.0,
                swellDirection = h.swellDirDeg?.let { swellCompass(it) } ?: "",
            )
        }
    }

    /** Fill WeatherPeriod fields the tide page left unset — nearest report
     *  hour within the 3-hourly period stride. Never overwrites values the
     *  source itself provided. */
    private fun fillWeather(periods: List<WeatherPeriod>, rep: WeatherReport):
        List<WeatherPeriod> {
        if (rep.hourly.isEmpty()) return periods
        return periods.map { p ->
            val h = rep.hourly.minByOrNull {
                kotlin.math.abs(it.millis - p.startMillis) }
                ?: return@map p
            if (kotlin.math.abs(h.millis - p.startMillis) > 3 * 3600_000)
                return@map p
            val cloudSum = cloudSummary(h.cloudCover)
            p.copy(
                summary = if (p.summary.isBlank()) cloudSum else p.summary,
                windSpeedKmh = p.windSpeedKmh ?: h.windKmh,
                windAngleDeg = p.windAngleDeg ?: h.windDirDeg,
                swellHeightM = p.swellHeightM ?: h.swellHeightM,
                swellPeriodS = if (p.swellHeightM == null)
                    h.swellPeriodS ?: p.swellPeriodS else p.swellPeriodS,
                swellDirection = if (p.swellDirection.isBlank() ||
                    p.swellDirection == "n/a")
                    h.swellDirDeg?.let { swellCompass(it) } ?: p.swellDirection
                else p.swellDirection,
            )
        }
    }

    private fun cloudSummary(cc: Int?): String = when {
        cc == null -> ""
        cc >= 85 -> "Overcast"
        cc >= 60 -> "Cloudy"
        cc >= 25 -> "Partly Cloudy"
        else -> "Clear"
    }

    /** Degrees → 16-point compass text for WeatherPeriod.swellDirection —
     *  kept local since the data layer can't reach ui.Format. */
    private fun swellCompass(deg: Double): String {
        val dirs = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        return dirs[(((deg % 360 + 360) % 360) / 22.5).toInt() % 16]
    }

    /**
     * Short human-readable reason a refresh served stale cache. Kept terse —
     * the app-bar subtitle and widget staleness marker show it verbatim.
     * Data Saver (restricted background data) blocks background fetches on
     * metered networks, so it is checked first when it is the policy on.
     */
    private fun describeError(e: Exception): String = when {
        e is TideParseException -> "Tide source format changed"
        // an HTTP response means the network worked — the server refused
        e is java.io.IOException && e.message?.startsWith("HTTP") == true ->
            "Tide source error (${e.message!!.substringBefore(" for ")})"
        // transport failures under Data Saver mean background data is blocked
        backgroundDataRestricted() -> "Data Saver blocking updates"
        e is java.net.UnknownHostException -> "No connection"
        e is java.net.SocketTimeoutException -> "Connection timed out"
        e is javax.net.ssl.SSLException -> "Secure connection failed"
        else -> "No connection"
    }

    /** True when Android Data Saver is blocking this app's background data —
     *  the usual cause of widgets refreshing on Wi-Fi but not on cellular. */
    fun backgroundDataRestricted(): Boolean = runCatching {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
        cm.restrictBackgroundStatus ==
            android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }.getOrDefault(false)

    /**
     * Active weather/disaster alerts at the station — NWS for US points,
     * MET Norway where covered (Europe), GDACS worldwide for disaster-level
     * events. Failures degrade to no advisories (never blocks tides).
     */
    private fun fetchAdvisories(d: TideData): List<Advisory> {
        val lat = d.latitude ?: return emptyList()
        val lon = d.longitude ?: return emptyList()
        return runCatching { WeatherAlerts.fetch(http, json, lat, lon) }
            .getOrDefault(emptyList())
    }

    /**
     * Latest water/air temperature from the nearest NOAA CO-OPS station —
     * US coverage only; non-US points and all failures return nulls.
     * Returns (waterTempC, airTempC).
     */
    /** Real-gauge extras the nearest CO-OPS water-levels station can supply —
     *  temps plus the measured water level itself (meters, MLLW — same datum
     *  as the predictions, so the residual is a real surge signal). */
    private class ObsEnrichment(
        val waterTempC: Double?, val airTempC: Double?,
        val levelM: Double?, val levelAt: Long, val levelStation: String?,
    )

    /**
     * Nearest CO-OPS water-levels station → measured temps + water level.
     * (The mdapi geo-params are ignored, so the cached index is filtered
     * client-side.) US coverage only; failures return all-nulls.
     */
    private fun fetchNoaaObs(d: TideData): ObsEnrichment {
        val lat = d.latitude ?: return ObsEnrichment(null, null, null, 0, null)
        val lon = d.longitude ?: return ObsEnrichment(null, null, null, 0, null)
        return runCatching {
            val station = NoaaCoOps.nearest(http, json, cacheDir,
                lat, lon, predictions = false)
                ?: return@runCatching ObsEnrichment(null, null, null, 0, null)
            val water = NoaaCoOps.latestObservation(
                http, json, station.id, "water_temperature")
            val air = NoaaCoOps.latestObservation(
                http, json, station.id, "air_temperature")
            // Water level is a local phenomenon — a gauge in another tidal
            // regime (>~250 km) would paint a meaningless "measured" number
            // against this location's predictions. Temps stay regional.
            val km = NoaaCoOps.stationDistanceKm(station, lat, lon)
            val level = if (km <= 250.0)
                NoaaCoOps.latestWaterLevel(http, json, station.id) else null
            ObsEnrichment(water, air,
                level?.first, level?.second ?: 0,
                if (level != null) station.name else null)
        }.getOrDefault(ObsEnrichment(null, null, null, 0, null))
    }

    /**
     * Hourly observed water levels (millis, meters-MLLW) from the nearest
     * CO-OPS gauge within ~250 km — the surge/setup overlay for the Charts
     * tab. US coverage only; null elsewhere, offline, or on failure. Only
     * meaningful against NOAA-datum predictions, so callers should gate on
     * the same NOAA source check the single-point residual uses.
     */
    suspend fun observedSeries(d: TideData): List<Pair<Long, Double>>? =
        withContext(Dispatchers.IO) {
            val lat = d.latitude ?: return@withContext null
            val lon = d.longitude ?: return@withContext null
            runCatching {
                val station = NoaaCoOps.nearest(http, json, cacheDir,
                    lat, lon, predictions = false) ?: return@runCatching null
                if (NoaaCoOps.stationDistanceKm(station, lat, lon) > 250.0)
                    return@runCatching null
                NoaaCoOps.waterLevelSeries(http, json, station.id)
            }.getOrNull()
        }

    /**
     * Slack / max-flood / max-ebb predictions from the nearest CO-OPS
     * current station within ~50 km, covering the next 3 days. US coastal
     * coverage only; null elsewhere or on failure — a null just means the
     * Currents card stays hidden. Events are instants; display uses the
     * tide location's zone (a currents station this near the tide station
     * shares its wall clock in practice).
     */
    suspend fun getCurrents(d: TideData): Pair<String, List<CurrentEvent>>? =
        withContext(Dispatchers.IO) {
            val lat = d.latitude ?: return@withContext null
            val lon = d.longitude ?: return@withContext null
            runCatching {
                val (station, km) = NoaaCoOps.nearestCurrent(
                    http, json, cacheDir, lat, lon) ?: return@runCatching null
                val now = System.currentTimeMillis()
                val events = NoaaCoOps.fetchCurrents(http, json, station,
                    now - 12 * 3600_000L, now + 3 * 24 * 3600_000L)
                    ?: return@runCatching null
                "${station.name} · ${km.roundToInt()} km away" to events
            }.getOrNull()
        }

    /**
     * Fill whichever temps the coastal stations lack: AWC airport METAR for
     * measured air temperature (global), then Open-Meteo's model for the
     * rest. The observed water level rides along untouched.
     */
    private fun fetchTemps(d: TideData): ObsEnrichment {
        val obs = fetchNoaaObs(d)
        var water = obs.waterTempC
        var air = obs.airTempC
        val lat = d.latitude
            ?: return obs
        val lon = d.longitude
            ?: return obs
        // NDBC buoys — measured water/air temps beyond CO-OPS coverage
        if (water == null || air == null) {
            Ndbc.fetchObs(http, json, cacheDir, lat, lon)?.let { b ->
                if (water == null) water = b.waterC
                if (air == null) air = b.airC
            }
        }
        if (air == null) {
            air = Awc.nearest(http, json, lat, lon)?.tempC
        }
        if (water == null || air == null) {
            // the shared cached chain — not a second direct Open-Meteo call
            val r = weatherReport(lat, lon)
            if (water == null) water = r?.waterTempC
            if (air == null) air = r?.airTempC
        }
        return ObsEnrichment(water, air, obs.levelM, obs.levelAt,
            obs.levelStation)
    }


    private fun isFresh(d: TideData): Boolean {
        if (System.currentTimeMillis() - d.fetchedAt > MAX_CACHE_AGE_MS) return false
        // require coverage of at least the next 12 h
        val last = d.allEvents.lastOrNull()?.epochMillis ?: return false
        return last > System.currentTimeMillis() + 12 * 3600_000
    }

    private fun readCache(slug: String): TideData? = runCatching {
        val f = cacheFile(slug)
        if (!f.exists()) return null
        json.decodeFromString(TideData.serializer(), f.readText()).also { cached = it }
    }.getOrNull()

    /** Disk cache for [slug], warmed into memory — the VM's instant-paint
     *  path on cold start / location switch. May be stale; the caller
     *  always follows with a real refresh. */
    suspend fun peekDiskCache(slug: String): TideData? =
        withContext(Dispatchers.IO) {
            readCache(slug)?.let { it.copy(locationName = nameFor(slug, it)) }
        }

    /**
     * True when this slug has a cached tide series — the harmonic fallback
     * can re-synthesize from it, so tides keep working offline. Unlike
     * [readCache] this does NOT touch the in-memory `cached` field.
     */
    fun hasOfflineData(slug: String): Boolean = runCatching {
        val f = cacheFile(slug)
        f.exists() && json.decodeFromString(
            TideData.serializer(), f.readText()).hasTides
    }.getOrDefault(false)

    // ---------------- Location index ----------------

    private fun indexFile() = File(cacheDir, "location_index.json")
    private val indexSerializer =
        MapSerializer(String.serializer(), ListSerializer(String.serializer()))

    private fun countriesFile() = File(cacheDir, "countries.txt")

    /** Countries with continent grouping (parsed from the /countries headers). */
    suspend fun getCountries(refresh: Boolean = false): List<CountryEntry> =
        withContext(Dispatchers.IO) {
            val f = countriesFile()
            if (!refresh && f.exists()) {
                val cached = f.readLines().mapNotNull {
                    val p = it.split('|')
                    when (p.size) {
                        // legacy lines were "path|name" — no continent yet
                        2 -> CountryEntry(p[1], p[0])
                        in 3..Int.MAX_VALUE -> CountryEntry(p[1], p[0], p[2])
                        else -> null
                    }
                }
                // an all-continent-less cache is the legacy format — refetch
                // once so the picker can group properly
                if (cached.isNotEmpty() &&
                    cached.any { it.continent.isNotBlank() })
                    return@withContext cached
            }
            val html = fetch("https://www.tide-forecast.com/countries")
            TideParser.parseCountries(html).also { list ->
                f.writeText(list.joinToString("\n") {
                    "${it.path}|${it.name}|${it.continent}"
                })
            }
        }

    /**
     * Locations for [countryPath] (e.g. "Mexico"). The bare country page only
     * lists ~10 locations; `?top100=yes` returns up to 100. Index entries that
     * end in `/regions` (US, Canada, Australia, Russia) 404 — strip the suffix.
     */
    suspend fun getLocations(countryPath: String): List<TideLocation> = withContext(Dispatchers.IO) {
        val base = countryPath.removeSuffix("/regions")
        val index = readIndex() ?: mutableMapOf()
        index[base]?.let { slugs ->
            return@withContext slugs.map { slug ->
                TideLocation(slug, prettyName(slug), base)
            }
        }
        val html = fetch("https://www.tide-forecast.com/countries/$base?top100=yes")
        val locs = TideParser.parseLocations(html, base)
        index[base] = locs.map { it.slug }
        indexFile().writeText(json.encodeToString(indexSerializer, index))
        locs
    }

    /**
     * Site search: POST /locations/catch redirects to the best-matching
     * location page. Returns the resolved location after verifying the page
     * actually parses (the search sometimes redirects to dead/404 slugs).
     */
    suspend fun searchLocation(query: String): TideLocation = withContext(Dispatchers.IO) {
        val body = okhttp3.FormBody.Builder()
            .add("query", query)
            .add("action", "save")
            .build()
        val req = Request.Builder()
            .url("https://www.tide-forecast.com/locations/catch")
            .post(body)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36")
            .build()
        http.newCall(req).execute().use { resp ->
            val url = resp.request.url.toString()
            val loc = locationFromUrl(url)
                ?: throw java.io.IOException("No location found for \"$query\"")
            // verify the page has usable tide data (search can hit dead slugs)
            val html = fetch(loc.url)
            val parsed = TideParser.parseTides(html, loc.slug)
            if (parsed.days.isEmpty())
                throw java.io.IOException("No tide data for \"$query\"")
            loc.copy(name = TideParser.cleanPlaceName(parsed.locationName)
                .substringBefore(",").trim())
        }
    }

    /**
     * The site's own autocomplete feed — multi-result, keyless. Returns
     * `[['id','name','country'],…]` as a JS literal (single-quoted); taps
     * resolve a row's name through [searchLocation] since the numeric id
     * needs the page's CSRF token to resolve server-side.
     */
    suspend fun searchSuggestions(query: String): List<PlaceSuggestion> =
        withContext(Dispatchers.IO) {
            fun acRows(q: String): List<PlaceSuggestion> {
                val r = Request.Builder()
                    .url("https://www.tide-forecast.com/locations/ac_location_name" +
                        "?query=" + java.net.URLEncoder.encode(q, "UTF-8"))
                    .header("User-Agent", UA).build()
                return http.newCall(r).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList()
                    else AC_ROW.findAll(resp.body!!.string()).map { m ->
                        // the feed is a JS single-quoted literal — captured
                        // groups keep raw escapes ("Inch\'on"), unescape them
                        PlaceSuggestion(
                            m.groupValues[2].unescapeJs(),
                            m.groupValues[3].unescapeJs())
                    }.toList()
                }
            }
            runCatching {
                // the site's matcher is a name-prefix — a multi-word query
                // like "portland oregon" matches nothing server-side, so
                // fall back to the first token and rerank its rows by how
                // many query tokens each name+region actually contains
                val tokens = query.lowercase()
                    .split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                var raw = acRows(query).ifEmpty {
                    tokens.firstOrNull { it.length >= 2 }
                        ?.let { acRows(it) } ?: emptyList()
                }
                // punctuation in the catalog defeats the matcher —
                // "incheon" can't reach "Inch'on", "saint-malo" can't
                // reach "Saint Malo", and the server's fuzzy fallback
                // can answer the wrong place entirely ("incheon" →
                // Winchelsea Island, Canada). When no row survives a
                // letters-only prefix test, shrink the probe prefix and
                // merge; rank by common-prefix length so the catalog
                // row outranks fuzzy noise.
                val probe = tokens.firstOrNull { it.length >= 4 }
                if (probe != null) {
                    val q = probe.filter { it.isLetterOrDigit() }
                    fun normalized(name: String) =
                        name.lowercase().filter { it.isLetterOrDigit() }
                    fun strong(s: PlaceSuggestion) =
                        normalized(s.name).let { hay ->
                            hay.startsWith(q.take(4)) ||
                                q.startsWith(hay.take(4)) }
                    if (raw.none(::strong)) {
                        // keep shrinking until a row survives the letters-
                        // only test — the server's own fuzzy rows can be
                        // wrong-place noise ("inche"→Winchelsea), so an
                        // early non-empty answer isn't a stop condition
                        var hits = emptyList<PlaceSuggestion>()
                        for (n in probe.length - 1 downTo 4) {
                            val rows = acRows(probe.take(n))
                            if (rows.any(::strong)) {
                                hits = rows.filter(::strong)
                                break
                            }
                        }
                        raw = (hits + raw).distinct()
                            .sortedByDescending { s ->
                                q.commonPrefixWith(normalized(s.name)).length
                            }
                    }
                }
                if (tokens.size < 2) raw
                else raw.sortedByDescending { s ->
                    val hay = "${s.name} ${s.country}".lowercase()
                    tokens.count { hay.contains(it) }
                }
            }.getOrDefault(emptyList())
        }

    private val AC_ROW = Regex(
        """\[\s*'((?:[^'\\]|\\.)*)',\s*'((?:[^'\\]|\\.)*)',\s*'((?:[^'\\]|\\.)*)'\s*\]""")

    /** Undo JS single-quoted-string escapes — the feed emits `\'` and `\\`. */
    private fun String.unescapeJs() = buildString {
        var i = 0
        val s = this@unescapeJs
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                append(s[i + 1]); i += 2
            } else append(s[i++])
        }
    }

    /**
     * GPS/pin → nearest tide location: the site's /locations/nearest endpoint
     * 302s to the closest station page; OkHttp follows the redirect so the
     * final request URL carries the slug.
     */
    suspend fun nearestLocation(lat: Double, lon: Double): TideLocation =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url("https://www.tide-forecast.com/locations/nearest" +
                    "?lat=$lat&lon=$lon")
                .header("User-Agent", UA).build()
            http.newCall(req).execute().use { resp ->
                locationFromUrl(resp.request.url.toString())
                    ?: throw java.io.IOException("no station near $lat,$lon")
            }
        }

    /**
     * Open-Meteo's free geocoder — resolves an arbitrary place name to a
     * loadable no-tide location carrying coords + IANA zone ("geo-*" slug).
     * Reached only when the tide catalog can't match the query, so the app
     * still offers weather/astronomy for places like Phoenix that no tide
     * provider covers.
     */
    suspend fun geocodePlace(query: String): TideLocation? =
        withContext(Dispatchers.IO) {
            val url = "https://geocoding-api.open-meteo.com/v1/search" +
                "?name=" + java.net.URLEncoder.encode(query, "UTF-8") +
                "&count=1&language=en&format=json"
            runCatching {
                val r = fetchJsonObject(http, json, url, ua = UA)
                    ?.get("results")?.jsonArray
                    ?.firstOrNull()?.jsonObject ?: return@runCatching null
                val name = r["name"]?.jsonPrimitive?.contentOrNull
                    ?: return@runCatching null
                val lat = r["latitude"]?.jsonPrimitive?.doubleOrNull
                    ?: return@runCatching null
                val lon = r["longitude"]?.jsonPrimitive?.doubleOrNull
                    ?: return@runCatching null
                val admin = r["admin1"]?.jsonPrimitive?.contentOrNull
                val country = r["country"]?.jsonPrimitive?.contentOrNull ?: ""
                val tz = r["timezone"]?.jsonPrimitive?.contentOrNull
                val display = listOfNotNull(name, admin,
                    country.takeIf { it.isNotBlank() })
                    .distinct().joinToString(", ")
                // coords in the slug keep distinct same-name places apart
                // and keep cache files unique
                val slug = "geo-" + display.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-").trim('-') +
                    "-${(lat * 100).toInt()}x${(lon * 100).toInt()}"
                TideLocation(slug, display, country,
                    latitude = lat, longitude = lon,
                    noTides = true, timeZoneId = tz)
            }.getOrNull() ?: Nominatim.geocode(http, json, query)
        }

    private fun readIndex(): MutableMap<String, List<String>>? = runCatching {
        val f = indexFile()
        if (!f.exists()) return null
        json.decodeFromString(indexSerializer, f.readText()).toMutableMap()
    }.getOrNull()

    /** "Puerto-Penasco-Sonora-Mexico" → "Puerto Penasco" (drops region/country). */
    /** Display name for a slug without a network round-trip; null → null. */
    fun displayName(slug: String?): String? = slug?.let { prettyName(it) }

    private fun prettyName(slug: String): String {
        val parts = slug.split("-")
        // slug shape is name…region[-country]; drop the trailing region/
        // country parts only when at least two name words remain —
        // "San-Diego-California" must yield "San Diego", not "San"
        val kept = parts.dropLast(2).takeIf { it.size >= 2 }
            ?: parts.dropLast(1).takeIf { parts.size >= 3 }
            ?: parts
        return TideParser.cleanPlaceName(kept.joinToString(" "))
    }

    /** Display name for [loc] — the user's stored location name is
     *  authoritative; the cached TideData name and the slug-derived
     *  pretty name are fallbacks (older caches stored truncated names). */
    private fun nameFor(loc: String, mem: TideData?): String =
        TideParser.cleanPlaceName(
            (if (loc == selectedLocation.slug) selectedLocation.name else null)
                ?.takeIf { it.isNotBlank() }
                ?: mem?.locationName?.takeIf { it.isNotBlank() }
                ?: displayName(loc) ?: loc)

    /** Resolve a user-pasted tide-forecast URL or slug into a location. */
    fun locationFromUrl(input: String): TideLocation? {
        val m = Regex("""/locations/([^/]+)/(?:tides/latest)?""").find(input)
            ?: Regex("""^([A-Za-z0-9\-]+)$""").find(input.trim())
        val slug = m?.groupValues?.get(1) ?: return null
        return TideLocation(slug, prettyName(slug), "")
    }

    // ---------------- HTTP ----------------

    private fun fetch(url: String): String {
        // cellular links are flakier than Wi-Fi — retry once on transport-level
        // failures only; an HTTP error is a real answer, not a dropped packet
        return try {
            fetchOnce(url)
        } catch (e: java.io.IOException) {
            if (e.message?.startsWith("HTTP") == true) throw e
            fetchOnce(url)
        }
    }

    private fun fetchOnce(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36")
            .header("Accept", "text/html")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code} for $url")
            return resp.body?.string() ?: throw java.io.IOException("empty body for $url")
        }
    }
}

/**
 * Daily low→high envelopes from a flat event list for the Year chart.
 * Each date's range covers the *curve*, not just the events stamped
 * inside it: the tide keeps moving between a day's last extremum and
 * midnight, so the interpolated boundary heights fold into the range.
 * Without that, a cycle ending just past 00:00 leaves the day looking
 * like a compressed stub next to its neighbours.
 */
internal fun eventsToYearDays(
    events: List<TideEvent>,
    zone: java.time.ZoneId,
    today: java.time.LocalDate,
): List<YearDay> {
    val sampler = TideMath.sampler(events)
    val byDay = events.groupBy {
        java.time.Instant.ofEpochMilli(it.epochMillis).atZone(zone).toLocalDate()
    }
    return (0 until 365).map { i ->
        val d = today.plusDays(i.toLong())
        val evs = byDay[d].orEmpty()
        var lo = evs.minOfOrNull { it.heightMeters } ?: Double.MAX_VALUE
        var hi = evs.maxOfOrNull { it.heightMeters } ?: -Double.MAX_VALUE
        // boundary samples — queried in order so the sampler's cursor
        // stays hot across the whole year
        for (t in listOf(
            d.atStartOfDay(zone).toInstant().toEpochMilli(),
            d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )) {
            sampler.at(t)?.let { h ->
                if (h < lo) lo = h
                if (h > hi) hi = h
            }
        }
        YearDay(d.toString(),
            if (lo == Double.MAX_VALUE) 0.0 else lo,
            if (hi == -Double.MAX_VALUE) 0.0 else hi,
            real = true)
    }
}
