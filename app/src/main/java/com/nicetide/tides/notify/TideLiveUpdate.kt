package com.nicetide.tides.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import com.nicetide.tides.R
import com.nicetide.tides.data.TideData
import com.nicetide.tides.data.TideMath
import com.nicetide.tides.data.TideRepository
import com.nicetide.tides.data.TideType
import com.nicetide.tides.ui.Format
import com.nicetide.tides.ui.MainActivity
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
        val prev = TideMath.prevEvent(events, now)
        val rising = TideMath.isRising(events, now)
        val height = TideMath.heightAt(events, now)
        val offset = Format.displayOffset(data, repo.timeZone)
        val tf = repo.timeFormat

        val nextKind = if (next.type == TideType.HIGH) "High" else "Low"
        val nextTime = Format.time(next.epochMillis, offset, tf)
        val inStr = TideMath.formatCountdown(next.epochMillis - now)

        // progress window: prev extremum → next → the one after — a
        // two-phase mini timeline, not a bare line
        val prevMs = prev?.epochMillis ?: next.epochMillis - 1
        val following = TideMath.nextEvent(events, next.epochMillis)
        val segA = ((next.epochMillis - prevMs) / 1000).toInt().coerceAtLeast(1)
        val segB = (((following?.epochMillis ?: next.epochMillis + segA * 1000)
            - next.epochMillis) / 1000).toInt().coerceAtLeast(1)
        val totalSec = segA + segB
        val elapsedSec = ((now - prevMs) / 1000).toInt().coerceIn(0, totalSec)
        val pct = (elapsedSec * 100 / totalSec).coerceIn(0, 100)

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

        val b = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(sunLine.ifEmpty { null })
            .setShortCriticalText("$nextKind $nextTime")
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // STOPWATCH not STATUS — the tracker counts down to the next
            // extremum like a countdown timer; STATUS/EVENT aren't among
            // the Now Bar's recognized scenarios on One UI, STOPWATCH is
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setShowWhen(true)
            .setWhen(next.epochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)

        if (Build.VERSION.SDK_INT >= 36) {
            // A span takes the color of the extremum it runs toward —
            // azure rising to a high, teal falling to a low — so the bar
            // reads as a miniature tide timeline: previous extremum at 0,
            // the incoming one at the segment boundary, the following at
            // 100. End glyphs mark the phase endpoints like the chart's
            // crest/trough markers.
            fun phase(t: TideType?) =
                if (t == TideType.HIGH) 0xFF4FC3F7.toInt() else 0xFF63C7B8.toInt()
            fun glyph(t: TideType?) = android.graphics.drawable.Icon
                .createWithResource(context,
                    if (t == TideType.LOW) R.drawable.ic_notif_tide_low
                    else R.drawable.ic_notif_tide_high)

            val boundary = (segA * 100 / totalSec).coerceIn(1, 99)
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgress(pct)
                .setProgressSegments(listOf(
                    Notification.ProgressStyle.Segment(segA)
                        .setColor(phase(next.type)),
                    Notification.ProgressStyle.Segment(segB)
                        .setColor(phase(following?.type)),
                ))
                .setProgressPoints(listOf(
                    Notification.ProgressStyle.Point(0)
                        .setColor(phase(prev?.type)),
                    Notification.ProgressStyle.Point(boundary)
                        .setColor(phase(next.type)),
                    Notification.ProgressStyle.Point(100)
                        .setColor(phase(following?.type)),
                ))
                .setProgressStartIcon(glyph(prev?.type))
                .setProgressEndIcon(glyph(following?.type))
                .setProgressTrackerIcon(
                    android.graphics.drawable.Icon.createWithResource(context,
                        R.drawable.ic_launcher_foreground))
            b.setStyle(style)
            b.addExtras(Bundle().apply {
                putBoolean(EXTRA_REQUEST_PROMOTED, true)
            })
        } else {
            b.setProgress(100, pct, false)
        }

        ensureChannel(context)
        nm.notify(NOTIF_ID, b.build())
    }
}
