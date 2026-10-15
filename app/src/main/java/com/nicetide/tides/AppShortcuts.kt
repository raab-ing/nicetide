package com.nicetide.tides

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.nicetide.tides.ui.MainActivity

/**
 * Long-press launcher shortcuts — quick actions into the app's three
 * daily-driver tabs. Dynamic (not the static shortcuts.xml) because the
 * launcher entry is an activity-alias carousel; ShortcutManager publishes
 * against the real MainActivity regardless of which alias is enabled.
 *
 * Reuses the widget deep-link extras: each intent carries EXTRA_ROUTE,
 * which MainActivity already consumes like a widget tap. pushDynamicShortcut
 * upserts by id, so re-installing on every launch is safe and keeps labels
 * current after a locale change.
 */
object AppShortcuts {

    private data class Spec(
        val id: String,
        val route: String,
        val label: String,
        val icon: Int,
        val rank: Int,
    )

    private val SPECS = listOf(
        Spec("shortcut_today", "today", "Today's tides",
            R.drawable.ic_shortcut_today, 0),
        Spec("shortcut_charts", "charts", "Tide charts",
            R.drawable.ic_shortcut_charts, 1),
        Spec("shortcut_forecast", "weather", "Forecast",
            R.drawable.ic_shortcut_forecast, 2),
    )

    fun install(context: Context) {
        runCatching {
            val shortcuts = SPECS.map { s ->
                ShortcutInfoCompat.Builder(context, s.id)
                    .setShortLabel(s.label)
                    .setIcon(IconCompat.createWithResource(context, s.icon))
                    .setRank(s.rank)
                    .setLongLived(true)
                    .setIntent(Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(
                            com.nicetide.tides.widget.EXTRA_ROUTE, s.route))
                    .build()
            }
            // pushDynamicShortcut upserts by id — re-installing on every
            // launch is safe and keeps labels current after locale changes
            shortcuts.forEach {
                ShortcutManagerCompat.pushDynamicShortcut(context, it)
            }
        }
    }
}
