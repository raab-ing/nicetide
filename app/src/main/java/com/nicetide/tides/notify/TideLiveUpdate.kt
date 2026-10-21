package com.nicetide.tides.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationManagerCompat
import com.nicetide.tides.R
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.MainActivity
import com.nicetide.tides.widget.TideChartBitmap
import com.nicetide.tides.widget.WidgetConfig
import java.time.LocalDate

/**
 * "Tide tracking" live update — an ongoing notification whose progress bar
 * runs from the last extremum to the next one. On Android 16 it posts as a
 * promoted notification (Live Update): lock-screen card, status-bar chip,
 * and — on Samsung One UI 8+ — the Now Bar. Pre-16 it degrades to a plain
 * ongoing notification with a standard progress bar.
 *
 * User-initiated by Settings toggle; refreshed by the periodic worker, which
 * keeps cadence honest without any wake work between updates.
 */
object TideLiveUpdate {

    private const val CHANNEL_ID = "tide_live"
    private const val NOTIF_ID = 1101
    private const val EXTRA_REQUEST_PROMOTED = "android.requestPromotedOngoing"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java)
        // LOW not MIN — MIN channels can't be promoted; LOW stays silent
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Tide tracking",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent tide progress on the lock screen"
                setShowBadge(false)
            }
        )
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID)
    }

    /** Post/refresh the tracker, or withdraw it when the toggle is off. */
    fun update(context: Context, data: TideData) {
        val repo = TideRepository.get(context)
        val nm = NotificationManagerCompat.from(context)
        if (!repo.liveUpdateEnabled || !nm.areNotificationsEnabled()) {
            nm.cancel(NOTIF_ID)
            return
        }

        val now = System.currentTimeMillis()
        val events = data.allEvents
        val next = TideMath.nextEvent(events, now) ?: run {
            nm.cancel(NOTIF_ID); return
        }
        val rising = TideMath.isRising(events, now)
        val height = TideMath.heightAt(events, now)
        val offset = Format.displayOffset(data, repo.timeZone)
        val tf = repo.timeFormat

        val nextKind = if (next.type == TideType.HIGH) "High" else "Low"
        val nextTime = Format.time(next.epochMillis, offset, tf)
        val inStr = TideMath.formatCountdown(next.epochMillis - now)

        // celestial context line — the same facts Samsung's lock card shows
        val day = data.days.firstOrNull {
            it.date == LocalDate.now(offset).toString()
        } ?: data.days.firstOrNull()
        val sunLine = listOfNotNull(
            day?.sunrise?.let { "↑ ${Format.time(it, offset, tf)}" },
            day?.sunset?.let { "↓ ${Format.time(it, offset, tf)}" },
        ).joinToString("   ")

        // trailing " · " — the countdown chronometer is appended to the
        // title with no separator, so without it the two values collide
        // ("11:28 PM1:12:20")
        val title = "$nextKind tide $nextTime · "
        val text = buildString {
            // name first — the system trims the tail, so it must not sit last
            append(data.locationName.substringBefore(","))
            append(" · in $inStr")
            height?.let {
                append(" · ${Format.heightWithUnit(it, repo.units)}")
                append(if (rising) " rising" else " falling")
            }
        }

        val pi = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // The card IS a tide chart — the same canvas renderer the widget
        // uses — because a flat progress line can't read as a wave. The
        // collapsed view draws the clean curve only; the expanded view
        // adds extrema/day labels like the widget's chart.
        val cfg = WidgetConfig(theme = "ocean")
        val collapsed = RemoteViews(context.packageName, R.layout.notif_tide)
        val expanded = RemoteViews(context.packageName, R.layout.notif_tide_big)
        val station = data.locationName.substringBefore(",")
        val nextStr = " · $nextKind tide $nextTime"
        // Chronometer bases run on elapsedRealtime — convert the wall-clock
        // extremum so the countdown ticks between worker reposts
        val chronoBase = SystemClock.elapsedRealtime() + (next.epochMillis - now)
        for (v in listOf(collapsed, expanded)) {
            v.setTextViewText(R.id.notif_title, station)
            v.setTextViewText(R.id.notif_next, nextStr)
            v.setChronometer(R.id.notif_chrono, chronoBase, null, true)
            v.setChronometerCountDown(R.id.notif_chrono, true)
        }
        // same window as the expanded chart — the collapsed strip carries
        // the whole wave train so the little card reads like the big one
        val waveFrom = now - 5 * 3600_000L
        val waveTo = now + 30 * 3600_000L
        collapsed.setImageViewBitmap(R.id.notif_wave, TideChartBitmap.render(
            data = data,
            fromMillis = waveFrom,
            toMillis = waveTo,
            widthPx = 880, heightPx = 118,
            units = repo.units, timeFormat = tf, offset = offset,
            config = cfg, dateFormat = repo.dateFormat, labels = false))
        expanded.setImageViewBitmap(R.id.notif_wave, TideChartBitmap.render(
            data = data,
            fromMillis = waveFrom,
            toMillis = waveTo,
            widthPx = 920, heightPx = 280,
            units = repo.units, timeFormat = tf, offset = offset,
            config = cfg, dateFormat = repo.dateFormat))
        expanded.setTextViewText(R.id.notif_facts, buildString {
            height?.let {
                append(Format.heightWithUnit(it, repo.units))
                append(if (rising) " · rising" else " · falling")
            }
            append(" · in $inStr")
        })
        expanded.setTextViewText(R.id.notif_sun, sunLine)

        val b = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setShortCriticalText("$nextKind $nextTime")
            .setContentIntent(pi)
            // undecorated — the collapsed custom view then owns the whole
            // ~64dp collapsed height; the decorated style's system header
            // row would eat ~16dp of it and clip the wave's troughs
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setShowWhen(true)
            .setWhen(next.epochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
        b.addExtras(Bundle().apply {
            putBoolean(EXTRA_REQUEST_PROMOTED, true)
        })

        ensureChannel(context)
        nm.notify(NOTIF_ID, b.build())
    }
}
