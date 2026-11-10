package com.nicetide.tides.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nicetide.tides.R
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideEvent
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.TideType
import com.nicetide.tides.data.solunarMajorStarts
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.MainActivity

/**
 * Local tide reminders — fires a notification when the next high/low is
 * inside the user's lead-time window. Evaluated by the periodic refresh
 * worker; everything stays on-device.
 */
object TideAlerts {

    private const val CHANNEL_ID = "tide_alerts"
    private const val CHANNEL_RULES = "condition_alerts"
    private const val NOTIF_TIDE = 1001
    private const val NOTIF_RULE_BASE = 2000
    private const val GRACE_MS = 10 * 60_000L   // still alert if it just passed

    /** Stable per-rule notification id. The hash space is wide enough that
     *  two rules colliding is effectively impossible — the old `and 0xFF`
     *  mask collapsed every rule into 256 slots. */
    private fun ruleNotifId(ruleId: String) =
        NOTIF_RULE_BASE + (ruleId.hashCode() and 0xFFFF)

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Tide alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Reminders before high and low tide" }
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RULES,
                "Condition alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Custom rules — tide height, swell, wind, " +
                    "solunar windows, advisories"
            }
        )
    }

    /**
     * The soonest event inside the lead window that deserves an alert, or
     * null. Events just past (within the grace period) still count — the
     * worker may wake a few minutes after the window opened.
     */
    fun nextAlertEvent(
        events: List<TideEvent>,
        now: Long,
        leadMillis: Long,
        kinds: String,
        /** HIGH events below this height (meters) don't alert; null = no floor. */
        minHighMeters: Double? = null,
        /** LOW events above this height (meters) don't alert; null = no cap. */
        maxLowMeters: Double? = null,
    ): TideEvent? {
        val want = when (kinds) {
            "high" -> setOf(TideType.HIGH)
            "low" -> setOf(TideType.LOW)
            else -> setOf(TideType.HIGH, TideType.LOW)
        }
        return events
            .filter { it.type in want && it.epochMillis > now - GRACE_MS }
            .filter { it.epochMillis - now <= leadMillis }
            .filter { minHighMeters == null || it.type == TideType.LOW ||
                it.heightMeters >= minHighMeters }
            .filter { maxLowMeters == null || it.type == TideType.HIGH ||
                it.heightMeters <= maxLowMeters }
            .minByOrNull { it.epochMillis }
    }

    /** Posts the alert if one is due, then evaluates custom rules. */
    fun check(context: Context, data: TideData) {
        val repo = TideRepository.get(context)
        val nm = NotificationManagerCompat.from(context)
        if (!repo.alertsEnabled || !nm.areNotificationsEnabled()) {
            // alerts off — a fired reminder must not linger in the shade
            clearAll(repo, nm)
            return
        }
        ensureChannel(context)

        val now = System.currentTimeMillis()
        val offset = Format.displayOffset(data, repo.timeZone)
        // "exceptional only" overrides the manual floor with the 90th
        // percentile of upcoming highs (top ~10% = spring/king tides) and
        // the mirror 10th-percentile cap on lows (minus tides)
        val minHigh: Double?
        val maxLow: Double?
        if (repo.alertsExceptional) {
            minHigh = TideMath.exceptionalHighThreshold(data.allEvents)
            maxLow = TideMath.exceptionalLowThreshold(data.allEvents)
        } else {
            minHigh = repo.alertsMinHighM.takeIf { it > 0 }?.toDouble()
            maxLow = null
        }
        val ev = nextAlertEvent(
            data.allEvents, now, repo.alertsLeadMin * 60_000L, repo.alertsKinds,
            minHigh, maxLow)
        if (ev != null && repo.alertLastEvent != ev.epochMillis) {
            val kind = if (ev.type == TideType.HIGH) "High" else "Low"
            val title = if (ev.epochMillis > now)
                "$kind tide in ${TideMath.formatCountdown(ev.epochMillis - now)}"
            else
                "$kind tide now"
            // name first — Android ellipsizes the *tail* of setContentText
            val body = "${data.locationName.substringBefore(",")} · " +
                "${Format.time(ev.epochMillis, offset, repo.timeFormat)} · " +
                Format.heightWithUnit(ev.heightMeters, repo.units)
            post(context, CHANNEL_ID, NOTIF_TIDE, ev.epochMillis.toInt(), title, body)
            repo.alertLastEvent = ev.epochMillis
        }
        // the alerted extremum has fully passed — its card is stale;
        // clear it so the shade only ever shows a still-relevant alert
        val last = repo.alertLastEvent
        if (last != 0L && last + GRACE_MS < now) {
            nm.cancel(NOTIF_TIDE)
            repo.alertLastEvent = 0
        }

        checkRules(context, data, repo, now, offset)
    }

    /** Withdraw every alert card this app may have posted — used when
     *  alerts are off so nothing stale keeps showing. */
    private fun clearAll(repo: TideRepository, nm: NotificationManagerCompat) {
        nm.cancel(NOTIF_TIDE)
        repo.alertLastEvent = 0
        repo.firedRuleIds().forEach {
            repo.clearAlertFired(it)
            nm.cancel(ruleNotifId(it))
        }
    }

    /**
     * Custom rules — each fires at most once per dedupe key:
     *  - tide rules key on the event epoch (one alert per extremum)
     *  - swell/wind key on the forecast period start
     *  - solunar keys on the window start; advisory keys on event+onset
     */
    private fun checkRules(
        context: Context, data: TideData, repo: TideRepository,
        now: Long, offset: java.time.ZoneId,
    ) {
        val nm = NotificationManagerCompat.from(context)
        // sweep cards for rules that were deleted or disabled — they'd
        // otherwise sit in the shade forever
        val liveIds = repo.alertRules.filter { it.enabled }
            .map { it.id }.toSet()
        repo.firedRuleIds().filter { it !in liveIds }.forEach {
            repo.clearAlertFired(it)
            nm.cancel(ruleNotifId(it))
        }

        val rules = repo.alertRules.filter { it.enabled }
        if (rules.isEmpty()) return
        val place = data.locationName.substringBefore(",")
        val lead = repo.alertsLeadMin * 60_000L
        val dayAhead = now + 24 * 3600_000L

        rules.forEach { r ->
            val hit: Triple<String, String, String>? = when (r.type) {
                "tide_above", "tide_below" -> {
                    val t = r.threshold ?: return@forEach
                    val wantHigh = r.type == "tide_above"
                    data.allEvents.firstOrNull {
                        (it.type == TideType.HIGH) == wantHigh &&
                            it.epochMillis > now - GRACE_MS &&
                            it.epochMillis - now <= lead &&
                            if (wantHigh) it.heightMeters >= t
                            else it.heightMeters <= t
                    }?.takeIf {
                        !r.daylightOnly || isDaylight(data, it.epochMillis)
                    }?.let { ev ->
                        Triple(
                            "event:${ev.epochMillis}",
                            "${if (wantHigh) "High" else "Low"} tide " +
                                Format.heightWithUnit(ev.heightMeters, repo.units),
                            "$place · ${Format.time(ev.epochMillis, offset, repo.timeFormat)}",
                        )
                    }
                }
                "swell_above", "wind_above" -> {
                    val t = r.threshold ?: return@forEach
                    val isSwell = r.type == "swell_above"
                    data.weather.firstOrNull { p ->
                        p.startMillis in now..dayAhead &&
                            (if (isSwell) (p.swellHeightM ?: 0.0) >= t
                             else (p.windSpeedKmh ?: 0.0) >= t)
                    }?.takeIf {
                        !r.daylightOnly || isDaylight(data, it.startMillis)
                    }?.let { p ->
                        val measured = if (isSwell)
                            Format.heightWithUnit(p.swellHeightM!!, repo.units)
                        else
                            Format.windSpeed(p.windSpeedKmh!!, repo.units, repo.windUnit)
                        Triple(
                            "period:${p.startMillis}",
                            (if (isSwell) "Swell builds to " else "Wind reaches ") +
                                measured,
                            "$place · around " +
                                Format.time(p.startMillis, offset, repo.timeFormat),
                        )
                    }
                }
                "solunar_major" -> {
                    // scan every day — sources that lead with a lookback
                    // row put yesterday first, and its windows can never
                    // fire; the range test picks the right day itself
                    data.days.firstNotNullOfOrNull { d ->
                        solunarMajorStarts(d).firstOrNull { s ->
                            s in (now - GRACE_MS)..(now + 30 * 60_000L)
                        }
                    }?.let { s ->
                            Triple(
                                "major:$s",
                                "Solunar major window",
                                "$place · starts " +
                                    Format.time(s, offset, repo.timeFormat),
                            )
                        }
                }
                "advisory" -> data.advisories.firstOrNull()?.let { a ->
                    Triple(
                        "adv:${a.event}:${a.onsetMillis}",
                        "⚠ ${a.event.ifBlank { "Weather advisory" }}",
                        (a.headline.ifBlank { place }).take(120),
                    )
                }
                else -> null
            }
            val firedKey = repo.alertFired(r.id)
            if (hit != null && firedKey != hit.first) {
                post(context, CHANNEL_RULES, ruleNotifId(r.id),
                    r.id.hashCode(), hit.second, hit.third)
                repo.markAlertFired(r.id, hit.first)
            } else if (hit == null && firedKey != null) {
                // whatever fired has resolved — clear its stale card so
                // the shade only shows alerts that are still relevant
                nm.cancel(ruleNotifId(r.id))
                repo.clearAlertFired(r.id)
            }
        }
    }

    /**
     * True when [t] falls between that day's sunrise and sunset at the
     * station — gates `daylightOnly` rules. Days with missing sun data
     * (polar night/day) pass: a window we can't prove dark shouldn't be
     * silently suppressed.
     */
    private fun isDaylight(data: TideData, t: Long): Boolean {
        // the day rows were grouped under the station zone — resolve the
        // same zone (tzId, else the fixed offset) or the date match is off
        val zone = data.tzId?.let { runCatching {
            java.time.ZoneId.of(it) }.getOrNull() }
            ?: java.time.ZoneOffset.ofTotalSeconds(
                (data.utcOffsetHours * 3600).toInt())
        val date = java.time.Instant.ofEpochMilli(t).atZone(zone)
            .toLocalDate().toString()
        val day = data.days.firstOrNull { it.date == date } ?: return true
        val sr = day.sunrise ?: return true
        val ss = day.sunset ?: return true
        return t in sr..ss
    }

    private fun post(
        context: Context, channel: String, notifId: Int, piId: Int,
        title: String, body: String,
    ) {
        val pi = PendingIntent.getActivity(
            context, piId,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            // accent follows the app theme — same widget palette the
            // live-update card and home-screen widgets resolve to
            .setColor(NotifTheme.widgetConfig(context).resolvedGraph.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .build()
        NotificationManagerCompat.from(context).notify(notifId, n)
    }
}
