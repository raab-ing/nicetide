package com.nicetide.tides.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.notify.TideAlerts
import java.util.concurrent.TimeUnit

/** Periodically refreshes tide data and pushes it to all widgets. */
class WidgetUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val data = runCatching {
            TideRepository.get(applicationContext).getTides(forceRefresh = false)
        }.getOrNull()
        runCatching { updateAll(applicationContext) }
        if (data != null) {
            runCatching { TideAlerts.check(applicationContext, data) }
            runCatching {
                com.nicetide.tides.notify.TideLiveUpdate.update(
                    applicationContext, data)
            }
        }
        // silent upkeep — refresh each saved location's cache (~12 h file
        // age) while the network is up, so offline packs absorb provider
        // updates and sensor-outage gaps before the user needs them
        if (data != null) runCatching {
            val repo = TideRepository.get(applicationContext)
            (repo.favoriteSlugs + repo.recentLocations.map { it.slug })
                .distinct().take(8)
                .filter { repo.cacheNeedsSync(it) }
                .forEach { runCatching { repo.getTides(it) } }
        }
        // null means nothing cached at all — retry on backoff instead of
        // waiting for the next periodic wake (cellular blips resolve fast)
        return if (data == null) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "nicetide_widget_refresh"

        fun schedule(context: Context) {
            // 15-min cadence: alerts need tighter timing than widget paint, and
            // getTides() short-circuits on the 3 h cache so extra wakes are cheap.
            // UPDATE replaces the legacy 30-min request rather than keeping it.
            val req = PeriodicWorkRequestBuilder<WidgetUpdateWorker>(15, TimeUnit.MINUTES)
                // CONNECTED (not UNMETERED) so cellular refreshes are allowed
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req
            )
        }

        suspend fun updateAll(context: Context) {
            val mgr = androidx.glance.appwidget.GlanceAppWidgetManager(context)
            mgr.getGlanceIds(TideWidget::class.java).forEach {
                TideWidget().update(context, it)
            }
            mgr.getGlanceIds(TideWidgetMini::class.java).forEach {
                TideWidgetMini().update(context, it)
            }
            mgr.getGlanceIds(TideStatMoonWidget::class.java).forEach {
                TideStatMoonWidget().update(context, it)
            }
            mgr.getGlanceIds(TideStatSunWidget::class.java).forEach {
                TideStatSunWidget().update(context, it)
            }
            mgr.getGlanceIds(TideStatWindWidget::class.java).forEach {
                TideStatWindWidget().update(context, it)
            }
            mgr.getGlanceIds(TideStatAnyWidget::class.java).forEach {
                TideStatAnyWidget().update(context, it)
            }
            // dashboard family — every template shares DashWidget instances
            listOf(
                DashConditionsWidget(), DashTodayWidget(), DashWeatherWidget(),
                DashMarineWidget(), DashWindWidget(), DashSurfWidget(),
                DashRainWidget(), DashQuakeWidget(), DashTableWidget(),
                DashCountdownWidget(), DashForecastWidget(), DashChartVarWidget(),
                DashAstroWidget(), DashMoonCalWidget(), DashEventsWidget(),
                DashEnvWidget(), DashCustomWidget(),
            ).forEach { w ->
                mgr.getGlanceIds(w.javaClass).forEach { w.update(context, it) }
            }
        }
    }
}
