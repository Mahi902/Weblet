package com.mahi902.weblet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/** All widget scripts run on this single thread, one call at a time, each under a time budget. */
object ScriptThread {
    private val thread = HandlerThread("weblet-script").apply { start() }
    val handler = Handler(thread.looper)
}

class Frame(
    val overrides: Overrides,
    val problems: List<ScriptProblem>,
    val logs: List<String>,
    val widgetTap: Boolean,
    val halted: Boolean,
)

/** Drives a [ScriptSession]: init, timers, taps, data updates, cleanup. Emits a [Frame] whenever state changed. */
class ScriptRunner(private val session: ScriptSession, private val onFrame: (Frame) -> Unit) {
    private val h get() = ScriptThread.handler
    @Volatile private var stopped = false
    @Volatile private var paused = false
    private val tickTask = Runnable { step() }

    fun start() = h.post {
        if (stopped) return@post
        session.start(); emit(); schedule()
    }

    fun stop() {
        stopped = true
        h.removeCallbacks(tickTask)
        h.post { session.destroy() }
    }

    fun pause() { paused = true; h.post { h.removeCallbacks(tickTask) } }
    fun resume() { paused = false; h.post { if (!stopped) step() } }
    fun tap(id: String) { h.post { if (!stopped && session.tap(id)) emit(); schedule() } }
    fun data() { h.post { if (!stopped) { session.dataChanged(); emit(); schedule() } } }
    fun refresh() { h.post { if (!stopped) emit() } }
    fun click(key: String) { h.post { if (!stopped && session.click(key)) emit(); schedule() } }
    fun update(done: () -> Unit) { h.post { try { if (!stopped && session.runUpdate()) emit(); schedule() } finally { done() } } }

    private fun step() {
        if (stopped || paused) return
        if (session.tick()) emit()
        schedule()
    }

    private fun schedule() {
        h.removeCallbacks(tickTask)
        if (stopped || paused || session.halted) return
        val d = session.nextDelayMs() ?: return
        h.postDelayed(tickTask, d.coerceAtLeast(20))
    }

    private fun emit() {
        onFrame(Frame(session.prepareFrame(), session.problems.toList(), session.logs.toList(), session.hasTap("widget"), session.halted))
    }
}

class PrefsKV(ctx: Context, private val id: String) : KeyValue {
    private val p = ctx.getSharedPreferences("weblet_script_kv", Context.MODE_PRIVATE)
    private val prefix = "${id}__"
    override fun get(key: String): String? = p.getString(prefix + key, null)
    override fun put(key: String, value: String) { p.edit().putString(prefix + key, value).apply() }
    override fun remove(key: String) { p.edit().remove(prefix + key).apply() }
    override fun keys(): Set<String> = p.all.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toSet()
}

/** Keeps one live script per scripted widget on the home screen and pushes frames to the launcher. */
object LiveWidgets {
    private class Live(val widgetId: Int, val sha: String, val pkgId: String) {
        lateinit var runner: ScriptRunner
        @Volatile var last: Overrides? = null
        @Volatile var widgetTap = false
        @Volatile var lastPush = 0L
        @Volatile var pending = false
    }

    private val live = ConcurrentHashMap<Int, Live>()
    private const val MIN_PUSH_MS = 700L

    fun overridesFor(widgetId: Int): Overrides? = live[widgetId]?.last
    fun hasWidgetTap(widgetId: Int) = live[widgetId]?.widgetTap == true
    fun any() = live.isNotEmpty()

    fun currentVars(ctx: Context, pkg: LoadedPackage): Map<String, String> =
        pkg.spec.data.vars.associate { it.name to it.default } + (Store(ctx).loadVars(pkg.id)?.vars ?: emptyMap())

