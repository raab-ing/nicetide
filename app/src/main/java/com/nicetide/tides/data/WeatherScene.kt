package com.nicetide.tides.data

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Coarse sky condition for ambient scene rendering — mirrors the seven
 *  glyph kinds the widget forecast strip already draws. */
enum class SkyScene { CLEAR, PARTLY, CLOUD, FOG, RAIN, SNOW, STORM }

/** Resolved ambient-scene inputs: what to draw plus the wind that drives
 *  drift/slant. `intensity` 0..1 scales particle density/alpha. */
data class SceneWeather(
    val kind: SkyScene,
    val windKmh: Double?,
    /** Meteorological direction the wind blows FROM, degrees. */
    val windDirDeg: Double?,
    val intensity: Float,
)

/** WMO `weather_code` → scene kind; precip probability is the honest
 *  fallback when no code shipped. Shared by the widget glyph and the
 *  on-screen particle scene so both tell the same story. */
fun sceneKindFor(code: Int?, precipProbPct: Int?): SkyScene = when {
    code == null -> if ((precipProbPct ?: 0) >= 40) SkyScene.RAIN else SkyScene.CLEAR
    code == 0 -> SkyScene.CLEAR
    code <= 2 -> SkyScene.PARTLY
    code == 3 -> SkyScene.CLOUD
    code in 45..48 -> SkyScene.FOG
    code in 71..77 || code in 85..86 -> SkyScene.SNOW
    code >= 95 -> SkyScene.STORM
    else -> SkyScene.RAIN     // 51–67 drizzle/rain, 80–82 showers
}

/**
 * Resolve the scene for `now` from a merged weather report. The nearest
 * hourly sample supplies the WMO code and local wind; when the hourly
 * block is empty the report-level current fields stand in. Returns null
 * when the atmosphere model didn't answer — consumers must render nothing
 * rather than fabricate a clear sky.
 */
fun sceneWeather(report: WeatherReport?, nowMillis: Long): SceneWeather? {
    if (report == null) return null
    val hour = report.hourly.minByOrNull { abs(it.millis - nowMillis) }
        ?.takeIf { abs(it.millis - nowMillis) <= 3L * 3600_000 }
    val code = hour?.code
    val precipProb = hour?.precipProbPct ?: report.precipProbPct
    val precipMm = report.precipMm
    val cloudCover = report.cloudCover
    val windKmh = hour?.windKmh ?: report.windKmh
    val windDir = hour?.windDirDeg ?: report.windDirDeg

    // no code anywhere → coarse inference from what the report did ship
    val kind = if (code != null || precipProb != null) {
        sceneKindFor(code, precipProb)
    } else {
        when {
            (precipMm ?: 0.0) > 0.2 -> SkyScene.RAIN
            (cloudCover ?: 0) >= 80 -> SkyScene.CLOUD
            else -> return null
        }
    }
    val intensity = when (kind) {
        SkyScene.RAIN -> {
            val p = (precipProb ?: 0).coerceIn(0, 100) / 100.0 * 0.6
            val m = (precipMm ?: 0.0).coerceIn(0.0, 8.0) / 8.0 * 0.4
            (p + m).coerceIn(0.25, 1.0).toFloat()
        }
        SkyScene.SNOW, SkyScene.STORM ->
            ((precipProb ?: 60).coerceIn(30, 100) / 100.0)
                .coerceIn(0.4, 1.0).toFloat()
        else -> 0f
    }
    return SceneWeather(kind, windKmh, windDir, intensity)
}

/** True when [atMillis] falls between that day's sunrise and sunset —
 *  sun glow/rays only make sense in daylight. Missing sun data defaults
 *  to day (the common case; a missing sunrise shouldn't kill the sun). */
fun daylightNow(days: List<DayTides>, atMillis: Long, offset: ZoneId): Boolean {
    val date = java.time.Instant.ofEpochMilli(atMillis).atZone(offset).toLocalDate()
    val day = days.firstOrNull {
        runCatching { LocalDate.parse(it.date) }.getOrNull() == date
    } ?: return true
    val rise = day.sunrise ?: return true
    val set = day.sunset ?: return true
    return atMillis in rise..set
}
