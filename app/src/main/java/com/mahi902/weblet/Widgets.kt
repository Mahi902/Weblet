package com.mahi902.weblet

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.material.button.MaterialButton
import java.util.concurrent.TimeUnit

object WidgetUpdater {
    private val providers = listOf(SmallProvider::class.java, WideProvider::class.java, StripProvider::class.java)

    fun allIds(ctx: Context): List<Int> {
        val mgr = AppWidgetManager.getInstance(ctx)
        return providers.flatMap { mgr.getAppWidgetIds(ComponentName(ctx, it)).toList() }
    }

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        allIds(ctx).forEach { update(ctx, mgr, it) }
    }

    /** Renders a package with its defaults overlaid by the last fetched values. */
    fun renderPackage(ctx: Context, store: Store, pkg: LoadedPackage, wDp: Float, hDp: Float, density: Float, ov: Overrides? = null): Bitmap {
        val bitmaps = Assets.decodeAll(pkg.assets)
        val vars = pkg.spec.data.vars.associate { it.name to it.default } + (store.loadVars(pkg.id)?.vars ?: emptyMap())
        return Renderer.render(pkg.spec, bitmaps, vars, wDp, hDp, density, ov)
    }

    internal fun sizeDp(ctx: Context, mgr: AppWidgetManager, id: Int): Pair<Float, Float> {
        val o = mgr.getAppWidgetOptions(id)
        val portrait = ctx.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        var w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        var h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        if (!portrait) {
            w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        }
        if (w <= 0 || h <= 0) {
            val info = mgr.getAppWidgetInfo(id)
            val dens = ctx.resources.displayMetrics.density
            w = ((info?.minWidth ?: 110) / dens).toInt()
            h = ((info?.minHeight ?: 110) / dens).toInt()
        }
        return w.coerceAtLeast(40).toFloat() to h.coerceAtLeast(40).toFloat()
    }

    private fun immutable(extra: Int = 0) = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or extra

    private fun configIntent(ctx: Context, id: Int): PendingIntent {
        val i = Intent(ctx, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .setData(Uri.parse("weblet://widget/$id"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, id, i, immutable())
    }

    private val ZONE_VIEWS = mapOf(
        "left" to R.id.zone_left, "center" to R.id.zone_center, "right" to R.id.zone_right,
        "top" to R.id.zone_top, "bottom" to R.id.zone_bottom,
        "topleft" to R.id.zone_tl, "topright" to R.id.zone_tr, "bottomleft" to R.id.zone_bl, "bottomright" to R.id.zone_br,
    )

    /** Transparent tap regions over the image; each gets its own PendingIntent (a link, or a broadcast to the script). */
    private fun launchIntent(ctx: Context, id: Int, pkgId: String, area: String, t: LaunchTarget, code: Int): PendingIntent {
        val li = Intent(ctx, LaunchActivity::class.java).setData(Uri.parse("weblet://launch/$id/$area"))
            .putExtra("pkg", pkgId).putExtra("app", t.app).putExtra("link", t.link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, code, li, immutable())
    }

    private fun applyZones(ctx: Context, rv: RemoteViews, id: Int, spec: WidgetSpec, pkgId: String, ov: Overrides?) {
        val zones = spec.tapZones
        for (c in listOf(R.id.zones_row, R.id.zones_col, R.id.zones_quad)) rv.setViewVisibility(c, View.GONE)
        if (zones.isEmpty()) return
        val areas = zones.map { it.area }.toSet()
        val container = when {
            areas.any { it in setOf("topleft", "topright", "bottomleft", "bottomright") } -> R.id.zones_quad
            areas.any { it == "top" || it == "bottom" } -> R.id.zones_col
            else -> R.id.zones_row
        }
        rv.setViewVisibility(container, View.VISIBLE)
        rv.setViewVisibility(R.id.zone_center, if ("center" in areas) View.VISIBLE else View.GONE)
        zones.forEachIndexed { i, z ->
            val view = ZONE_VIEWS[z.area] ?: return@forEachIndexed
            val target = ov?.taps?.get(z.area) ?: if (z.app.isNotEmpty() || z.link.isNotEmpty()) LaunchTarget(z.app, z.link) else null
            val pi = if (target != null) {
                launchIntent(ctx, id, pkgId, z.area, target, id * 10 + i + 1)
            } else if (Validation.isHttps(z.url)) {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse(z.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(ctx, id * 10 + i + 1, view, immutable())
            } else {
                val bi = Intent(ctx, TapReceiver::class.java).setAction("com.mahi902.weblet.TAP")
                    .setData(Uri.parse("weblet://tap/$id/${z.area}"))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra("zone", z.area)
                PendingIntent.getBroadcast(ctx, id * 10 + i + 1, bi, immutable())
            }
            rv.setOnClickPendingIntent(view, pi)
        }
    }

    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, fromLive: Boolean = false) {
        val store = Store(ctx)
        val rv = RemoteViews(ctx.packageName, R.layout.widget_view)
        val webletId = store.boundId(id)
        val pkg = webletId?.let { store.loadWeblet(it) }
        val scripted = pkg?.spec?.script?.isNotBlank() == true

        fun message(res: Int) {
            rv.setViewVisibility(R.id.widget_image, View.GONE)
            rv.setViewVisibility(R.id.widget_msg, View.VISIBLE)
            rv.setTextViewText(R.id.widget_msg, ctx.getString(res))
            rv.setOnClickPendingIntent(R.id.widget_root, configIntent(ctx, id))
        }

        if (pkg == null) {
            message(if (webletId == null) R.string.widget_tap_to_choose else R.string.widget_missing)
        } else {
            try {
                val (w, h) = sizeDp(ctx, mgr, id)
                val ov = if (scripted) LiveWidgets.overridesFor(id) else null
                val updating = OnDemand.isUpdating(id)
                val raw = renderPackage(ctx, store, pkg, w, h, ctx.resources.displayMetrics.density, ov)
                val bmp = if (updating) OnDemand.blur(raw) else raw
                val vars = pkg.spec.data.vars.associate { it.name to it.default } + (store.loadVars(pkg.id)?.vars ?: emptyMap())
                rv.setViewVisibility(R.id.widget_msg, View.GONE)
                rv.setViewVisibility(R.id.widget_image, View.VISIBLE)
                rv.setViewVisibility(R.id.widget_spinner, if (updating) View.VISIBLE else View.GONE)
                rv.setImageViewBitmap(R.id.widget_image, bmp)
                rv.setContentDescription(R.id.widget_image, Renderer.describe(pkg.spec, vars, ov))
                applyZones(ctx, rv, id, pkg.spec, pkg.id, ov)
                val rootTarget = ov?.taps?.get("widget")
                if ((scripted && LiveWidgets.hasWidgetTap(id) && rootTarget == null) || store.onDemandUpdate) {
                    val bi = Intent(ctx, TapReceiver::class.java).setAction("com.mahi902.weblet.TAP")
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    rv.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getBroadcast(ctx, id, bi, immutable()))
                    mgr.updateAppWidget(id, rv)
                    return
                }
                if (rootTarget != null) {
                    rv.setOnClickPendingIntent(R.id.widget_root, launchIntent(ctx, id, pkg.id, "widget", rootTarget, id))
                    mgr.updateAppWidget(id, rv)
                    return
                }
                val tap = if (Validation.isHttps(pkg.spec.tapUrl)) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(pkg.spec.tapUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } else {
                    Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                rv.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(ctx, id, tap, immutable()))
            } catch (e: Exception) {
                message(R.string.widget_damaged)
            }
        }
        mgr.updateAppWidget(id, rv)
        if (scripted && !fromLive) LiveWidgets.sync(ctx)
    }
}

