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
    fun notify(ctx: Context, pkg: LoadedPackage, title: String, text: String, o: NotifyOpts) {
        val sound = o.sound; val url = o.url; val clickKey = o.clickKey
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
        // What a tap does: run the script's onClick handler, else open the https link, else open Weblet.
        val tapIntent = when {
            clickKey.isNotEmpty() -> Intent(ctx, NotificationActionActivity::class.java)
                .setData(android.net.Uri.parse("weblet://notification/${pkg.id}/$clickKey"))
                .putExtra("pkg", pkg.id).putExtra("key", clickKey).putExtra("url", url)
            o.app.isNotEmpty() || o.link.isNotEmpty() -> Intent(ctx, LaunchActivity::class.java)
                .setData(android.net.Uri.parse("weblet://launch/${pkg.id}/n"))
                .putExtra("pkg", pkg.id).putExtra("app", o.app).putExtra("link", o.link)
            url.isNotEmpty() -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            else -> Intent(ctx, MainActivity::class.java)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(ctx, pkg.id.hashCode(), tapIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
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

/**
 * Target of a notification that has an onClick handler. It has no screen: it runs the handler inside the widget's
 * script (if that widget is still on the home screen), otherwise falls back to the notification's link or Weblet.
 */
class NotificationActionActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra("pkg") ?: ""
        val key = intent.getStringExtra("key") ?: ""
        val url = intent.getStringExtra("url") ?: ""
        val ran = pkg.isNotEmpty() && key.isNotEmpty() && LiveWidgets.runClick(this, pkg, key)
        if (!ran) {
            val fallback = if (url.isNotEmpty() && Validation.isHttps(url)) Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            else Intent(this, MainActivity::class.java)
            try { startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
        }
        finish()
    }
}

/**
 * Opens an app or link for a widget tap or notification tap. It has no screen. Whatever started it, the target is checked
 * again here against what the installed widget declared (launch.apps / launch.schemes), so nothing undeclared can open.
 */
class LaunchActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val spec = intent.getStringExtra("pkg")?.let { Store(this).loadWeblet(it)?.spec }
        val app = intent.getStringExtra("app") ?: ""
        val link = intent.getStringExtra("link") ?: ""
        try {
            val i = when {
                spec == null -> null
                app.isNotEmpty() && spec.launch.allowsApp(app) ->
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app)
                link.isNotEmpty() && spec.launch.allowsLink(link) -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link))
                else -> null
            }
            if (i == null) android.widget.Toast.makeText(this, R.string.launch_blocked, android.widget.Toast.LENGTH_SHORT).show()
            else startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, R.string.launch_not_found, android.widget.Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