    @Synchronized
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val store = Store(app)
        val want = HashMap<Int, LoadedPackage>()
        for (id in WidgetUpdater.allIds(app)) {
            val pid = store.boundId(id) ?: continue
            val pkg = store.loadWeblet(pid) ?: continue
            if (pkg.spec.script.isNotBlank()) want[id] = pkg
        }
        for ((id, l) in live.entries.toList()) {
            val pkg = want[id]
            if (pkg == null || pkg.sha256 != l.sha) { l.runner.stop(); live.remove(id) }
        }
        val interactive = try { app.getSystemService(PowerManager::class.java).isInteractive } catch (e: Exception) { true }
        for ((id, pkg) in want) if (!live.containsKey(id)) {
            startOne(app, id, pkg)
            // Don't tick scripts that are (re)started while the screen is off; ACTION_SCREEN_ON resumes them.
            if (!interactive) live[id]?.runner?.pause()
        }
    }

    private fun startOne(app: Context, id: Int, pkg: LoadedPackage) {
        val l = Live(id, pkg.sha256, pkg.id)
        val env = ScriptEnv(vars = { currentVars(app, pkg) }, storage = PrefsKV(app, pkg.id), requestUpdate = { OnDemand.start(app, id) },
            notify = { t, x, o -> WidgetAlerts.notify(app, pkg, t, x, o) },
            launch = pkg.spec.launch, zoneAreas = pkg.spec.tapZones.map { it.area }.toSet(), playSound = { n -> WidgetAlerts.sound(app, pkg, n) })
        val session = ScriptSession(pkg.spec.script, pkg.spec.elementTypes(), env)
        l.runner = ScriptRunner(session) { f ->
            l.last = f.overrides
            l.widgetTap = f.widgetTap
            push(app, l)
        }
        live[id] = l
        l.runner.start()
    }

    private fun push(app: Context, l: Live) {
        val now = SystemClock.elapsedRealtime()
        val gap = now - l.lastPush
        if (gap < MIN_PUSH_MS) {
            if (!l.pending) {
                l.pending = true
                ScriptThread.handler.postDelayed({ l.pending = false; doPush(app, l) }, MIN_PUSH_MS - gap)
            }
            return
        }
        doPush(app, l)
    }

    private fun doPush(app: Context, l: Live) {
        l.lastPush = SystemClock.elapsedRealtime()
        try {
            WidgetUpdater.update(app, AppWidgetManager.getInstance(app), l.widgetId, fromLive = true)
        } catch (e: Exception) { /* widget may have been removed meanwhile */ }
    }

    fun tap(ctx: Context, widgetId: Int, zone: String = "widget") {
        sync(ctx)
        live[widgetId]?.runner?.tap(zone)
    }

    /** Runs a notification's onClick handler in the widget that posted it. False if that widget's script isn't running. */
    fun runClick(ctx: Context, pkgId: String, key: String): Boolean {
        sync(ctx)
        val l = live.values.firstOrNull { it.pkgId == pkgId } ?: return false
        l.runner.click(key)
        return true
    }

    fun runUpdate(ctx: Context, widgetId: Int, done: () -> Unit) {
        sync(ctx)
        val l = live[widgetId]
        if (l == null) done() else l.runner.update(done)
    }

    fun notifyData() = live.values.forEach { it.runner.data() }
    fun pauseAll() = live.values.forEach { it.runner.pause() }
    fun resumeAll() = live.values.forEach { it.runner.resume() }

    @Synchronized
    fun stopAll() {
        live.values.forEach { it.runner.stop() }
        live.clear()
    }
}

/**
 * Foreground service that keeps scripted home-screen widgets ticking (e.g. a live clock). It only runs while
 * at least one scripted widget is placed, and pauses all scripts while the screen is off.
 */
class LiveService : Service() {
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) LiveWidgets.pauseAll() else LiveWidgets.resumeAll()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.live_channel), NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_title))
            .setContentText(getString(R.string.live_text))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        ContextCompat.registerReceiver(
            this, screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LiveWidgets.sync(this)
        if (!LiveWidgets.any()) { stopSelf(); return START_NOT_STICKY }
        if (!getSystemService(PowerManager::class.java).isInteractive) LiveWidgets.pauseAll()
        return START_STICKY
    }

    override fun onDestroy() {
        try { unregisterReceiver(screen) } catch (e: Exception) { }
        LiveWidgets.stopAll()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "weblet_live"

        /** Starts or stops the service depending on whether scripted widgets exist, and syncs script sessions. */
        fun refresh(ctx: Context) {
            val app = ctx.applicationContext
            val store = Store(app)
            val scripted = WidgetUpdater.allIds(app).any { id ->
                store.boundId(id)?.let { store.loadWeblet(it) }?.spec?.script?.isNotBlank() == true
            }
            if (scripted) {
                try { ContextCompat.startForegroundService(app, Intent(app, LiveService::class.java)) } catch (e: Exception) { /* background start not allowed; scripts still run while the app process lives */ }
            } else {
                app.stopService(Intent(app, LiveService::class.java))
            }
            LiveWidgets.sync(app)
        }
    }
}

class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val zone = intent.getStringExtra("zone")?.takeIf { it in TapZones.ALL } ?: "widget"
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (Store(context).onDemandUpdate) {
            val pr = goAsync()
            OnDemand.tapped(context, id, pr)
        }
        LiveWidgets.tap(context, id, zone)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { LiveService.refresh(context) } catch (e: Exception) { }
        try { Refresh.scheduleFast(context) } catch (e: Exception) { }
    }
}
