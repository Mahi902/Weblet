package com.mahi902.weblet

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import java.util.concurrent.TimeUnit

/** "n times a week" -> a human description such as "every 3.5 days". */
fun perWeekLabel(ctx: Context, n: Int): String {
    val hours = 168.0 / n
    val every = when {
        n == 1 -> "once a week"
        n == 7 -> "every day"
        else -> "every " + (if (hours % 24.0 == 0.0) "${(hours / 24).toInt()} days" else "%.1f days".format(hours / 24))
    }
    return if (n == 1 || n == 7) "$n× per week ($every)" else "$n× per week ($every)"
}

class SettingsActivity : AppCompatActivity() {
    private lateinit var store: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        column.addView(MaterialToolbar(this).apply {
            title = getString(R.string.settings)
            navigationIcon = icon(R.drawable.ic_arrow_back, com.google.android.material.R.attr.colorOnSurface)
            navigationContentDescription = getString(R.string.close)
            setNavigationOnClickListener { finish() }
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(32)) }

        // ---- Icons
        box.addView(header(R.string.settings_icons))
        box.addView(hint(R.string.icons_hint))
        val sample = TextView(this).apply {
            textSize = 30f; setPadding(0, dp(4), 0, dp(8))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
        }
        fun refreshSample() { sample.text = Symbols.apply("[SYM_home] [SYM_favorite] [SYM_settings] [SYM_cloud] [SYM_bolt]") }
        fun applySymbols() { Symbols.reload(); refreshSample(); WidgetUpdater.updateAll(this) }
        refreshSample()
        val group = com.google.android.material.button.MaterialButtonToggleGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        Symbols.styleNames.forEachIndexed { i, n ->
            group.addView(com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { id = 9100 + i; text = n })
        }
        group.check(9100 + store.symStyle)
        group.addOnButtonCheckedListener { _, id, checked -> if (checked) { store.symStyle = id - 9100; applySymbols() } }
        box.addView(group)
        box.addView(toggle(R.string.icons_filled, store.symFill) { store.symFill = it; applySymbols() })
        val wLabel = label(R.string.icons_weight)
        box.addView(wLabel)
        box.addView(Slider(this).apply {
            valueFrom = 100f; valueTo = 700f; stepSize = 100f; value = store.symWeight.toFloat().coerceIn(100f, 700f)
            setLabelFormatter { it.toInt().toString() }
            addOnChangeListener { _, v, fromUser -> if (fromUser) { store.symWeight = v.toInt(); applySymbols() } }
        })
        box.addView(sample)

        // ---- Widget updates
        box.addView(header(R.string.settings_widgets))
        box.addView(toggle(R.string.auto_widget_updates, store.autoWidgetUpdates) { store.autoWidgetUpdates = it; scheduleWidgetUpdates(this, true) })
        box.addView(hint(R.string.auto_widget_updates_hint))
        box.addView(frequency(store.widgetUpdatesPerWeek) { store.widgetUpdatesPerWeek = it; scheduleWidgetUpdates(this, true) })

        // ---- App updates
        box.addView(header(R.string.settings_app))
        box.addView(label(R.string.update_check_freq))
        box.addView(frequency(store.appCheckPerWeek) { store.appCheckPerWeek = it; Updater.schedule(this, true) })
        box.addView(toggle(R.string.auto_update, store.autoUpdate) { store.autoUpdate = it })
        box.addView(toggle(R.string.update_wifi_only, store.updateWifiOnly) { store.updateWifiOnly = it })
        box.addView(toggle(R.string.update_notifications, store.notifyUpdates) { store.notifyUpdates = it })
        box.addView(button(R.string.check_updates) { checkNow() })

        // ---- Other
        box.addView(header(R.string.settings_other))
        box.addView(toggle(R.string.on_demand_update, store.onDemandUpdate) { store.onDemandUpdate = it; WidgetUpdater.updateAll(this) })
        box.addView(hint(R.string.on_demand_hint))
        box.addView(toggle(R.string.widget_alerts, store.widgetAlerts) { store.widgetAlerts = it })
        box.addView(hint(R.string.widget_alerts_hint))
        box.addView(toggle(R.string.data_wifi_only, store.dataWifiOnly) { store.dataWifiOnly = it; Refresh.schedulePeriodic(this, true) })
        box.addView(hint(R.string.data_wifi_only_hint))
        box.addView(button(R.string.clear_update_cache) { Updater.apkFile(this).delete(); store.lastNotifiedVersion = 0; toast(R.string.cleared) })
        box.addView(button(R.string.reset_settings) {
            MaterialAlertDialogBuilder(this).setTitle(R.string.reset_settings).setMessage(R.string.reset_settings_msg)
                .setPositiveButton(android.R.string.ok) { _, _ -> store.resetSettings(); Symbols.reload(); scheduleWidgetUpdates(this, true); Updater.schedule(this, true); Refresh.schedulePeriodic(this, true); recreate() }
                .setNegativeButton(android.R.string.cancel, null).show()
        })
        box.addView(hint(getString(R.string.settings_version, Updater.currentName(this), Updater.currentCode(this))))

