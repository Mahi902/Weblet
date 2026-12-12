package com.mahi902.weblet

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Validates a project, builds its immutable .weblet and installs it into the library (the project stays editable). */
fun installProject(ctx: Context, store: Store, p: Project): LoadedPackage {
    store.saveProject(p)
    val bytes = Packages.writeWeblet(p.spec, p.widgetId, p.version, p.assets, nowIso())
    val pkg = Packages.readWeblet(bytes)
    Assets.decodeAll(pkg.assets)
    store.installWeblet(bytes, pkg, null)
    WidgetUpdater.updateAll(ctx)
    if (pkg.spec.data.url.isNotEmpty()) Refresh.now(ctx, true)
    LiveService.refresh(ctx)
    return pkg
}

fun Context.requestPinWidget(spec: WidgetSpec?): Boolean {
    val mgr = AppWidgetManager.getInstance(this)
    if (!mgr.isRequestPinAppWidgetSupported) return false
    val cls = when {
        spec != null && spec.rows == 1 && spec.cols >= 3 -> StripProvider::class.java
        spec != null && spec.cols >= 3 -> WideProvider::class.java
        else -> SmallProvider::class.java
    }
    return try { mgr.requestPinAppWidget(ComponentName(this, cls), null, null) } catch (e: Exception) { false }
}

/** Step-by-step instructions for putting a widget on the home screen, with a one-tap shortcut where supported. */
fun Context.showHomeScreenGuide(spec: WidgetSpec? = null) {
    val msg = getString(R.string.home_steps) + if (spec?.script?.isNotBlank() == true) "\n\n" + getString(R.string.home_steps_script) else ""
    val b = MaterialAlertDialogBuilder(this).setTitle(R.string.add_home_title).setMessage(msg)
        .setNegativeButton(R.string.close, null)
    if (AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported) {
        b.setPositiveButton(R.string.place_now) { _, _ -> if (!requestPinWidget(spec)) showMessage(getString(R.string.add_home_title), getString(R.string.pin_unsupported)) }
    }
    b.show()
}
