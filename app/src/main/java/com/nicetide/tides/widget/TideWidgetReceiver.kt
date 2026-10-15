package com.nicetide.tides.widget

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** Fired by the pin success PendingIntent — APPWIDGET_UPDATE is a protected
 *  broadcast and cannot be sent under our own uid, so the launcher callback
 *  uses this private action instead. */
internal const val ACTION_WIDGET_PINNED = "com.nicetide.tides.action.WIDGET_PINNED"

internal fun GlanceAppWidgetReceiver.handlePinned(context: Context, intent: Intent) {
    if (intent.action != ACTION_WIDGET_PINNED) return
    val pending = goAsync()
    WidgetUpdateWorker.schedule(context)
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        .launch {
        try {
            WidgetUpdateWorker.updateAll(context)
        } finally {
            pending.finish()
        }
    }
}

class TideWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TideWidget()

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        handlePinned(context, intent)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdateWorker.schedule(context)
    }

    // ids are recycled — drop per-instance config so a future widget at
    // the same slot doesn't inherit this one's settings
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetConfigStore.reset(context, it) }
    }
}