        column.addView(ScrollView(this).apply { addView(box) })
        setContentView(column)
    }

    private fun toast(res: Int) = android.widget.Toast.makeText(this, res, android.widget.Toast.LENGTH_SHORT).show()

    private fun checkNow() {
        Thread {
            val msg = try {
                val i = Updater.check(this)
                if (i != null) getString(R.string.update_available_title, i.name) else getString(R.string.up_to_date, Updater.currentName(this))
            } catch (e: Exception) { getString(R.string.update_failed, e.message ?: "") }
            runOnUiThread { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun header(res: Int) = TextView(this).apply {
        text = getString(res); textSize = 14f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary)); setPadding(0, dp(24), 0, dp(4))
        isAccessibilityHeading = true
    }

    private fun label(res: Int) = TextView(this).apply {
        text = getString(res); textSize = 16f; setPadding(0, dp(8), 0, 0)
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
    }

    private fun hint(res: Int) = hint(getString(res))
    private fun hint(t: String) = TextView(this).apply {
        text = t; textSize = 13f; setPadding(0, 0, 0, dp(8))
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
    }

    private fun toggle(res: Int, on: Boolean, change: (Boolean) -> Unit) = MaterialSwitch(this).apply {
        text = getString(res); isChecked = on; setPadding(0, dp(12), 0, dp(12))
        setOnCheckedChangeListener { _, v -> change(v) }
    }

    private fun button(res: Int, click: () -> Unit) = com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = getString(res); setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    /** Slider 1..7 times per week with a live description. */
    private fun frequency(initial: Int, change: (Int) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tv = TextView(this).apply { textSize = 14f; setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)) }
        tv.text = perWeekLabel(this, initial)
        val s = Slider(this).apply {
            valueFrom = 1f; valueTo = 7f; stepSize = 1f; value = initial.toFloat()
            setLabelFormatter { "${it.toInt()}×" }
            addOnChangeListener { _, v, fromUser -> tv.text = perWeekLabel(this@SettingsActivity, v.toInt()); if (fromUser) change(v.toInt()) }
        }
        wrap.addView(tv); wrap.addView(s)
        return wrap
    }
}

/** Re-downloads each library widget from the address it was imported from and installs newer versions. */
class WidgetAutoUpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    private fun ver(v: String) = v.split(".").map { it.toIntOrNull() ?: 0 }
    private fun newer(a: String, b: String): Boolean {
        val x = ver(a); val y = ver(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    override fun doWork(): Result {
        val ctx = applicationContext
        val store = Store(ctx)
        if (!store.autoWidgetUpdates) return Result.success()
        val updated = mutableListOf<String>()
        for (pkg in store.listLibrary()) {
            val src = store.sourceUrl(pkg.id) ?: continue
            try {
                val bytes = Net.download(src, Limits.MAX_PACKAGE_BYTES)
                val fresh = Packages.readWeblet(bytes)
                if (fresh.id == pkg.id && newer(fresh.version, pkg.version)) {
                    store.installWeblet(bytes, fresh, src)
                    updated += fresh.spec.name
                }
            } catch (e: Exception) { /* skip this one; try again next time */ }
        }
        if (updated.isNotEmpty()) {
            WidgetUpdater.updateAll(ctx)
            LiveService.refresh(ctx)
            Refresh.now(ctx, true)
            if (store.notifyUpdates) Updater.notify(
                ctx, ctx.getString(R.string.widgets_updated_title, updated.size), updated.joinToString(", "),
                android.app.PendingIntent.getActivity(ctx, 44, android.content.Intent(ctx, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE),
            )
        }
        return Result.success()
    }
}

fun scheduleWidgetUpdates(ctx: Context, replace: Boolean = false) {
    val wm = WorkManager.getInstance(ctx.applicationContext)
    val store = Store(ctx)
    if (!store.autoWidgetUpdates) { wm.cancelUniqueWork("weblet-widget-updates"); return }
    val hours = (168 / store.widgetUpdatesPerWeek).toLong()
    val req = PeriodicWorkRequestBuilder<WidgetAutoUpdateWorker>(hours, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(if (store.updateWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()).build()
    wm.enqueueUniquePeriodicWork("weblet-widget-updates", if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
}