object Refresh {
    private const val PERIODIC = "weblet-periodic"
    private const val ONCE = "weblet-once"

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private fun dataNet(ctx: Context) = if (Store(ctx).dataWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

    /** WorkManager honours Doze/battery policy; 15 minutes is the platform minimum, 30 is used to be gentle. */
    fun schedulePeriodic(ctx: Context, replace: Boolean = false) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(dataNet(ctx)).setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private const val FAST_THRESHOLD = 15

    /** WorkManager can't go below 15 minutes, so intervals under that use a self-rescheduling alarm. */
    fun scheduleFast(ctx: Context) {
        val app = ctx.applicationContext
        val store = Store(app)
        val mins = WidgetUpdater.allIds(app).mapNotNull { store.boundId(it) }.toSet()
            .mapNotNull { store.loadWeblet(it)?.spec?.data }
            .filter { it.url.isNotEmpty() && it.vars.isNotEmpty() && it.refreshMinutes < FAST_THRESHOLD }
            .minOfOrNull { it.refreshMinutes }
        val am = app.getSystemService(android.app.AlarmManager::class.java)
        val pi = android.app.PendingIntent.getBroadcast(
            app, 7001, Intent(app, FastRefreshReceiver::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        if (mins == null) { am.cancel(pi); return }
        am.setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + mins * 60_000L, pi)
    }

    fun now(ctx: Context, force: Boolean) {
        scheduleFast(ctx)
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf("force" to force)).setConstraints(online()).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
}

class RefreshWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val store = Store(ctx)
        val force = inputData.getBoolean("force", false)
        val ids = WidgetUpdater.allIds(ctx).mapNotNull { store.boundId(it) }.toSet()
        for (id in ids) {
            val d = store.loadWeblet(id)?.spec?.data ?: continue
            if (d.url.isEmpty() || d.vars.isEmpty()) continue
            val cached = store.loadVars(id)
            val due = force || cached == null || System.currentTimeMillis() - cached.time >= d.refreshMinutes * 60_000L - (if (d.refreshMinutes < 15) 5_000L else 120_000L)
            if (!due) continue
            try {
                store.saveFetch(id, Net.fetchVars(d), null)
            } catch (e: Exception) {
                store.saveFetch(id, null, e.message ?: "Fetch failed")
            }
        }
        LiveWidgets.notifyData()
        WidgetUpdater.updateAll(ctx)
        Refresh.scheduleFast(ctx)
        return Result.success()
    }
}

class FastRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Refresh.now(context, false)
    }
}

open class BaseProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { WidgetUpdater.update(context, mgr, it) }
        Refresh.now(context, false)
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) {
        WidgetUpdater.update(context, mgr, id)
    }

    override fun onEnabled(context: Context) = Refresh.schedulePeriodic(context)

    override fun onDeleted(context: Context, ids: IntArray) {
        val s = Store(context)
        ids.forEach { s.unbind(it) }
        LiveService.refresh(context)
    }

    override fun onDisabled(context: Context) {
        if (WidgetUpdater.allIds(context).isEmpty()) Refresh.cancel(context)
    }
}

class SmallProvider : BaseProvider()
class WideProvider : BaseProvider()
class StripProvider : BaseProvider()

/** Shown when a widget is placed (or tapped while empty): lets the user pick a library widget. */
class WidgetConfigActivity : AppCompatActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        title = getString(R.string.choose_widget)
        val store = Store(this)
        val library = store.listLibrary()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.choose_widget)
            textSize = 22f
            isAccessibilityHeading = true
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setPadding(dp(20), dp(24), dp(20), dp(8))
        })

        if (library.isEmpty()) {
            root.addView(TextView(this).apply {
                text = getString(R.string.config_empty)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(dp(20), dp(8), dp(20), dp(16))
            })
            root.addView(MaterialButton(this).apply {
                text = getString(R.string.open_weblet)
                setOnClickListener {
                    startActivity(Intent(this@WidgetConfigActivity, MainActivity::class.java))
                    finish()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(20) })
        } else {
            val adapter = RowAdapter()
            adapter.rows = library.map { pkg ->
                val thumb = try {
                    WidgetUpdater.renderPackage(this, store, pkg, pkg.spec.cols * 74f - 4f, pkg.spec.rows * 74f - 4f, 1f)
                } catch (e: Exception) { null }
                Row(pkg.spec.name, "v${pkg.version} · ${pkg.spec.cols}×${pkg.spec.rows}", thumb, { choose(store, pkg) })
            }
            root.addView(RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(this@WidgetConfigActivity)
                this.adapter = adapter
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
    }

    private fun choose(store: Store, pkg: LoadedPackage) {
        store.bind(widgetId, pkg.id)
        WidgetUpdater.update(this, AppWidgetManager.getInstance(this), widgetId)
        if (pkg.spec.data.url.isNotEmpty()) Refresh.now(this, false)
        if (pkg.spec.script.isNotBlank()) LiveService.refresh(this)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}

/** On-demand update: 5 quick taps on a widget blur it, show a spinner, re-fetch data, run widget.onUpdate, then redraw. */
object OnDemand {
    private const val TAPS = 5
    private const val WINDOW_MS = 2500L
    private const val MIN_SPIN_MS = 900L
    private val taps = java.util.concurrent.ConcurrentHashMap<Int, ArrayList<Long>>()
    private val updating = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    fun isUpdating(id: Int) = id in updating

    fun tapped(ctx: Context, id: Int, pr: BroadcastReceiver.PendingResult) {
        val now = android.os.SystemClock.elapsedRealtime()
        val fire = synchronized(taps) {
            val l = taps.getOrPut(id) { ArrayList() }
            l.removeAll { now - it > WINDOW_MS }
            l.add(now)
            if (l.size >= TAPS) { l.clear(); true } else false
        }
        if (fire) run(ctx.applicationContext, id, pr) else pr.finish()
    }

    /** Used by widget.requestUpdate(); only works while the setting is on. */
    fun start(ctx: Context, id: Int) {
        if (Store(ctx).onDemandUpdate) run(ctx.applicationContext, id, null)
    }

    private fun run(app: Context, id: Int, pr: BroadcastReceiver.PendingResult?) {
        if (!updating.add(id)) { pr?.finish(); return }
        Thread {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                val mgr = AppWidgetManager.getInstance(app)
                WidgetUpdater.update(app, mgr, id)
                val store = Store(app)
                val pid = store.boundId(id)
                val d = pid?.let { store.loadWeblet(it) }?.spec?.data
                if (pid != null && d != null && d.url.isNotEmpty() && d.vars.isNotEmpty()) {
                    try { store.saveFetch(pid, Net.fetchVars(d), null) }
                    catch (e: Exception) { store.saveFetch(pid, null, e.message ?: "Fetch failed") }
                }
                val latch = java.util.concurrent.CountDownLatch(1)
                LiveWidgets.runUpdate(app, id) { latch.countDown() }
                latch.await(5, TimeUnit.SECONDS)
                val left = MIN_SPIN_MS - (android.os.SystemClock.elapsedRealtime() - t0)
                if (left > 0) Thread.sleep(left)
            } catch (e: Exception) {
            } finally {
                updating.remove(id)
                try { WidgetUpdater.update(app, AppWidgetManager.getInstance(app), id) } catch (e: Exception) {}
                pr?.finish()
            }
        }.start()
    }

    /** Cheap blur: shrink hard, then scale back up with filtering. */
    fun blur(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val small = Bitmap.createScaledBitmap(src, (w / 12).coerceAtLeast(2), (h / 12).coerceAtLeast(2), true)
        var out = Bitmap.createScaledBitmap(small, w, h, true)
        if (!out.isMutable) out = out.copy(Bitmap.Config.ARGB_8888, true)
        val c = android.graphics.Canvas(out)
        c.drawColor(0x44000000)
        return out
    }
}
