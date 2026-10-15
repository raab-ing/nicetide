# NiceTide widget catalogue

23 provider entries, two rendering families. Every widget: per-instance
config (location / theme / colors / opacity / units / time-zone / font
scale), stale badge on refresh failure, "Tap to load" empty state, and a
deep link that opens the app at the widget's own station **and its own
tab** — see Tap / refresh / lifecycle.

- **Classic family** — `TideWidget` (chart or clock style), `TideWidgetMini`,
  `TideStatWidget` ×4 (moon / sun / wind / any-stat).
- **Dashboard family** — one Glance host (`DashWidget`) + one bitmap engine
  (`DashBitmap`) driven by a template id; 17 picker entries.

Refresh: WorkManager `nicetide_widget_refresh` every 15 min (network
required), repository caches (tides 3 h, weather 30 min, launches 60 min,
space weather 30 min) shared across all widgets. `updatePeriodMillis` is
the 30-min platform floor; real cadence comes from the worker.

## Dashboard templates (`widget/DashBitmap.kt`, `widget/DashWidget.kt`)

| Template | Receiver | Contents | Sizes (target cells) |
|---|---|---|---|
| conditions | `DashConditionsReceiver` | air, sea, wind, waves, tide, next tide | 4×2, resizes |
| today | `DashTodayReceiver` | tide, air, sea, wind, waves, next tide | 4×2 |
| weather | `DashWeatherReceiver` | air, feels, humidity, cloud, UV, AQI, vis, pressure, rain | 4×2 |
| marine | `DashMarineReceiver` | waves, swell, wind waves, wind, sea, next tide | 3×2 |
| wind | `DashWindReceiver` | compass dial + needle, gusts, 6-h direction strip | 3×2 |
| surf | `DashSurfReceiver` | waves, swell, wind waves, wind, sea | 3×2 |
| rain | `DashRainReceiver` | rain chance+amount, air, cloud, humidity, wind | 3×2 |
| quake | `DashQuakeReceiver` | nearest M4+ ≤800 km/7 d rows — USGS | 3×1 |
| table | `DashTableReceiver` | up to 7 high/low events w/ times+heights | 2×2 |
| countdown | `DashCountdownReceiver` | next-event countdown + 14-h sparkline | 4×1 |
| forecast | `DashForecastReceiver` | 9-h column strip of `chartVar` | 4×1 |
| chartvar | `DashChartVarReceiver` | sparkline of `chartVar` over `rangeH` + min/max/now | 3×2 |
| astro | `DashAstroReceiver` | sun times, daylight, moon %, phase, rise/set | 2×2 |
| mooncal | `DashMoonCalReceiver` | 7-day lunar disc strip w/ illumination | 3×1 |
| events | `DashEventsReceiver` | sky events, launches, Kp storm rows | 4×2 |
| env | `DashEnvReceiver` | advisories, storms, quakes, launches, Kp | 4×2 |
| custom | `DashCustomReceiver` | user-picked field grid (≤12, ordered) | 4×2 |

Configuration extras: `forecast`/`chartvar` expose the variable picker
(`CHART_VARS` — every key resolves against `WeatherHour`) and a
12 h→7 d range picker; `custom` exposes a multi-select field grid
(`DASH_FIELDS`, defaults to six fields). Fields that can't be populated
render "—", never a fabricated value. Cell grids truncate to the first
fields when a small size can't fit them all; text floors at ~5.6 dp so
4×1 widgets stay readable.

Per-template data feeds are lazy — a moon widget never wakes the quake
feed; extras (quakes/storms/launches/space-weather) load only for the
templates or custom fields that show them (`fetchDashExtras`).

## Tap / refresh / lifecycle

- Tap → `MainActivity` deep link with `EXTRA_LOCATION_SLUG` (widget's
  own station context) **and `EXTRA_ROUTE`** — each template lands on
  its own screen: the tide chart opens Charts, tide table opens Tables,
  astro/mooncal/events open Solunar, conditions/today/countdown open
  Today, stat moon/sun tiles open Solunar, and the marine/weather/
  env/forecast/quake/custom family opens Forecast. If the app is already
  running the tap navigates in place (`launchSingleTop` + `saveState`).
- Empty state tap → `RefreshTideAction`.
- Config → `TideWidgetConfigActivity` (`android:configure`, reconfigurable)
  with a live `DashBitmap` preview at every cell tier.
- Reboot/process death → providers persist; WorkManager reschedules from
  `onEnabled`; per-instance config survives in `nicetide_widget` prefs.

## Known limitations

- Countdown/clock values refresh per worker tick (~15 min), not
  per-second — Android's constraint; times shown are the *event's* local
  time, which stays correct between ticks.
- `keyguard` in `widgetCategory` is ignored on modern launchers
  (harmless; kept for parity with the older providers).
- Pin-dialog preview thumbnails come from the provider XML's static
  `previewImage`, not the template's live render (the launcher owns that
  surface; Android 15 generated previews are provided via
  `providePreview` where the launcher honours them).
- Cell rows/columns are bounded by measured dp budgets — a widget
  squeezed below its target cell span shows the first fields/rows rather
  than an unreadable crush (e.g. conditions at 1×1 keeps ~4 values).
- Hourly "pressure" was dropped from the chart-variable list —
  `WeatherHour` carries no pressure field; offering it would render "—".

## Verified on S24 Ultra (One UI, dark wallpaper)

- 8 template families pinned and inspected live: conditions ×2,
  countdown, tide table, sun & moon, lunar calendar, earthquake (honest
  "No M4+ within 800 km · USGS" empty state), plus classic chart/mini/
  moon-stat widgets.
- Per-instance independence: one Coastal Conditions instance switched to
  Sunset theme — only that instance changed.
- Tap → app navigation verified.
- `compileDebugKotlin`, `testDebugUnitTest` (86 tests), `assembleDebug`,
  `assembleRelease` — all green.
- Manifest dump: all 17 `Dash*Receiver` entries present with provider XML.

## Defects found in the launcher critic pass — fixed

- Cell values wider than their cell bled into neighbours ("Low 18:35"
  clipped to "Low 18:") → `fitPaint` shrink-to-fit + ellipsize on label,
  value, and sub.
- One UI clips ~10 dp inside cell edges → internal padding now has an
  11 dp floor so header text isn't eaten on narrow widgets.
- Column counts were unbounded — a square tile drew 3 columns of
  sub-5 dp text → cols/rows/days/hours all cap by measured dp budget.
- Tide-table height column collided with right-aligned times on narrow
  widgets → height now right-aligns into the measured gap; cramped rows
  drop the "High"/"Low" word and unit suffix (marker + digits + time
  survive) instead of colliding.
- Row/special renderers parked content at the top on tall widgets —
  rows were capped at `pad × 1.3` → rows now fill available height
  (astro/table/quake/events/env), and astro/wind/mooncal/hourly type
  scales with available space.
- Empty states ("No M4+ within 800 km") rendered at the 5.6 dp floor —
  now scale with widget height.
- Config preview composited the chart family's text-column replica over
  dash bitmaps at 2×1/4×1 → dash previews render the bitmap alone.
- Config previews rendered at a fixed 1100 px regardless of size → dash
  previews now emulate the tile's true dp span via `Ctx.scale`.
- `targetCell` hints raised on astro/mooncal/quake/table so launchers
  pick roomier default slots.
