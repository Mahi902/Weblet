package com.mahi902.weblet

import android.graphics.Bitmap
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.UUID
import kotlin.math.min

/** Editor for .wledit projects: live preview, elements, data source, export to .weblet / .wledit. */
private fun colorList(t: String) = t.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
private fun splitList(t: String) = t.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

class EditorActivity : AppCompatActivity() {
    companion object { const val EXTRA_ID = "projectId" }

    private lateinit var store: Store
    private lateinit var project: Project
    private lateinit var preview: ImageView
    private lateinit var elementsBox: LinearLayout
    private lateinit var varsBox: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val bitmaps = HashMap<String, Bitmap>()
    private var testVars: Map<String, String> = emptyMap()
    private var pendingImage: Element? = null
    private var pendingBg = false
    private var pendingSave: ByteArray? = null
    private val previewRunnable = Runnable { refreshPreview() }
    private var reloadOnResume = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val el = pendingImage
        val bg = pendingBg
        pendingImage = null; pendingBg = false
        if (uri != null && (el != null || bg)) importImage(uri, el)
    }
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val b = pendingSave
        pendingSave = null
        if (uri != null && b != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(b) }
                Toast.makeText(this, R.string.saved_file, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { showError(getString(R.string.export_failed), e) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        store = Store(this)
        val p = intent.getStringExtra(EXTRA_ID)?.let { store.loadProject(it) }
        if (p == null) { Toast.makeText(this, R.string.project_missing, Toast.LENGTH_LONG).show(); finish(); return }
        project = p
        buildUi()
        refreshPreview()
    }

    override fun onPause() {
        super.onPause()
        if (::project.isInitialized) save(false)
    }

    override fun onResume() {
        super.onResume()
        if (reloadOnResume && ::project.isInitialized) {
            reloadOnResume = false
            store.loadProject(project.projectId)?.let { project = it; bitmaps.clear(); buildUi(); refreshPreview() }
        }
    }

    private fun save(toast: Boolean): Boolean = try {
        store.saveProject(project)
        if (toast) Toast.makeText(this, R.string.project_saved, Toast.LENGTH_SHORT).show()
        true
    } catch (e: Exception) {
        showError(getString(R.string.save_failed), e); false
    }

    private fun schedulePreview() {
        handler.removeCallbacks(previewRunnable)
        handler.postDelayed(previewRunnable, 120)
    }

    // ------------------------------------------------------------ UI

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        root.addView(MaterialToolbar(this).apply {
            title = getString(R.string.edit_widget)
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            navigationContentDescription = getString(R.string.back)
            setNavigationOnClickListener { finish() }
            menu.add(0, 1, 0, R.string.save)
            menu.add(0, 2, 1, R.string.install_local)
            menu.add(0, 3, 2, R.string.export_weblet)
            menu.add(0, 4, 3, R.string.export_wledit)
            menu.add(0, 5, 4, R.string.publish_help)
            setOnMenuItemClickListener { onMenu(it) }
        })
        val scroll = ScrollView(this)
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(48)) }
        scroll.addView(c)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // preview
        val holder = FrameLayout(this).apply {
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurfaceVariant))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        holder.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        c.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c.addView(hintText(getString(R.string.preview_note)))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(MaterialButton(this).apply {
            text = getString(R.string.add_to_library_btn)
            setIconResource(android.R.drawable.ic_menu_add)
            setOnClickListener { installLocal() }
        })
        actions.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.add_home_help)
            setOnClickListener { showHomeScreenGuide(project.spec) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        c.addView(android.widget.HorizontalScrollView(this).apply { addView(actions) })

        val s = project.spec

        c.addView(section(R.string.sec_widget))
        c.addView(field(getString(R.string.widget_name), s.name, validator = { if (it.isBlank() || it.length > 40) "1–40 characters" else null }) { s.name = it; schedulePreview() })
        c.addView(field(getString(R.string.description), s.description, multiline = true, validator = { if (it.length > 200) "At most 200 characters" else null }) { s.description = it })
        c.addView(field(getString(R.string.author), s.author) { s.author = it })
        c.addView(field(getString(R.string.widget_id), project.widgetId, validator = { if (Rx.id.matches(it)) null else "a-z, 0-9, . _ - (max 64)" }) { project.widgetId = it })
        c.addView(field(getString(R.string.version), project.version, validator = { if (Rx.version.matches(it)) null else "Use 1.0.0 format" }) { project.version = it })

        c.addView(section(R.string.sec_size))
        val sizes = listOf("1", "2", "3", "4")
        c.addView(spinnerRow(getString(R.string.columns), sizes, s.cols - 1) { s.cols = it + 1; schedulePreview() })
        c.addView(spinnerRow(getString(R.string.rows), sizes, s.rows - 1) { s.rows = it + 1; schedulePreview() })
        c.addView(colorField(getString(R.string.background), s.style.background) { s.style.background = it; schedulePreview() })
        c.addView(colorField(getString(R.string.text_color), s.style.textColor) { s.style.textColor = it; schedulePreview() })
        c.addView(colorField(getString(R.string.accent_color), s.style.accentColor) { s.style.accentColor = it; schedulePreview() })
        c.addView(intField(getString(R.string.corner_radius), s.style.cornerRadius, 0, 40) { s.style.cornerRadius = it; schedulePreview() })
        c.addView(intField(getString(R.string.padding), s.style.padding, 0, 32) { s.style.padding = it; schedulePreview() })
        // Old files used background2 for a two-colour gradient; fold it into the new colour list.
        if (s.style.background2.isNotEmpty() && s.style.gradientColors.isEmpty()) {
            s.style.gradientColors = mutableListOf(s.style.background, s.style.background2); s.style.background2 = ""
        }
        val bgMode = when { s.style.bgImage.isNotEmpty() -> 2; s.style.gradientColors.size >= 2 -> 1; else -> 0 }
        c.addView(spinnerRow(getString(R.string.bg_type), listOf(getString(R.string.bg_solid), getString(R.string.bg_gradient), getString(R.string.bg_image)), bgMode) { i ->
            if (i != bgMode) {
                when (i) {
                    0 -> { s.style.gradientColors.clear(); s.style.bgImage = "" }
                    1 -> {
                        s.style.bgImage = ""
                        if (s.style.gradientColors.size < 2) s.style.gradientColors = mutableListOf(s.style.background, "#FF000000")
                    }
                    2 -> { s.style.gradientColors.clear(); pendingBg = true; pickImage.launch(arrayOf("image/*")) }
                }
                schedulePreview()
                if (i != 2) buildUi()
            }
        })
        if (bgMode == 1) {
            c.addView(field(getString(R.string.gradient_colors), s.style.gradientColors.joinToString(", "), InputType.TYPE_CLASS_TEXT,
                validator = { t -> val l = colorList(t); if (l.size !in 2..6 || l.any { !Rx.color.matches(it) }) "2–6 colours like #FF3366, #FF6699 (comma-separated)" else null }) {
                val l = colorList(it)
                if (l.size in 2..6 && l.all { x -> Rx.color.matches(x) }) { s.style.gradientColors = l.toMutableList(); schedulePreview() }
            })
            c.addView(intField(getString(R.string.gradient_angle), s.style.gradientAngle, 0, 359) { s.style.gradientAngle = it; schedulePreview() })
            c.addView(hintText(getString(R.string.gradient_angle_hint)))
        }
        if (bgMode == 2) {
            c.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = getString(R.string.bg_choose_image); setOnClickListener { pendingBg = true; pickImage.launch(arrayOf("image/*")) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
            val fits = listOf("cover", "contain", "stretch")
            c.addView(spinnerRow(getString(R.string.bg_fit), listOf(getString(R.string.bg_fit_cover), getString(R.string.bg_fit_contain), getString(R.string.bg_fit_stretch)), fits.indexOf(s.style.bgImageFit).coerceAtLeast(0)) { s.style.bgImageFit = fits[it]; schedulePreview() })
            c.addView(intField(getString(R.string.bg_dim), s.style.bgImageDim, 0, 80) { s.style.bgImageDim = it; schedulePreview() })
        }
        c.addView(colorField(getString(R.string.border_color), s.style.borderColor, allowEmpty = true) { s.style.borderColor = it; schedulePreview() })
        c.addView(intField(getString(R.string.border_width), s.style.borderWidth, 0, 8) { s.style.borderWidth = it; schedulePreview() })
        c.addView(spinnerRow(getString(R.string.font), Fonts.labels, FONT_FAMILIES.indexOf(s.style.fontFamily).coerceAtLeast(0)) { s.style.fontFamily = FONT_FAMILIES[it]; schedulePreview() })

        c.addView(section(R.string.sec_elements))
        elementsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(elementsBox)
        c.addView(MaterialButton(this).apply {
            text = getString(R.string.add_element)
            setOnClickListener { addElementMenu(it) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        rebuildElements()

        c.addView(section(R.string.sec_script))
        c.addView(hintText(getString(R.string.script_help)))
        c.addView(hintText(if (s.script.isBlank()) getString(R.string.script_none) else getString(R.string.script_lines, s.script.lines().size)))
        val scriptRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scriptRow.addView(MaterialButton(this).apply {
            text = getString(R.string.open_script_editor)
            setOnClickListener {
                save(false)
                reloadOnResume = true
                startActivity(Intent(this@EditorActivity, ScriptEditorActivity::class.java).putExtra(EXTRA_ID, project.projectId))
            }
        })
        if (s.script.isNotBlank()) scriptRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.remove_script)
            setOnClickListener { s.script = ""; save(false); buildUi(); refreshPreview() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        c.addView(android.widget.HorizontalScrollView(this).apply { addView(scriptRow) })

        c.addView(section(R.string.sec_data))
        c.addView(hintText(getString(R.string.data_help)))
        c.addView(field(getString(R.string.data_url), s.data.url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            validator = { if (it.isEmpty() || Validation.isHttps(it)) null else "Must be a valid https:// address" }) { s.data.url = it.trim() })
        c.addView(intField(getString(R.string.refresh_minutes), s.data.refreshMinutes, Limits.MIN_REFRESH, Limits.MAX_REFRESH) { s.data.refreshMinutes = it })
        varsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(varsBox)
        rebuildVars()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(MaterialButton(this).apply {
            text = getString(R.string.add_variable)
            setOnClickListener {
                if (s.data.vars.size >= Limits.MAX_VARS) return@setOnClickListener
                var n = "value"; var i = 2
                while (s.data.vars.any { it.name == n }) n = "value${i++}"
                s.data.vars += VarDef(n, "", "")
                rebuildVars()
            }
        })
        row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.test_fetch)
            setOnClickListener { testFetch() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        c.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        c.addView(section(R.string.sec_tap))
        c.addView(field(getString(R.string.tap_url), s.tapUrl, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            validator = { if (it.isEmpty() || Validation.isHttps(it)) null else "Must be a valid https:// address" }) { s.tapUrl = it.trim() })
        c.addView(field(getString(R.string.tap_zones), TapZones.format(s.tapZones), InputType.TYPE_CLASS_TEXT,
            validator = { t ->
                val z = TapZones.parse(t)
                val bad = z.firstOrNull {
                    it.area !in TapZones.ALL || (it.url.isNotEmpty() && !Validation.isHttps(it.url)) ||
                        (it.app.isNotEmpty() && !Launching.appRx.matches(it.app)) || (it.link.isNotEmpty() && !Launching.validLink(it.link))
                }
                if (bad != null) "Use e.g. left=script; right=https://…; center=app:com.spotify.music; top=tel:+123 (areas: ${TapZones.ALL.joinToString()})" else null
            }) { s.tapZones.clear(); s.tapZones.addAll(TapZones.parse(it)) })
        c.addView(field(getString(R.string.allowed_apps), s.launch.apps.joinToString(", "), InputType.TYPE_CLASS_TEXT,
            validator = { t -> val l = splitList(t); if (l.size > Launching.MAX_APPS || l.any { !Launching.appRx.matches(it) }) "Package names like com.spotify.music, comma-separated (max ${Launching.MAX_APPS})" else null }) {
            s.launch.apps.clear(); s.launch.apps.addAll(splitList(it))
        })
        c.addView(field(getString(R.string.allowed_links), s.launch.schemes.joinToString(", "), InputType.TYPE_CLASS_TEXT,
            validator = { t -> val l = splitList(t).map { it.lowercase() }; if (l.size > Launching.MAX_SCHEMES || l.any { !Launching.schemeRx.matches(it) || it in Launching.BLOCKED }) "Link types like tel, sms, mailto, geo, spotify (https is always allowed)" else null }) {
            s.launch.schemes.clear(); s.launch.schemes.addAll(splitList(it).map { x -> x.lowercase() })
        })
        setContentView(root)
    }

    private fun section(res: Int): TextView = TextView(this).apply {
        setText(res)
        textSize = 18f
        isAccessibilityHeading = true
        setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        setPadding(0, dp(24), 0, dp(4))
    }

    // ------------------------------------------------------------ preview

    private fun refreshPreview() {
        val s = project.spec
        bitmaps.keys.retainAll(project.assets.keys)
        for ((n, b) in project.assets) if (!bitmaps.containsKey(n)) Assets.decode(b)?.let { bitmaps[n] = it }
        val vars = s.data.vars.associate { it.name to it.default } + testVars
        val wDp = s.cols * 74f - 4f
        val hDp = s.rows * 74f - 4f
        val dens = resources.displayMetrics.density
        val zoom = 1.4f
        val bmp = Renderer.render(s, bitmaps, vars, wDp, hDp, dens * zoom)
        preview.setImageBitmap(bmp)
        val maxW = resources.displayMetrics.widthPixels - dp(56)
        val w = min((wDp * dens * zoom).toInt(), maxW)
        preview.layoutParams = FrameLayout.LayoutParams(w, (w * hDp / wDp).toInt(), android.view.Gravity.CENTER)
        preview.contentDescription = getString(R.string.preview_of, Renderer.describe(s, vars))
    }

    // ------------------------------------------------------------ elements

    private fun rebuildElements() {
        elementsBox.removeAllViews()
        val els = project.spec.elements
        if (els.isEmpty()) elementsBox.addView(hintText(getString(R.string.no_elements)))
        els.forEachIndexed { i, el -> elementsBox.addView(elementRow(i, el)) }
    }

    private fun elementLabel(el: Element): String = when (el.type) {
        "text" -> getString(R.string.el_text, el.text.replace('\n', ' ').take(32))
        "image" -> getString(R.string.el_image, el.asset.removePrefix("assets/"))
        "divider" -> getString(R.string.el_divider)
        "progress" -> getString(R.string.el_progress, el.id.ifEmpty { "${el.value}%" })
        else -> getString(R.string.el_spacer, el.height)
    }

    private fun elementRow(i: Int, el: Element): View {
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
        line.addView(TextView(this).apply {
            text = elementLabel(el)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            minHeight = dp(48)
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            contentDescription = getString(R.string.edit_element, elementLabel(el))
            setOnClickListener { editElement(el) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val els = project.spec.elements
        line.addView(textButton("↑", getString(R.string.move_up)) {
            if (i > 0) { Collections.swap(els, i, i - 1); rebuildElements(); schedulePreview() }
        })
        line.addView(textButton("↓", getString(R.string.move_down)) {
            if (i < els.size - 1) { Collections.swap(els, i, i + 1); rebuildElements(); schedulePreview() }
        })
        line.addView(textButton("✕", getString(R.string.delete_element)) {
            els.remove(el); rebuildElements(); schedulePreview()
        })
        card.addView(line)
        return card
    }

    private fun addElementMenu(anchor: View) {
        if (project.spec.elements.size >= Limits.MAX_ELEMENTS) {
            Toast.makeText(this, R.string.too_many_elements, Toast.LENGTH_SHORT).show(); return
        }
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, R.string.type_text)
            menu.add(0, 2, 1, R.string.type_image)
            menu.add(0, 3, 2, R.string.type_divider)
            menu.add(0, 4, 3, R.string.type_spacer)
            menu.add(0, 5, 4, R.string.type_progress)
            setOnMenuItemClickListener {
                val els = project.spec.elements
                when (it.itemId) {
                    1 -> { val e = Element("text", text = "New text"); els += e; rebuildElements(); schedulePreview(); editElement(e) }
                    2 -> {
                        if (project.assets.size >= Limits.MAX_ASSETS) Toast.makeText(this@EditorActivity, R.string.too_many_images, Toast.LENGTH_SHORT).show()
                        else { pendingImage = Element("image", height = 48); pickImage.launch(arrayOf("image/*")) }
                    }
                    3 -> { els += Element("divider"); rebuildElements(); schedulePreview() }
                    4 -> { els += Element("spacer", height = 8); rebuildElements(); schedulePreview() }
                    5 -> { els += Element("progress", height = 8, value = 40); rebuildElements(); schedulePreview() }
                }
                true
            }
        }.show()
    }

    private fun alignRow(el: Element): View {
        val opts = listOf("start", "center", "end")
        val labels = listOf(getString(R.string.align_start), getString(R.string.align_center), getString(R.string.align_end))
        return spinnerRow(getString(R.string.alignment), labels, opts.indexOf(el.align).coerceAtLeast(0)) { el.align = opts[it]; schedulePreview() }
    }

    private fun editElement(el: Element) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(8)) }
        if (el.type == "text" || el.type == "image" || el.type == "progress") {
            box.addView(field(getString(R.string.element_id), el.id,
                validator = { if (it.isEmpty() || (Rx.elementId.matches(it) && it != "widget")) null else "Letters, digits, _ or - (start with a letter)" }) { el.id = it.trim() })
        }
        when (el.type) {
            "progress" -> {
                box.addView(intField(getString(R.string.progress_value), el.value, 0, 100) { el.value = it; schedulePreview() })
                box.addView(intField(getString(R.string.progress_height), el.height, 2, 60) { el.height = it; schedulePreview() })
                box.addView(colorField(getString(R.string.color_override), el.color, allowEmpty = true) { el.color = it; schedulePreview() })
            }
            "text" -> {
                box.addView(field(getString(R.string.text_content), el.text, multiline = true,
                    validator = { if (it.length > Limits.MAX_TEXT) "Too long" else null }) { el.text = it; schedulePreview() })
                box.addView(hintText(getString(R.string.template_help)))
                box.addView(intField(getString(R.string.text_size), el.textSize, 8, 64) { el.textSize = it; schedulePreview() })
                box.addView(intField(getString(R.string.max_lines), el.maxLines, 1, 10) { el.maxLines = it; schedulePreview() })
                box.addView(colorField(getString(R.string.color_override), el.color, allowEmpty = true) { el.color = it; schedulePreview() })
                box.addView(alignRow(el))
                box.addView(MaterialSwitch(this).apply {
                    text = getString(R.string.bold)
                    isChecked = el.bold
                    setOnCheckedChangeListener { _, v -> el.bold = v; schedulePreview() }
                    setPadding(0, dp(12), 0, dp(12))
                })
                box.addView(MaterialSwitch(this).apply {
                    text = getString(R.string.italic)
                    isChecked = el.italic
                    setOnCheckedChangeListener { _, v -> el.italic = v; schedulePreview() }
                    setPadding(0, dp(12), 0, dp(12))
                })
            }
            "image" -> {
                box.addView(intField(getString(R.string.image_height), el.height, 8, 200) { el.height = it; schedulePreview() })
                box.addView(alignRow(el))
                box.addView(MaterialButton(this).apply {
                    text = getString(R.string.replace_image)
                    setOnClickListener { pendingImage = el; pickImage.launch(arrayOf("image/*")) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            }
            "spacer" -> box.addView(intField(getString(R.string.spacer_height), el.height, 1, 100) { el.height = it; schedulePreview() })
            else -> box.addView(hintText(getString(R.string.divider_help)))
        }
        MaterialAlertDialogBuilder(this).setTitle(R.string.edit_element_title).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.done) { _, _ -> rebuildElements(); schedulePreview() }
            .setOnDismissListener { rebuildElements(); schedulePreview() }.show()
    }

    private fun importImage(uri: Uri, el: Element?) {
        try {
            val raw = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw ValidationException("Could not open image")
            if (raw.size > 12_000_000) throw ValidationException("Image is too large (max 12 MB)")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ValidationException("That file is not a supported image")
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            var bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw ValidationException("Could not decode image")
            val longest = maxOf(bmp.width, bmp.height)
            val maxSide = if (el == null) 900 else 512
            if (longest > maxSide) {
                val f = maxSide.toFloat() / longest
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
            }
            var out = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            var ext = "png"
            if (out.size > Limits.MAX_ASSET_BYTES) {
                val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                out = ByteArrayOutputStream().also { bmp.compress(fmt, 85, it) }.toByteArray()
                ext = "webp"
            }
            if (out.size > Limits.MAX_ASSET_BYTES) throw ValidationException("Image is still too large after compression")
            val name = "assets/img-" + UUID.randomUUID().toString().take(8) + "." + ext
            project.assets[name] = out
            if (el == null) project.spec.style.bgImage = name
            else {
                el.asset = name
                if (!project.spec.elements.contains(el)) project.spec.elements += el
            }
            rebuildElements(); schedulePreview()
            if (el == null) { save(false); buildUi() }
        } catch (e: Exception) {
            showError(getString(R.string.image_failed), e)
        }
    }

    // ------------------------------------------------------------ data

    private fun rebuildVars() {
        varsBox.removeAllViews()
        val vars = project.spec.data.vars
        vars.forEach { v ->
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            }
            val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(8)) }
            b.addView(field(getString(R.string.var_name), v.name, validator = { if (Rx.varName.matches(it)) null else "Letters, digits, _ (start with a letter)" }) { v.name = it; schedulePreview() })
            b.addView(field(getString(R.string.var_path), v.path, validator = { if (Rx.path.matches(it)) null else "Like main.temp or items.0.title" }) { v.path = it })
            b.addView(field(getString(R.string.var_default), v.default) { v.default = it; schedulePreview() })
            b.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = getString(R.string.remove_variable)
                setOnClickListener { vars.remove(v); rebuildVars(); schedulePreview() }
            })
            card.addView(b)
            varsBox.addView(card)
        }
    }

    private fun testFetch() {
        val d = project.spec.data
        val problems = Validation.validate(project.spec, project.assets.keys).filter { it.contains("Data") || it.contains("ariable") || it.contains("path") }
        if (d.url.isEmpty() || d.vars.isEmpty()) { showMessage(getString(R.string.test_fetch), getString(R.string.test_need_url)); return }
        if (problems.isNotEmpty()) { showMessage(getString(R.string.test_fetch), problems.joinToString("\n") { "• $it" }); return }
        val copy = DataSource(d.url, d.refreshMinutes, d.vars.map { VarDef(it.name, it.path, it.default) }.toMutableList())
        Toast.makeText(this, R.string.fetching, Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val r = Net.fetchVars(copy)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    testVars = r
                    refreshPreview()
                    showMessage(getString(R.string.test_fetch), r.entries.joinToString("\n") { "${it.key} = ${it.value}" })
                }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing && !isDestroyed) showError(getString(R.string.test_fetch), e) }
            }
        }.start()
    }

    // ------------------------------------------------------------ menu actions

    private fun onMenu(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> save(true)
            2 -> installLocal()
            3 -> buildWeblet()?.let { exportBytes(it, "${project.widgetId}-${project.version}.weblet") }
            4 -> if (save(false)) exportBytes(Packages.writeWledit(project), "${project.widgetId}.wledit")
            5 -> showMessage(getString(R.string.publish_help), getString(R.string.publish_help_text))
        }
        return true
    }

    private fun exportBytes(b: ByteArray, name: String) { pendingSave = b; saveFile.launch(name) }

    /** Validates and produces the immutable .weblet bytes, or shows what must be fixed. */
    private fun buildWeblet(): ByteArray? = try {
        save(false)
        Packages.writeWeblet(project.spec, project.widgetId, project.version, project.assets, nowIso())
    } catch (e: ValidationException) {
        showError(getString(R.string.fix_before_export), e); null
    }

    /** Moves the widget from Projects into the Library (the editable project is kept). */
    private fun installLocal() {
        if (!save(false)) return
        try {
            val pkg = installProject(this, store, project)
            MaterialAlertDialogBuilder(this).setTitle(R.string.installed_title_lib)
                .setMessage(getString(R.string.installed_msg, pkg.spec.name, pkg.version))
                .setPositiveButton(R.string.open_library) { _, _ ->
                    startActivity(Intent(this, MainActivity::class.java).putExtra("tab", 0).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    finish()
                }
                .setNeutralButton(R.string.add_home_help) { _, _ -> showHomeScreenGuide(pkg.spec) }
                .setNegativeButton(R.string.close, null).show()
        } catch (e: ValidationException) {
            showError(getString(R.string.fix_before_export), e)
        } catch (e: Exception) {
            showError(getString(R.string.export_failed), e)
        }
    }
}
