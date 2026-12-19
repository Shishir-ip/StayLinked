package com.shishir.staylinked.fcm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.core.app.NotificationCompat
import com.shishir.staylinked.MainActivity
import com.shishir.staylinked.R
import com.shishir.staylinked.reminder.ReminderReceiver

object Notifier {
    const val CH_SERVICE = "service"
    const val CH_REMINDERS = "reminders"
    const val CH_ALERTS = "alerts"
    const val CH_GENERAL = "general"
    const val CH_UPDATES = "updates"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CH_SERVICE, "Background service", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps StayLinked connected"; setShowBadge(false)
            },
            NotificationChannel(CH_REMINDERS, "Checklist reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Did you take your things?"; enableVibration(true)
            },
            NotificationChannel(CH_ALERTS, "Camera alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Motion and clip alerts"; enableVibration(true)
            },
            NotificationChannel(CH_GENERAL, "General", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
        ).forEach { nm.createNotificationChannel(it) }
    }

    private fun contentIntent(ctx: Context, open: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (open != null) putExtra("open", open)
        }
        return PendingIntent.getActivity(ctx, open.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun base(ctx: Context, channel: String, title: String, body: String): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setColor(Color.BLACK)
            .setAutoCancel(true)

    fun showReminder(ctx: Context, eventId: String, title: String, items: List<String>, snoozeMinutes: Int, notifId: Int) {
        val body = items.joinToString("  •  ")
        val yes = PendingIntent.getBroadcast(
            ctx, notifId * 10 + 1,
            Intent(ctx, ReminderReceiver::class.java).apply {
                action = ReminderReceiver.ACTION_YES
                putExtra("eventId", eventId); putExtra("notifId", notifId)
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = base(ctx, CH_REMINDERS, title, body)
            .setContentIntent(contentIntent(ctx, "reminders"))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "Yes, I took them", yes)
        if (snoozeMinutes > 0) {
            val snooze = PendingIntent.getBroadcast(
                ctx, notifId * 10 + 2,
                Intent(ctx, ReminderReceiver::class.java).apply {
                    action = ReminderReceiver.ACTION_SNOOZE
                    putExtra("eventId", eventId); putExtra("notifId", notifId)
                    putExtra("minutes", snoozeMinutes)
                    putExtra("title", title); putExtra("items", items.toTypedArray())
                }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "Remind in ${snoozeMinutes}m", snooze)
        }
        nm(ctx).notify(notifId, b.build())
    }

    fun showClip(ctx: Context, hubName: String, clipId: String) {
        nm(ctx).notify(clipId.hashCode(),
            base(ctx, CH_ALERTS, "New camera clip", "$hubName recorded a 10s clip — tap to watch.")
                .setContentIntent(contentIntent(ctx, "clips")).build())
    }

    fun showMotion(ctx: Context, hubName: String) {
        nm(ctx).notify(("motion" + hubName).hashCode(),
            base(ctx, CH_ALERTS, "Motion detected", "$hubName detected movement at home.")
                .setContentIntent(contentIntent(ctx, "live")).build())
    }

    fun showSimple(ctx: Context, channel: String, title: String, body: String, open: String? = null, id: Int = title.hashCode()) {
        nm(ctx).notify(id, base(ctx, channel, title, body).setContentIntent(contentIntent(ctx, open)).build())
    }

    fun serviceNotification(ctx: Context, text: String): Notification =
        NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle("StayLinked")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(ctx))
            .build()

    fun cancel(ctx: Context, id: Int) = nm(ctx).cancel(id)

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
}