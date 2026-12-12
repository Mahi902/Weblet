package com.mahi902.weblet

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import java.net.URI
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var store: Store
    private val adapter = RowAdapter()
    private lateinit var empty: TextView
    private lateinit var progress: ProgressBar
    private lateinit var root: FrameLayout
    private var tab = 0
    private lateinit var tabsView: TabLayout
    private val io = Executors.newSingleThreadExecutor()
    private var pendingSave: ByteArray? = null

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importFile(uri) }
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val b = pendingSave
        pendingSave = null
        if (uri != null && b != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(b) }
                snack(getString(R.string.saved_file))
            } catch (e: Exception) { showError(getString(R.string.export_failed), e) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        store = Store(this)

        root = FrameLayout(this).apply { setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface)) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(MaterialToolbar(this).apply {
            title = getString(R.string.app_name)
            subtitle = getString(R.string.launch_tagline)
            navigationIcon = icon(R.drawable.ic_widgets, com.google.android.material.R.attr.colorOnSurface)
            menu.add(getString(R.string.credits)).apply {
                setIcon(icon(R.drawable.ic_favorite, com.google.android.material.R.attr.colorOnSurface))
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
                setOnMenuItemClickListener { startActivity(Intent(this@MainActivity, CreditsActivity::class.java)); true }
            }
            menu.add(getString(R.string.on_demand_update)).apply {
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
                isCheckable = true
                isChecked = store.onDemandUpdate
                setOnMenuItemClickListener { m ->
                    store.onDemandUpdate = !store.onDemandUpdate
                    m.isChecked = store.onDemandUpdate
                    WidgetUpdater.updateAll(this@MainActivity)
                    if (store.onDemandUpdate) snack(getString(R.string.on_demand_on))
                    true
                }
            }
            menu.add(getString(R.string.check_updates)).apply {
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
                setOnMenuItemClickListener { checkForUpdate(true); true }
            }
            menu.add(getString(R.string.auto_update)).apply {
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
                isCheckable = true
                isChecked = store.autoUpdate
                setOnMenuItemClickListener { m -> store.autoUpdate = !store.autoUpdate; m.isChecked = store.autoUpdate; true }
            }
            menu.add(getString(R.string.about)).apply {
                setIcon(icon(R.drawable.ic_info, com.google.android.material.R.attr.colorOnSurface))
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
                setOnMenuItemClickListener { showAbout(); true }
            }
        })
        tabsView = TabLayout(this).apply {
            addTab(newTab().setText(R.string.tab_library).setIcon(R.drawable.ic_library))
            addTab(newTab().setText(R.string.tab_projects).setIcon(R.drawable.ic_edit))
            addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(t: TabLayout.Tab) { tab = t.position; reload() }
                override fun onTabUnselected(t: TabLayout.Tab) {}
                override fun onTabReselected(t: TabLayout.Tab) {}
            })
        }
        column.addView(tabsView)

        val content = FrameLayout(this)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(96))
        }
        content.addView(list)
        empty = TextView(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            textSize = 15f
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setCompoundDrawablesWithIntrinsicBounds(null, icon(R.drawable.ic_widgets), null, null)
            compoundDrawablePadding = dp(16)
        }
        content.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        progress = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        content.addView(progress, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        column.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val fab = ExtendedFloatingActionButton(this).apply {
            text = getString(R.string.add)
            contentDescription = getString(R.string.add_desc)
            setIconResource(R.drawable.ic_add)
            setOnClickListener { showAddMenu(it) }
        }
        root.addView(fab, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
            .apply { setMargins(0, 0, dp(16), dp(16)) })
        setContentView(root)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("update", false)) checkForUpdate(true)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        reload()
        try { LiveService.refresh(this) } catch (e: Exception) { }
        maybeAskNotifications()
        val ui = getSharedPreferences("weblet_ui", MODE_PRIVATE)
        if (System.currentTimeMillis() - ui.getLong("last_update_check", 0L) > 6 * 3_600_000L) checkForUpdate(false)
    }

    private fun checkForUpdate(manual: Boolean) {
        getSharedPreferences("weblet_ui", MODE_PRIVATE).edit().putLong("last_update_check", System.currentTimeMillis()).apply()
        Thread {
            try {
                val info = Updater.check(this)
                runOnUiThread {
                    if (info != null) showUpdateDialog(info)
                    else if (manual) snack(getString(R.string.up_to_date, Updater.currentName(this)))
                }
            } catch (e: Exception) {
                if (manual) runOnUiThread { snack(getString(R.string.update_failed, e.message ?: "")) }
            }
        }.start()
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        if (isFinishing) return
        MaterialAlertDialogBuilder(this).setTitle(R.string.update_dialog_title)
            .setMessage(getString(R.string.update_dialog_msg, info.name, Updater.currentName(this)))
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdate(info) }
            .setNegativeButton(R.string.update_later, null).show()
    }

    private fun startUpdate(info: UpdateInfo) {
        if (!Updater.canInstall(this)) { snack(getString(R.string.update_allow)); startActivity(Updater.allowInstallIntent(this)); return }
        snack(getString(R.string.update_downloading))
        Thread {
            try { Updater.download(this, info); Updater.install(this) }
            catch (e: Exception) { runOnUiThread { snack(getString(R.string.update_failed, e.message ?: "")) } }
        }.start()
    }

    /** Live script widgets run in a foreground service; on Android 13+ its notification needs permission. */
    private fun maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("weblet_ui", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notif", false)) return
        if (store.listLibrary().none { it.spec.script.isNotBlank() }) return
        prefs.edit().putBoolean("asked_notif", true).apply()
        Snackbar.make(root, R.string.notif_permission_hint, Snackbar.LENGTH_LONG).show()
        notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** weblet://import?url=https%3A%2F%2Fexample.com%2Fwidget.weblet  — lets developers publish "Add to Weblet" links. */
    private fun handleIntent(i: Intent?) {
        val wantTab = i?.getIntExtra("tab", -1) ?: -1
        if (wantTab >= 0) { i?.removeExtra("tab"); tab = wantTab; tabsView.getTabAt(wantTab)?.select(); reload() }
        val data = i?.data ?: return
        if (data.scheme == "weblet" && data.host == "import") {
            val url = data.getQueryParameter("url")
            i.data = null
            if (url != null) downloadAndPreview(url)
        }
    }

    // ------------------------------------------------------------ lists

    private fun reload() {
        if (tab == 0) {
            val lib = store.listLibrary()
            adapter.rows = lib.map { pkg ->
                Row(
                    pkg.spec.name,
                    "v${pkg.version} · ${pkg.spec.author.ifEmpty { getString(R.string.unknown_author) }} · ${pkg.spec.cols}×${pkg.spec.rows}",
                    thumb(pkg), { showPackage(pkg, null, null) }, { v -> libraryMenu(v, pkg) },
                )
            }
            empty.text = getString(R.string.empty_library)
            empty.visibility = if (lib.isEmpty()) View.VISIBLE else View.GONE
        } else {
            val ps = store.listProjects()
            val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            adapter.rows = ps.map { p ->
                val sub = getString(R.string.project_sub, p.version, p.spec.cols, p.spec.rows,
                    try { df.format(Date(parseIso(p.modified))) } catch (e: Exception) { p.modified })
                Row(p.spec.name, sub, projectThumb(p), { openEditor(p.projectId) }, { v -> projectMenu(v, p) })
            }
            empty.text = getString(R.string.empty_projects)
            empty.visibility = if (ps.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun parseIso(s: String): Long =
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(s)!!.time

    private fun thumb(pkg: LoadedPackage): Bitmap? = try {
        WidgetUpdater.renderPackage(this, store, pkg, pkg.spec.cols * 74f - 4f, pkg.spec.rows * 74f - 4f, 1f)
    } catch (e: Exception) { null }

    private fun projectThumb(p: Project): Bitmap? = try {
        val bmps = p.assets.mapNotNull { (n, b) -> Assets.decode(b)?.let { n to it } }.toMap()
        Renderer.render(p.spec, bmps, p.spec.data.vars.associate { it.name to it.default }, p.spec.cols * 74f - 4f, p.spec.rows * 74f - 4f, 1f)
    } catch (e: Exception) { null }

    private fun snack(msg: String) = Snackbar.make(root, msg, Snackbar.LENGTH_LONG).show()

    private fun busy(b: Boolean) { progress.visibility = if (b) View.VISIBLE else View.GONE }

    private fun ui(block: () -> Unit) = runOnUiThread { if (!isFinishing && !isDestroyed) block() }

    // ------------------------------------------------------------ menus

    private fun showAddMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.new_project))
            menu.add(0, 2, 1, getString(R.string.import_url))
            menu.add(0, 3, 2, getString(R.string.import_file))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> newProjectDialog()
                    2 -> importUrlDialog()
                    3 -> pickFile.launch(arrayOf("*/*"))
                }
                true
            }
        }.show()
    }

    private fun libraryMenu(anchor: View, pkg: LoadedPackage) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.details))
            menu.add(0, 2, 1, getString(R.string.refresh_data)).isEnabled = pkg.spec.data.url.isNotEmpty()
            menu.add(0, 3, 2, getString(R.string.check_update)).isEnabled = store.sourceUrl(pkg.id) != null
            menu.add(0, 4, 3, getString(R.string.export_weblet))
            menu.add(0, 5, 4, getString(R.string.remove))
            menu.add(0, 6, 5, getString(R.string.add_home_help))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> showPackage(pkg, null, null)
                    2 -> { Refresh.now(this@MainActivity, true); snack(getString(R.string.refreshing)) }
                    3 -> store.sourceUrl(pkg.id)?.let { u -> downloadAndPreview(u) }
                    4 -> store.webletBytes(pkg.id)?.let { b -> export(b, "${pkg.id}-${pkg.version}.weblet") }
                    5 -> confirm(getString(R.string.remove_title, pkg.spec.name), getString(R.string.remove_msg)) {
                        store.removeWeblet(pkg.id); WidgetUpdater.updateAll(this@MainActivity); LiveService.refresh(this@MainActivity); reload()
                    }
                    6 -> showHomeScreenGuide(pkg.spec)
                }
                true
            }
        }.show()
    }

    private fun projectMenu(anchor: View, p: Project) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.edit))
            menu.add(0, 2, 1, getString(R.string.duplicate))
            menu.add(0, 3, 2, getString(R.string.export_wledit))
            menu.add(0, 4, 3, getString(R.string.delete))
            menu.add(0, 5, 1, getString(R.string.move_to_library))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> openEditor(p.projectId)
                    2 -> {
                        val copy = Packages.readWledit(Packages.writeWledit(p))
                        copy.projectId = store.newProjectId()
                        copy.spec.name = getString(R.string.copy_of, p.spec.name).take(40)
                        store.saveProject(copy); reload()
                    }
                    3 -> export(Packages.writeWledit(p), "${p.widgetId.ifEmpty { "project" }}.wledit")
                    4 -> confirm(getString(R.string.delete_title, p.spec.name), getString(R.string.delete_msg)) {
                        store.deleteProject(p.projectId); reload()
                    }
                    5 -> addProjectToLibrary(p)
                }
                true
            }
        }.show()
    }

    private fun addProjectToLibrary(p: Project) {
        try {
            val pkg = installProject(this, store, p)
            tab = 0; tabsView.getTabAt(0)?.select(); reload()
            MaterialAlertDialogBuilder(this).setTitle(R.string.installed_title_lib)
                .setMessage(getString(R.string.installed_msg, pkg.spec.name, pkg.version))
                .setNeutralButton(R.string.add_home_help) { _, _ -> showHomeScreenGuide(pkg.spec) }
                .setPositiveButton(R.string.close, null).show()
            maybeAskNotifications()
        } catch (e: ValidationException) {
            showError(getString(R.string.fix_before_export), e)
        } catch (e: Exception) {
            showError(getString(R.string.export_failed), e)
        }
    }

    private fun confirm(title: String, msg: String, ok: () -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(msg)
            .setPositiveButton(android.R.string.ok) { _, _ -> ok() }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun export(bytes: ByteArray, name: String) {
        pendingSave = bytes
        saveFile.launch(name)
    }

    private fun openEditor(id: String) = startActivity(Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_ID, id))

    // ------------------------------------------------------------ new project

    private fun slug(s: String): String {
        val x = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
        return if (x.isEmpty()) "widget" else x
    }

    private fun newProjectDialog() {
        var name = ""
        val f = field(getString(R.string.widget_name), "") { name = it }
        val box = FrameLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(f) }
        MaterialAlertDialogBuilder(this).setTitle(R.string.new_project).setView(box)
            .setPositiveButton(R.string.create) { _, _ ->
                val n = name.trim().ifEmpty { getString(R.string.my_widget) }.take(40)
                val spec = WidgetSpec(name = n, description = "", author = "")
                spec.elements += Element("text", text = "Hello, {{name}}!", textSize = 22, bold = true, maxLines = 2)
                spec.elements += Element("spacer", height = 4)
                spec.elements += Element("text", text = "Edit me in Weblet", textSize = 14, color = spec.style.accentColor)
                spec.data.vars += VarDef("name", "", "world")
                val p = Project(store.newProjectId(), slug(n), "1.0.0", spec, mutableMapOf(), nowIso(), nowIso())
                store.saveProject(p)
                openEditor(p.projectId)
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    // ------------------------------------------------------------ import

    private fun importUrlDialog() {
        var url = ""
        val f = field(getString(R.string.weblet_url_hint), "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { url = it.trim() }
        val box = FrameLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(f) }
        MaterialAlertDialogBuilder(this).setTitle(R.string.import_url).setMessage(R.string.import_url_msg).setView(box)
            .setPositiveButton(R.string.download) { _, _ -> downloadAndPreview(url) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun downloadAndPreview(url: String) {
        if (!Validation.isHttps(url)) { showMessage(getString(R.string.import_failed), getString(R.string.https_only)); return }
        busy(true)
        io.execute {
            try {
                val bytes = Net.download(url, Limits.MAX_PACKAGE_BYTES)
                val pkg = Packages.readWeblet(bytes)
                Assets.decodeAll(pkg.assets)
                ui { busy(false); showPackage(pkg, bytes, url) }
            } catch (e: Exception) {
                ui { busy(false); showError(getString(R.string.import_failed), e) }
            }
        }
    }

    private fun importFile(uri: Uri) {
        busy(true)
        io.execute {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { ins ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > Limits.MAX_PACKAGE_BYTES) throw ValidationException("File is too large")
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                } ?: throw ValidationException("Could not open file")
                when (Packages.kind(bytes)) {
                    "weblet" -> {
                        val pkg = Packages.readWeblet(bytes)
                        Assets.decodeAll(pkg.assets)
                        ui { busy(false); showPackage(pkg, bytes, null) }
                    }
                    "wledit" -> {
                        val p = Packages.readWledit(bytes)
                        p.projectId = store.newProjectId() // never overwrite an existing project
                        store.saveProject(p)
                        ui { busy(false); tab = 1; reload(); openEditor(p.projectId) }
                    }
                    else -> throw ValidationException("Not a .weblet or .wledit file")
                }
            } catch (e: Exception) {
                ui { busy(false); showError(getString(R.string.import_failed), e) }
            }
        }
    }

    // ------------------------------------------------------------ package dialog

    private fun hostOf(u: String) = try { URI(u).host ?: u } catch (e: Exception) { u }

    /** bytes != null => an import candidate (offers Add/Replace); otherwise shows an installed widget's details. */
    private fun showPackage(pkg: LoadedPackage, bytes: ByteArray?, source: String?) {
        val spec = pkg.spec
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(8)) }
        val bmp = try { WidgetUpdater.renderPackage(this, store, pkg, spec.cols * 74f - 4f, spec.rows * 74f - 4f, 2f) } catch (e: Exception) { null }
        body.addView(ImageView(this).apply {
            setImageBitmap(bmp)
            contentDescription = getString(R.string.preview_of, spec.name)
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(160)).apply { bottomMargin = dp(12) })

        val installed = store.listLibrary().firstOrNull { it.id == pkg.id }
        val d = spec.data
        val lines = mutableListOf<String>()
        lines += getString(R.string.by_author, pkg.version, spec.author.ifEmpty { getString(R.string.unknown_author) })
        if (spec.description.isNotEmpty()) lines += spec.description
        lines += ""
        lines += getString(R.string.info_id, pkg.id)
        lines += getString(R.string.info_size, spec.cols, spec.rows)
        if (spec.script.isNotBlank()) lines += getString(R.string.info_script)
        lines += if (d.url.isNotEmpty() && d.vars.isNotEmpty()) getString(R.string.info_network, hostOf(d.url), d.refreshMinutes)
        else getString(R.string.info_no_network)
        if (spec.tapUrl.isNotEmpty()) lines += getString(R.string.info_tap, spec.tapUrl)
        if (spec.tapZones.isNotEmpty()) lines += "Tap zones: " + TapZones.format(spec.tapZones)
        if (bytes != null && installed != null) lines += getString(R.string.info_replace, installed.version)
        if (bytes == null) {
            val c = store.loadVars(pkg.id)
            if (c != null && c.time > 0) lines += getString(R.string.info_updated, DateFormat.getDateTimeInstance().format(Date(c.time)))
            if (c != null && c.error.isNotEmpty()) lines += getString(R.string.info_error, c.error)
        }
        lines += ""
        lines += "SHA-256: ${pkg.sha256}"
        lines += ""
        lines += getString(R.string.info_safe)
        body.addView(TextView(this).apply {
            text = lines.joinToString("\n")
            setTextIsSelectable(true)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
        })

        val b = MaterialAlertDialogBuilder(this).setTitle(spec.name).setView(ScrollView(this).apply { addView(body) })
        if (bytes != null) {
            b.setPositiveButton(if (installed != null) getString(R.string.replace) else getString(R.string.add_to_library)) { _, _ ->
                store.installWeblet(bytes, pkg, source)
                WidgetUpdater.updateAll(this)
                if (d.url.isNotEmpty()) Refresh.now(this, true)
                LiveService.refresh(this)
                tab = 0; tabsView.getTabAt(0)?.select(); reload()
                maybeAskNotifications()
                snack(getString(R.string.added_hint))
            }.setNegativeButton(android.R.string.cancel, null)
        } else {
            b.setPositiveButton(R.string.close, null)
        }
        b.show()
    }

    private fun showAbout() = startActivity(Intent(this, AboutActivity::class.java))
}
