package com.nicetide.tides.widget

import android.content.Context
import android.graphics.Bitmap
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.Format
import java.io.File
import java.io.FileOutputStream

/**
 * Renders one real preview bitmap per widget type into
 * `Android/data/com.nicetide.tides/files/previews/` — the exact pixels the
 * launcher would draw, so each widget's picker screenshot can show its own
 * content instead of one shared placeholder.
 *
 * Triggered via `adb shell am start -n <pkg>/.ui.MainActivity
 *   --ez nicetide_export_previews true`, then `adb pull` the directory and
 *  drop the PNGs into `res/drawable-nodpi/` (names already match the
 *  `previewImage` attributes in the widget *_info.xml descriptors).
 */
object PreviewExport {

    /** Templates whose content is tide/astro only — the gallery skips the
     *  weather fetch for them, so the export does too. */
    private val TIDE_ONLY = setOf(
        "mooncal", "astro", "table", "quake", "events", "env")

    suspend fun run(context: Context): File {
        val repo = TideRepository.get(context)
        val data = runCatching { repo.getTides() }.getOrNull()
        val now = System.currentTimeMillis()
        val cfg = WidgetConfig.DEFAULT
        val units = repo.units; val tf = repo.timeFormat
        val offset = data?.let { Format.stationZone(it) }
            ?: java.time.ZoneId.systemDefault()
        val lat = data?.latitude; val lon = data?.longitude
        val outDir = File(
            context.getExternalFilesDir(null), "previews").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }

        fun save(name: String, bmp: Bitmap?) {
            bmp ?: return
            FileOutputStream(File(outDir, "$name.png")).use { f ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, f)
            }
        }

        // transparent-content renderers (chart/mini/stat) rely on the Glance
        // surface for the themed bg — the picker preview must composite it
        // or the PNG reads as washed-out white-on-white
        fun saveOnBg(name: String, bmp: Bitmap?) {
            bmp ?: return
            val out = Bitmap.createBitmap(bmp.width, bmp.height,
                Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            val rr = android.graphics.RectF(
                0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
            val radius = bmp.width * 0.05f
            canvas.drawRoundRect(rr, radius, radius,
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    .apply { color = cfg.resolvedBg.toInt() })
            canvas.drawBitmap(bmp, 0f, 0f, null)
            save(name, out)
        }

        suspend fun weatherFor(template: String) =
            if (lat != null && lon != null && template !in TIDE_ONLY)
                runCatching { repo.getWeatherReport(lat, lon) }.getOrNull()
            else null

        if (data != null) {
            val stale = repo.lastRefreshError != null
            // dashboard family — canonical picker PNG + audit renders at
            // the sizes launchers actually resize to (4×1 strip, 2×2
            // square, 2×3 tall)
            for ((_, template) in DASH_WIDGET_CLASSES) {
                val w = if (template == "week") 1400 else 1100
                runCatching {
                    DashBitmap.render(template, DashBitmap.Ctx(
                        data = data, weather = weatherFor(template),
                        extra = fetchDashExtras(
                            repo, data, template, cfg.fields),
                        w = w, h = 550,
                        units = units, timeFormat = tf, offset = offset,
                        windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                        distUnit = repo.distUnit,
                        pressureUnit = repo.pressureUnit,
                        config = cfg, now = now, stale = stale))
                }.getOrNull()?.let { save("widget_preview_$template", it) }
                for ((label, aw, ah) in listOf(
                    Triple("strip", 1100, 250),
                    Triple("sq", 780, 780),
                    Triple("tall", 560, 860))) {
                    runCatching {
                        DashBitmap.render(template, DashBitmap.Ctx(
                            data = data, weather = weatherFor(template),
                            extra = fetchDashExtras(
                                repo, data, template, cfg.fields),
                            w = aw, h = ah,
                            units = units, timeFormat = tf, offset = offset,
                            windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                            distUnit = repo.distUnit,
                            pressureUnit = repo.pressureUnit,
                            config = cfg, now = now, stale = stale))
                    }.getOrNull()?.let { save("audit_${template}_$label", it) }
                }
            }
            // quiet-state audits — what sparse/empty data actually renders
            for ((label, tpl, wx, ex) in listOf(
                arrayOf("quake_empty", "quake", false, true),
                arrayOf("env_empty", "env", false, true),
                arrayOf("forecast_empty", "forecast", true, false),
                arrayOf("rain_empty", "rain", true, false),
                arrayOf("surf_empty", "surf", true, false))) {
                val t = tpl as String
                runCatching {
                    DashBitmap.render(t, DashBitmap.Ctx(
                        data = data,
                        weather = if (wx as Boolean) null else weatherFor(t),
                        extra = if (ex as Boolean) DashBitmap.Extra()
                            else fetchDashExtras(repo, data, t, cfg.fields),
                        w = 1100, h = 550,
                        units = units, timeFormat = tf, offset = offset,
                        windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                        distUnit = repo.distUnit,
                        pressureUnit = repo.pressureUnit,
                        config = cfg, now = now, stale = stale))
                }.getOrNull()?.let { save("audit_$label", it) }
            }
            // stat tiles — one per receiver's default kind
            for (kind in listOf("moon", "sun", "wind", "conditions")) {
                runCatching {
                    StatWidgetBitmap.render(
                        kind = kind, data = data,
                        weather = weatherFor("weather"),
                        quake = runCatching {
                            repo.getRecentQuake(lat ?: 0.0, lon ?: 0.0)
                        }.getOrNull(),
                        widthPx = 700, heightPx = 700,
                        units = units, timeFormat = tf, offset = offset,
                        windUnit = repo.windUnit, tempUnit = repo.tempUnit,
                        distUnit = repo.distUnit,
                        pressureUnit = repo.pressureUnit,
                        config = cfg, stale = stale)
                }.getOrNull()?.let { saveOnBg("widget_preview_stat_$kind", it) }
            }
            // tide chart + mini (filenames already existed — refresh them
            // so every preview comes from the same render pass)
            runCatching {
                val from = now - (5.5 * 3600_000).toLong()
                TideWidgetBitmap.render(
                    context = context, data = data,
                    fromMillis = from, toMillis = from + 48 * 3600_000L,
                    widthPx = 1100, heightPx = 300,
                    units = units, timeFormat = tf, offset = offset,
                    config = cfg, dateFormat = repo.dateFormat).bitmap
            }.getOrNull()?.let { saveOnBg("widget_preview_chart", it) }
            runCatching {
                TideMiniBitmap.render(
                    data = data, widthPx = 800, heightPx = 400,
                    units = units, timeFormat = tf, offset = offset,
                    config = cfg, now = now, stale = stale)
            }.getOrNull()?.let { saveOnBg("widget_preview_mini", it) }
        }
        return outDir
    }
}
