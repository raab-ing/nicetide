package com.nicetide.tides

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle

/**
 * Swaps the enabled launcher activity-alias so the home-screen icon — and the
 * system splash it launches with — matches the selected theme palette.
 *
 * Aliases are toggled with DONT_KILL_APP so the process survives. The catch:
 * a task launched *through* an alias owns an ActivityRecord under that
 * alias's name — disabling it still tears down the visible activity, which
 * looks exactly like a crash when the user picks a theme. So:
 *
 *  - the alias hosting the foreground task is left enabled and disabled only
 *    once nothing is resumed (app backgrounded), when teardown is invisible
 *  - while no activity is resumed at all (e.g. apply() during cold start,
 *    before the task's alias is known), disables are deferred until resume
 *    identifies which alias the task is running under
 *
 * `system` resolves to the platform's current night mode.
 */
object AppIconSync {

    private val ALIAS = mapOf(
        "midnight" to ".AliasMidnight",
        "abyss"    to ".AliasAbyss",
        "arctic"   to ".AliasArctic",
        "seaglass" to ".AliasSeaGlass",
        "sunset"   to ".AliasSunset",
        "pacific"  to ".AliasPacific",
        "aurora"   to ".AliasAurora",
        "minimal"  to ".AliasMinimal",
    )

    @Volatile private var resumed: Activity? = null
    @Volatile private var foregroundAlias: String? = null
    private var lastResolved: String? = null
    private val deferred = mutableSetOf<ComponentName>()
    private var hooksInstalled = false

    fun apply(context: Context, theme: String) {
        lastResolved = when {
            theme == "system" -> {
                val night = (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                if (night) "midnight" else "arctic"
            }
            theme in ALIAS -> theme
            else -> "midnight"
        }
        installHooks(context.applicationContext as? Application)
        runPass(context.packageManager, context.packageName)
    }

    /** Enables the resolved alias and disables the rest — except the alias
     *  hosting the foreground task, and except everything while the task's
     *  component is still unknown (nothing resumed yet). */
    private fun runPass(pm: PackageManager, pkg: String) {
        val resolved = lastResolved ?: return
        val running = foregroundAlias
        for ((id, name) in ALIAS) {
            val comp = ComponentName(pkg, pkg + name)
            if (id == resolved) {
                deferred -= comp
                if (pm.getComponentEnabledSetting(comp) !=
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                    pm.setComponentEnabledSetting(comp,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP)
            } else {
                if (comp.className == running ||
                    (running == null && resumed == null)) {
                    deferred += comp
                    continue
                }
                deferred -= comp
                if (pm.getComponentEnabledSetting(comp) !=
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                    pm.setComponentEnabledSetting(comp,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP)
            }
        }
    }

    private fun flush(pm: PackageManager) {
        val it = deferred.iterator()
        while (it.hasNext()) {
            runCatching {
                pm.setComponentEnabledSetting(it.next(),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP)
            }
            it.remove()
        }
    }

    private fun installHooks(app: Application?) {
        app ?: return
        synchronized(this) {
            if (hooksInstalled) return
            hooksInstalled = true
            app.registerActivityLifecycleCallbacks(
                object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityResumed(a: Activity) {
                        resumed = a
                        foregroundAlias = a.componentName.className
                            .takeIf { it.startsWith(a.packageName + ".Alias") }
                        // now that the task's component is known, settle any
                        // disables deferred while nothing was resumed
                        if (deferred.isNotEmpty())
                            runPass(a.packageManager, a.packageName)
                    }
                    override fun onActivityPaused(a: Activity) {
                        if (resumed === a) resumed = null
                    }
                    override fun onActivityStopped(a: Activity) {
                        // nothing resumed → the task is off-screen; safe to
                        // retire aliases without visible teardown
                        if (resumed == null && deferred.isNotEmpty())
                            flush(a.packageManager)
                    }
                    override fun onActivityCreated(
                        a: Activity, b: Bundle?) {}
                    override fun onActivityStarted(a: Activity) {}
                    override fun onActivitySaveInstanceState(
                        a: Activity, b: Bundle) {}
                    override fun onActivityDestroyed(a: Activity) {}
                })
        }
    }
}
