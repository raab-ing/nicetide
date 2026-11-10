package com.nicetide.tides.notify

import android.content.Context
import android.content.res.Configuration
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.widget.WidgetConfig

/**
 * Theme resolution for notification surfaces — workers and receivers have
 * no Compose context, so the app theme id is mapped onto the widget theme
 * palette (the same look "Match widgets" applies) with the device dark-mode
 * flag standing in for the "system" preset.
 */
internal object NotifTheme {

    fun systemDark(context: Context): Boolean =
        context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /** Widget palette matching the app's current theme preset. */
    fun widgetConfig(context: Context): WidgetConfig {
        val repo = TideRepository.get(context)
        return WidgetConfig(
            theme = WidgetConfig.themeKeyFor(repo.theme, systemDark(context)))
    }
}
