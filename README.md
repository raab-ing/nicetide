# NiceTide

Coastal intelligence for your home screen — a Kotlin + Jetpack Compose app
with a 23-template Jetpack Glance widget ecosystem. Tide predictions, marine
weather, astronomy, earthquakes, tropical storms, rocket launches, and NOAA
space weather for any coastal location.

## Features

- **Today** — current tide height (predicted, plus measured level + surge
  delta at NOAA stations), next event with countdown, rising/falling state,
  celestial strip (sunrise, sunset, moon phase + illumination, range), air/
  sea temperature, wind, waves, swell, Go Score activity ratings for 22
  beach and water activities (grouped, swipeable), and a
  king/minus-tide finder. Places with no tide coverage get a dedicated
  astro-first layout.
- **Charts** — interactive tide curve (gradient fill, night shading,
  "Now" line, labeled extrema, sun/moon markers), drag/pinch/tap-cursor,
  configurable data lanes (temperature, humidity, and more overlaid on
  the tide curve), a measured-gauge lane plotting observed water level
  against the prediction with a surge-residual readout (US CO-OPS
  stations), daylight bands with civil-twilight (first/last light) and
  true golden-hour edges (computed at their real zeniths), plus a
  full-year range chart with a real→estimated boundary.
- **Forecast** — weather + marine forecast modules on an arrangeable,
  iOS-style editable board (long-press → jiggle, drag-reorder, hide/restore,
  persisted): hourly strips, marine outlook (waves/swell/wind), rain,
  advisories, earthquakes (USGS M4+/800 km/7 d), tropical systems (NHC,
  2000 km same-basin cap), forecast map (OSM + RainViewer radar), Weather
  Underground PWS history.
- **Solunar** — sun/moon arcs, moon-week strip, space weather (Kp),
  upcoming launches, sky events — same arrangeable edit mode.
- **Tables** — chronological high/low events per day with heights and
  sun/moon times, king/minus-tide cards, per-day range index
  (tidal-coefficient-style % of the window's biggest day beside the
  Spring/Neap tag), a flow & slack card (normalized level-flow rate,
  slack-water countdown, six-hour rule-of-twelfths strip), and
  estimated-series labeling.
- **Wonder** — station atlas map of every NOAA prediction station with
  primary (reference) vs subordinate markers, a "nearest to you" strip
  ranked by real distance, weather map, and explore surfaces.
- **Locations** — search (debounced autocomplete), browse tree, GPS fix
  with manual map-pin fallback, Station Atlas pick-on-map, recents and
  favorites with "offline ready" badges (cached series keeps their tides
  alive with no network).
- **Widgets** — 23 provider entries across two families: the classic
  chart/clock/mini/stat widgets and a 17-template dashboard family
  (conditions, today, weather, marine, wind, surf, rain, quake, tide table,
  countdown, forecast timeline, custom chart, astro, lunar calendar,
  celestial events, environment, and a user-configured field dashboard).
  Per-instance config (location, theme, colors, opacity, units, time zone,
  font scale, fields, chart variable, range), live previews on Android 15+,
  per-template deep links, stale badges, and honest empty states.
  Full catalogue: `WIDGETS.md`.
- **Alerts** — rule engine (tide above/below, swell, wind, solunar major,
  advisories) with a per-rule "daylight hours only" gate, plus a Live
  Update tide tracker (progress notification;
  promoted "Live Update" + Now Bar on Android 16/One UI 8).
- **Share cards** — rendered condition cards shareable as images.
- **Settings** — units, temperature/wind/distance/pressure units, time
  format, station-vs-device time zone, theme + appearance, tide source
  preference (tide-forecast → NOAA CO-OPS → Slackwater → UKHO chain),
  Weather Underground + UKHO key entry, alert rules, reduced-motion
  intensity.
