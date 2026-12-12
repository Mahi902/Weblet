package com.mahi902.weblet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** Notifications and sounds requested by widget scripts. Rate-limited per widget and switchable in Settings. */
object WidgetAlerts {
    private const val LOUD = "weblet_alerts"
    private const val QUIET = "weblet_alerts_quiet"
    private const val NOTIFY_GAP_MS = 10_000L
    private const val NOTIFY_PER_HOUR = 20
    private const val SOUND_GAP_MS = 3_000L

    private class Budget { var lastNotify = 0L; var lastSound = 0L; val hour = ArrayDeque<Long>() }
    private val budgets = ConcurrentHashMap<String, Budget>()
    private var ringtone: android.media.Ringtone? = null

    private fun budget(id: String) = budgets.getOrPut(id) { Budget() }

    @Synchronized
    fun notify(ctx: Context, pkg: LoadedPackage, title: String, text: String, sound: Boolean) {
        if (!Store(ctx).widgetAlerts) return
        val b = budget(pkg.id)
        val now = SystemClock.elapsedRealtime()
        if (now - b.lastNotify < NOTIFY_GAP_MS) return
        while (b.hour.isNotEmpty() && now - b.hour.first() > 3_600_000L) b.hour.removeFirst()
        if (b.hour.size >= NOTIFY_PER_HOUR) return
        b.lastNotify = now; b.hour.addLast(now)

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(LOUD, ctx.getString(R.string.alerts_channel), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(QUIET, ctx.getString(R.string.alerts_channel_quiet), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, if (sound) LOUD else QUIET).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifBlank { pkg.spec.name }).setContentText(text)
            .setSubText(pkg.spec.name).setContentIntent(open).setAutoCancel(true).build()
        try { nm.notify(pkg.id.hashCode(), n) } catch (e: SecurityException) { /* notification permission not granted */ }
    }

    @Synchronized
    fun sound(ctx: Context, pkg: LoadedPackage, name: String) {
        if (!Store(ctx).widgetAlerts) return
        val b = budget(pkg.id)
        val now = SystemClock.elapsedRealtime()
        if (now - b.lastSound < SOUND_GAP_MS) return
        b.lastSound = now
        val type = when (name.lowercase()) {
            "alarm" -> RingtoneManager.TYPE_ALARM
            "ringtone" -> RingtoneManager.TYPE_RINGTONE
            else -> RingtoneManager.TYPE_NOTIFICATION
        }
        try {
            ringtone?.stop()
            val r = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(type)) ?: return
            r.audioAttributes = AudioAttributes.Builder()
                .setUsage(if (type == RingtoneManager.TYPE_ALARM) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            ringtone = r
            r.play()
            // Cap length so a long ringtone can't keep playing.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ try { if (ringtone === r) r.stop() } catch (e: Exception) { } }, 4_000L)
        } catch (e: Exception) { /* no sound available */ }
    }
}
