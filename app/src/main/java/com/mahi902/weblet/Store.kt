package com.mahi902.weblet

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.UUID

class Cached(val time: Long, val vars: Map<String, String>, val error: String)

/** Local persistence: library of .weblet files, editable .wledit projects, widget bindings, data cache. */
class Store(ctx: Context) {
    private val lib = File(ctx.filesDir, "library").apply { mkdirs() }
    private val proj = File(ctx.filesDir, "projects").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("weblet_state", Context.MODE_PRIVATE)

    private fun atomicWrite(f: File, b: ByteArray) {
        val t = File(f.parentFile, f.name + ".tmp")
        t.writeBytes(b)
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }

    var onDemandUpdate: Boolean
        get() = prefs.getBoolean("on_demand_update", false)
        set(v) { prefs.edit().putBoolean("on_demand_update", v).apply() }

    private fun bool(k: String, d: Boolean) = prefs.getBoolean(k, d)
    private fun setBool(k: String, v: Boolean) = prefs.edit().putBoolean(k, v).apply()
    var autoWidgetUpdates: Boolean get() = bool("auto_widget_updates", true); set(v) = setBool("auto_widget_updates", v)
    var widgetUpdatesPerWeek: Int get() = prefs.getInt("widget_updates_pw", 1).coerceIn(1, 7); set(v) { prefs.edit().putInt("widget_updates_pw", v.coerceIn(1, 7)).apply() }
    var appCheckPerWeek: Int get() = prefs.getInt("app_check_pw", 1).coerceIn(1, 7); set(v) { prefs.edit().putInt("app_check_pw", v.coerceIn(1, 7)).apply() }
    var updateWifiOnly: Boolean get() = bool("update_wifi_only", true); set(v) = setBool("update_wifi_only", v)
    var notifyUpdates: Boolean get() = bool("notify_updates", true); set(v) = setBool("notify_updates", v)
    var symStyle: Int get() = prefs.getInt("sym_style", 0); set(v) { prefs.edit().putInt("sym_style", v).apply() }
    var symFill: Boolean get() = bool("sym_fill", false); set(v) = setBool("sym_fill", v)
    var symWeight: Int get() = prefs.getInt("sym_weight", 400); set(v) { prefs.edit().putInt("sym_weight", v).apply() }
    var widgetAlerts: Boolean get() = bool("widget_alerts", true); set(v) = setBool("widget_alerts", v)
    var dataWifiOnly: Boolean get() = bool("data_wifi_only", false); set(v) = setBool("data_wifi_only", v)
    fun resetSettings() {
        prefs.edit().remove("auto_widget_updates").remove("widget_updates_pw").remove("app_check_pw").remove("update_wifi_only")
            .remove("notify_updates").remove("widget_alerts").remove("sym_style").remove("sym_fill").remove("sym_weight").remove("data_wifi_only").remove("auto_update").remove("on_demand_update").apply()
    }

    var autoUpdate: Boolean
        get() = prefs.getBoolean("auto_update", true)
        set(v) { prefs.edit().putBoolean("auto_update", v).apply() }
    var lastNotifiedVersion: Long
        get() = prefs.getLong("update_notified", 0L)
        set(v) { prefs.edit().putLong("update_notified", v).apply() }

    // ---- library (.weblet, immutable)

    fun installWeblet(bytes: ByteArray, pkg: LoadedPackage, sourceUrl: String?) {
        atomicWrite(File(lib, "${pkg.id}.weblet"), bytes)
        if (sourceUrl != null) prefs.edit().putString("src_${pkg.id}", sourceUrl).apply()
    }

    fun listLibrary(): List<LoadedPackage> =
        (lib.listFiles { f -> f.name.endsWith(".weblet") } ?: emptyArray())
            .mapNotNull { f -> try { Packages.readWeblet(f.readBytes()) } catch (e: Exception) { null } }
            .sortedBy { it.spec.name.lowercase() }

    fun loadWeblet(id: String): LoadedPackage? {
        if (!Rx.id.matches(id)) return null
        val f = File(lib, "$id.weblet")
        return if (f.exists()) try { Packages.readWeblet(f.readBytes()) } catch (e: Exception) { null } else null
    }

    fun webletBytes(id: String): ByteArray? = if (Rx.id.matches(id)) File(lib, "$id.weblet").takeIf { it.exists() }?.readBytes() else null

    fun sourceUrl(id: String): String? = prefs.getString("src_$id", null)

    fun removeWeblet(id: String) {
        if (!Rx.id.matches(id)) return
        File(lib, "$id.weblet").delete()
        prefs.edit().remove("src_$id").remove("vars_$id").apply()
    }

    // ---- projects (.wledit, editable)

    private fun projFile(id: String) = File(proj, "$id.wledit")
    private val uuidRx = Regex("^[A-Za-z0-9-]{8,64}$")

    fun saveProject(p: Project) {
        require(uuidRx.matches(p.projectId))
        p.modified = nowIso()
        p.assets.keys.retainAll { k -> p.spec.elements.any { it.type == "image" && it.asset == k } }
        atomicWrite(projFile(p.projectId), Packages.writeWledit(p))
    }

    fun loadProject(id: String): Project? =
        if (!uuidRx.matches(id)) null else projFile(id).takeIf { it.exists() }?.let {
            try { Packages.readWledit(it.readBytes()) } catch (e: Exception) { null }
        }

    fun listProjects(): List<Project> =
        (proj.listFiles { f -> f.name.endsWith(".wledit") } ?: emptyArray())
            .mapNotNull { f -> try { Packages.readWledit(f.readBytes()) } catch (e: Exception) { null } }
            .sortedByDescending { it.modified }

    fun deleteProject(id: String) { if (uuidRx.matches(id)) projFile(id).delete() }

    fun newProjectId(): String = UUID.randomUUID().toString()

    // ---- widget instances (home-screen widget id -> library id)

    fun bind(widgetId: Int, webletId: String) = prefs.edit().putString("inst_$widgetId", webletId).apply()
    fun boundId(widgetId: Int): String? = prefs.getString("inst_$widgetId", null)
    fun unbind(widgetId: Int) = prefs.edit().remove("inst_$widgetId").apply()

    // ---- fetched data cache

    fun loadVars(id: String): Cached? {
        val s = prefs.getString("vars_$id", null) ?: return null
        return try {
            val o = JSONObject(s)
            val v = o.getJSONObject("v")
            Cached(o.getLong("t"), v.keys().asSequence().associateWith { v.getString(it) }, o.optString("err", ""))
        } catch (e: Exception) { null }
    }

    /** On success pass vars; on failure pass null and an error (previous values are kept). */
    fun saveFetch(id: String, vars: Map<String, String>?, error: String?) {
        val old = loadVars(id)
        val o = JSONObject()
        if (vars != null) {
            o.put("t", System.currentTimeMillis()).put("v", JSONObject(vars)).put("err", "")
        } else {
            o.put("t", old?.time ?: 0L).put("v", JSONObject(old?.vars ?: emptyMap<String, String>())).put("err", error ?: "Fetch failed")
        }
        prefs.edit().putString("vars_$id", o.toString()).apply()
    }
}