- **Offline by design** — per-location cache + a harmonic model that
  re-synthesizes fresh extrema from the last good series when every
  provider is unreachable (labeled "Estimated"). If the selected place
  was never cached, the app fails over to the geographically nearest
  *cached* station — ranked by remembered coordinates or the phone's
  last GPS fix — clearly labeled with the distance. While online, the
  background worker silently re-syncs every saved location's cache
  (~2×/day) so offline packs absorb provider updates and sensor-outage
  gaps. Saved places show "offline ready" in Locations.

## Data

Every data point has a primary + at least one backup source, all fetched
directly from the device (no app server in the path):

- **Tides:** tide-forecast.com → NOAA CO-OPS → Slackwater harmonic → UKHO
  Admiralty (user key) → Stormglass worldwide model (user key). NOAA
  requests MLLW datum so measured levels compare honestly.
- **Observed temps/levels:** NOAA CO-OPS → NDBC buoys → AWC airport
  METARs → Open-Meteo model.
- **Weather/marine forecast:** Open-Meteo → met.no (+ NWS grid option).
- **Earthquakes:** USGS FDSN → EMSC (seismicportal.eu) — quiet+quiet is a
  confident quiet.
- **Tropical systems:** NHC (Atlantic/E Pacific) ∪ JTWC (W Pacific/
  Indian/S hemisphere) — disjoint basins, unioned.
- **Advisories:** NWS (US) · ECCC (Canada) · Met Office via Meteoalarm
  (UK) · BOM per-state feeds (Australia) · KMA (Korea) · met.no metalerts
  (Europe) → GDACS (worldwide disaster-level).
- **Space weather:** NOAA SWPC → GFZ Potsdam Kp (Kp-only degraded card).
- **Air quality:** Open-Meteo → WAQI (optional user token).
- **Launches:** TheSpaceDevs LL2 (no comparable free backup exists).
- **Sun/moon/solunar:** computed on-device — offline by construction.
- **Maps:** OSM → OpenTopoMap tiles; RainViewer → NOAA NEXRAD WMS radar.
- **Geocoding:** Open-Meteo → Nominatim.

All sources normalize to one internal unit set (meters, °C, km/h) and
convert at display time. Observed vs predicted vs estimated values are
labeled distinctly; missing data renders "—", never a fabricated value.

## Build

Toolchain at `C:\Users\Dev\Android` (JDK 17, SDK 35, Gradle wrapper).

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease   # R8 + resource shrinking; debug-signed
                              # until keystore.properties exists
```

APKs: `app/build/outputs/apk/{debug,release}/`

## Tests

```powershell
.\gradlew.bat testDebugUnitTest
```

91 JVM tests: parser fixture (saved `tides/latest` HTML), format/timezone
math (DST boundaries, station-vs-device offsets), tide math (interpolation,
extremes, sampler), alert windows, storm relevance caps, widget field
honesty, harmonic-fit synthesis, space-data parsing.

## Structure

```
app/src/main/java/com/nicetide/tides/
  data/    TideModels, TideParser, TideRepository (+caches/fallbacks),
           TideMath, HarmonicFit, SolarMath, GoScore, AlertRules,
           OpenMeteo, MetNo, Wunderground, TideSources (NOAA/Slackwater/UKHO),
           Quakes, Storms, Launches, SpaceWeather, SkyEvents, MapTiles
  ui/      MainActivity (nav), Today/Charts(×2)/Weather/Solunar/Tables/
           WonderMap/Locations/Widgets/Settings/Atlas screens, TideChart,
           YearTideChart, Arrange (edit mode), ShareCard, Studio, Format,
           Motion, theme
  widget/  TideWidget/Mini/Stat + DashWidget host, bitmap renderers
           (TideChart/TideClock/TideMini/Stat/Dash), WidgetConfig(+Store),
           TideWidgetConfigActivity, WidgetUpdateWorker (WorkManager)
  notify/  TideAlerts, TideLiveUpdate
```

Note: predicted tides only — not for navigation.
