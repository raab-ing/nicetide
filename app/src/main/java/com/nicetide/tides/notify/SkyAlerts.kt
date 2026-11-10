package com.nicetide.tides.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nicetide.tides.R
import com.nicetide.tides.data.RocketLaunch
import com.nicetide.tides.data.SkyEvents
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Sky-event and rocket-launch reminders — the Solunar tab's almanac layer,
 * surfaced as notifications. Evaluated by the same 15-min worker tick as
 * [TideAlerts]; everything stays on-device except the launch manifest,
 * which rides the repository's hour-long LL2 cache.
 *
 * Firing windows (station-local dates for sky events, instants for launches):
 *  - meteor shower: eve-of-peak + peak-night
 *  - full moon: eve-of; supermoons (perigee) also fire on the night
 *  - eclipse: a single heads-up inside the 3 days before
 *  - launch: eve-of, T-4h→T-30m countdown card, then "window now" —
 *    each stage retires the previous card for the same launch
 *
 * Dedupe records live in prefs as "key|staleToken" entries; cards whose
 * event has passed (or whose category was switched off) are swept each tick.
 */
object SkyAlerts {

    private const val CHANNEL_ID = "sky_alerts"
    private const val NOTIF_SKY_BASE = 70000
    private const val NOTIF_LAUNCH_BASE = 80000
    private const val LAUNCH_STALE_MS = 6 * 3600_000L

    /** T-4h→T-30m before NET posts the countdown card; inside ±30 min the
     *  "window now" card takes over. Worker cadence is ~15 min, so a
     *  stalled tick still lands inside one of the two windows. */
    private const val SOON_MIN_MS = 30 * 60_000L
    private const val SOON_MAX_MS = 4 * 3600_000L
    private const val NOW_GRACE_MS = 30 * 60_000L

