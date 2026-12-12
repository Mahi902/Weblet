package com.mahi902.weblet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UpdateInfo(val code: Long, val name: String, val sha256: String)

/**
 * Self-update from the GitHub "latest" release. Android never lets an app install itself silently on its own:
 * the system asks the user to confirm (and the user must allow "install unknown apps" for Weblet once).
 * On Android 12+ later updates can skip that prompt when Weblet itself installed the previous version.
 */
object Updater {
    private const val BASE = "https://github.com/Mahi902/Weblet/releases/latest/download/"
    private const val CHANNEL = "weblet_updates"
    private const val PERIODIC = "weblet-update-check-v2"
    private const val NOTIF_ID = 42

    fun currentCode(ctx: Context): Long {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
    }

    fun currentName(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Returns the newest release if it is newer than the installed app, else null. Throws on network errors. */
    fun check(ctx: Context): UpdateInfo? {
        val o = JSONObject(String(Net.download(BASE + "version.json", 16_384, "application/json")))
        val info = UpdateInfo(o.getLong("versionCode"), o.getString("versionName"), o.getString("sha256").lowercase())
        return if (info.code > currentCode(ctx)) info else null
    }

    fun apkFile(ctx: Context) = File(File(ctx.cacheDir, "updates").apply { mkdirs() }, "Weblet.apk")

    fun isDownloaded(ctx: Context, info: UpdateInfo): Boolean {
        val f = apkFile(ctx)
        return f.exists() && sha(f.readBytes()) == info.sha256
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Downloads and verifies the APK (SHA-256 from version.json). Blocking. */
    fun download(ctx: Context, info: UpdateInfo) {
        if (isDownloaded(ctx, info)) return
        val bytes = Net.download(BASE + "Weblet.apk", 80_000_000L)
        if (sha(bytes) != info.sha256) throw java.io.IOException("Downloaded update failed its checksum")
        apkFile(ctx).writeBytes(bytes)
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun allowInstallIntent(ctx: Context) = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Hands the verified APK to the system installer. */
    fun install(ctx: Context) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            val f = apkFile(ctx)
            f.inputStream().use { ins -> s.openWrite("Weblet.apk", 0, f.length()).use { out -> ins.copyTo(out); s.fsync(out) } }
            val cb = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, InstallResultReceiver::class.java).setPackage(ctx.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
            )
            s.commit(cb.intentSender)
        }
    }

    private fun channel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun notify(ctx: Context, title: String, text: String, target: PendingIntent) {
        channel(ctx)
        val n = Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text).setContentIntent(target).setAutoCancel(true).build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n) } catch (e: SecurityException) { }
    }

    fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, NOTIF_ID, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("update", true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(ctx: Context, replace: Boolean = false) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork("weblet-update-check") // old fixed 12-hour schedule
        val hours = (168 / Store(ctx).appCheckPerWeek).toLong()
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(hours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork(PERIODIC, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun isMetered(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
}

class UpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val store = Store(ctx)
        val info = try { Updater.check(ctx) } catch (e: Exception) { return Result.retry() } ?: return Result.success()
        var ready = false
        if (store.autoUpdate && !(store.updateWifiOnly && Updater.isMetered(ctx))) {
            ready = try { Updater.download(ctx, info); true } catch (e: Exception) { false }
        }
        if (store.notifyUpdates && (store.lastNotifiedVersion != info.code || ready)) {
            store.lastNotifiedVersion = info.code
            Updater.notify(
                ctx, ctx.getString(R.string.update_available_title, info.name),
                ctx.getString(if (ready) R.string.update_ready_text else R.string.update_available_text, Updater.currentName(ctx)),
                Updater.openAppIntent(ctx),
            )
        }
        return Result.success()
    }
}

/** Receives the installer's status; if the system needs the user to confirm, surfaces it as a notification. */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(confirm) } catch (e: Exception) {
            Updater.notify(
                context, context.getString(R.string.update_confirm_title), context.getString(R.string.update_confirm_text),
                PendingIntent.getActivity(context, 43, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
    }
}