    /** One alert due to post — [entry] is the verbatim dedupe record. */
    internal data class Fire(
        val entry: String,
        val title: String,
        val body: String,
        /** Events sharing this prefix retire each other's older cards —
         *  launch stages (eve→soon→now) and a shower's eve→peak pair. */
        val group: String? = null,
    ) {
        val key: String get() = entry.substringBefore('|')
        val launch: Boolean get() = key.startsWith("launch:")
    }

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Sky events & launches",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Meteor showers, eclipses, full moons, " +
                        "and rocket launch reminders"
                }
            )
    }

    /**
     * Sky events due an alert relative to [today] (station-local). Pure —
     * the posting half lives in [check].
     */
    internal fun dueSkyFires(
        events: List<SkyEvents.SkyEvent>,
        today: LocalDate,
    ): List<Fire> {
        val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
        return events.mapNotNull { e ->
            val days = ChronoUnit.DAYS.between(today, e.date)
            val dateTxt = e.date.format(dateFmt)
            val group = "sky:${e.kind}:${e.name}:${e.date}"
            fun fire(stage: String, title: String, body: String) =
                Fire("$group:$stage|d:${e.date}", title, body, group)
            when (e.kind) {
                SkyEvents.SkyEvent.Kind.SHOWER -> when (days) {
                    1L -> fire("eve",
                        "${e.name} meteor shower tomorrow night",
                        "${e.detail} · $dateTxt")
                    0L -> fire("day",
                        "${e.name} peaks tonight",
                        "${e.detail} · $dateTxt")
                    else -> null
                }
                SkyEvents.SkyEvent.Kind.FULL_MOON -> when {
                    days == 1L -> fire("eve",
                        "${e.name} tomorrow night",
                        "Full moon · $dateTxt" +
                            if (e.detail.contains("Perigee")) " · ${e.detail}"
                            else "")
                    // a perigee full moon also earns a same-night card —
                    // its spring-tide boost is the app's home turf
                    days == 0L && e.detail.contains("Perigee") -> fire("day",
                        "Supermoon tonight",
                        "${e.name} · ${e.detail}")
                    else -> null
                }
                SkyEvents.SkyEvent.Kind.ECLIPSE ->
                    if (days in 0L..3L) fire("alert",
                        "${e.name} " +
                            if (days == 0L) "today" else "in $days days",
                        "Visibility: ${e.detail} · $dateTxt") else null
            }
        }
    }

    /**
     * Launches due an alert — eve-of heads-up, the T-minus countdown card,
     * and the "window now" card as T-0 closes in. Placeholder-precision
     * NETs (DAY/MONTH) never fire: their dates will move.
     */
    internal fun dueLaunchFires(
        launches: List<RocketLaunch>,
        now: Long,
        zone: ZoneId,
        timeFormat: String,
    ): List<Fire> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return launches.mapNotNull { l ->
            if (!l.hasFirmNet) return@mapNotNull null
            val delta = l.netMillis - now
            if (delta < -NOW_GRACE_MS) return@mapNotNull null
            val launchDate = Instant.ofEpochMilli(l.netMillis)
                .atZone(zone).toLocalDate()
            val body = launchBody(l, zone, timeFormat)
            val group = "launch:${l.id}"
            when {
                delta <= SOON_MIN_MS -> Fire(
                    "$group:now:${l.netMillis / 1_800_000}|t:${l.netMillis}",
                    "Launch window — ${l.name}",
                    body, group)
                delta <= SOON_MAX_MS -> {
                    val hrs = maxOf(1, (delta / 3_600_000.0).roundToInt())
                    Fire(
                        "$group:soon:${l.netMillis / 1_800_000}|t:${l.netMillis}",
                        "${l.name} launches in ~${hrs}h",
                        body, group)
                }
                launchDate == today.plusDays(1) -> Fire(
                    "$group:eve:$launchDate|t:${l.netMillis}",
                    "${l.name} launches tomorrow",
                    body, group)
                else -> null
            }
        }
    }

    private fun launchBody(l: RocketLaunch, zone: ZoneId,
        timeFormat: String): String =
        listOfNotNull(
            l.siteLabel,
            l.padName.ifBlank { null },
            l.provider.ifBlank { null },
            "NET ${Format.time(l.netMillis, zone, timeFormat)}",
            l.statusAbbrev.takeIf { it.isNotBlank() && it != "Go" },
        ).joinToString(" · ")

    /** True once the event a fired record points at has passed — sky
     *  entries age out on their LocalDate, launches 6 h past NET. */
    internal fun isStale(entry: String, today: LocalDate, now: Long): Boolean {
        val token = entry.substringAfter('|', "")
        return when {
            token.startsWith("d:") -> runCatching {
                LocalDate.parse(token.removePrefix("d:")) < today
            }.getOrDefault(true)
            token.startsWith("t:") -> runCatching {
                token.removePrefix("t:").toLong() + LAUNCH_STALE_MS < now
            }.getOrDefault(true)
            else -> true
        }
    }

    /** Posts due alerts and sweeps stale ones. Called every worker tick;
     *  [data] supplies the station zone when tide data is loaded. */
    suspend fun check(context: Context, data: TideData? = null) {
        val repo = TideRepository.get(context)
        val skyOn = repo.skyEventAlertsEnabled
        val launchOn = repo.launchAlertsEnabled
        val nm = NotificationManagerCompat.from(context)
        if ((!skyOn && !launchOn) || !nm.areNotificationsEnabled()) {
            clearAll(repo, nm)
            return
        }
        ensureChannel(context)

        val zone = zoneFor(repo, data)
        val now = System.currentTimeMillis()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        val fired = repo.skyAlertFiredKeys().toMutableSet()
        // retire cards whose event passed — or whose category was
        // switched off since they fired
        val dead = fired.filter { e ->
            val isLaunch = e.startsWith("launch:")
            (isLaunch && !launchOn) || (!isLaunch && !skyOn) ||
                isStale(e, today, now)
        }
        dead.forEach {
            nm.cancel(notifId(it.substringBefore('|'), it.startsWith("launch:")))
        }
        fired.removeAll(dead)

        val due = buildList {
            if (skyOn) addAll(dueSkyFires(
                // look back a day: nextFullMoon only scans strictly
                // forward, so without it the moon happening *today* is
                // already replaced by next month's and its same-night
                // card could never fire. Past-dated results are dropped
                // by the day-count check inside dueSkyFires.
                SkyEvents.upcoming(today.minusDays(1), 8), today))
            if (launchOn) addAll(dueLaunchFires(
                repo.getLaunches(), now, zone, repo.timeFormat))
        }
        // a fresher stage for the same event retires its older cards —
        // "in ~3h" makes way for "window now", a slipped NET replaces
        // the card carrying the old T-0, a shower's peak-night card
        // replaces yesterday's eve-of reminder
        due.filter { it.group != null }.forEach { f ->
            fired.filter {
                it.startsWith("${f.group}:") && it != f.entry
            }.forEach {
                nm.cancel(notifId(it.substringBefore('|'), it.startsWith("launch:")))
                fired.remove(it)
            }
        }
        due.forEach { f ->
            if (f.entry !in fired) {
                post(context, f)
                fired += f.entry
            }
        }
        repo.setSkyAlertFiredKeys(fired)
    }

    /** Withdraw every sky/launch card this app posted. */
    private fun clearAll(repo: TideRepository, nm: NotificationManagerCompat) {
        repo.skyAlertFiredKeys().forEach {
            nm.cancel(notifId(it.substringBefore('|'), it.startsWith("launch:")))
        }
        repo.setSkyAlertFiredKeys(emptySet())
    }

    /** Display zone for "today" — device mode is literal; station mode
     *  prefers the loaded tide data, then the saved location's IANA zone. */
    private fun zoneFor(repo: TideRepository, data: TideData?): ZoneId = when {
        repo.timeZone == "device" -> ZoneId.systemDefault()
        data != null -> Format.stationZone(data)
        else -> repo.selectedLocation.timeZoneId
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
    }

    /** Ids sit above the rule-alert range (2000–67535) so a hash can never
     *  collide with a tide or custom-rule card. */
    private fun notifId(key: String, launch: Boolean) =
        (if (launch) NOTIF_LAUNCH_BASE else NOTIF_SKY_BASE) +
            (key.hashCode() and 0xFFFF)

    private fun post(context: Context, f: Fire) {
        // land on the Solunar tab — the cards live there
        val pi = PendingIntent.getActivity(
            context, f.key.hashCode(),
            Intent(context, MainActivity::class.java)
                .putExtra(com.nicetide.tides.widget.EXTRA_ROUTE, "solunar"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(NotifTheme.widgetConfig(context).resolvedGraph.toInt())
            .setContentTitle(f.title)
            .setContentText(f.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(f.body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .build()
        NotificationManagerCompat.from(context)
            .notify(notifId(f.key, f.launch), n)
    }
}
