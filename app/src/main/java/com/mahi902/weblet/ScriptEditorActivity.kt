package com.mahi902.weblet

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.min

/** Code editor for a project's script with live Run/Test preview, console and clear error reporting. */
class ScriptEditorActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var project: Project
    private lateinit var code: CodeEditText
    private lateinit var preview: ImageView
    private lateinit var console: TextView
    private lateinit var status: TextView
    private val main = Handler(Looper.getMainLooper())
    private var runner: ScriptRunner? = null
    private val previewLog = java.util.Collections.synchronizedList(ArrayList<String>())
    @Volatile private var lastClickKey = ""
    @Volatile private var lastFrame: Frame? = null

    private fun previewNote(msg: String) {
        previewLog += msg
        while (previewLog.size > 10) previewLog.removeAt(0)
        main.post { lastFrame?.let { if (!isFinishing && !isDestroyed) showConsole(it) } }
    }
    @Volatile private var rects: Map<String, RectF> = emptyMap()
    @Volatile private var bmpW = 1
    @Volatile private var bmpH = 1
    private val bitmaps = HashMap<String, Bitmap>()
    private val saveTask = Runnable { saveNow() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        store = Store(this)
        val p = intent.getStringExtra(EditorActivity.EXTRA_ID)?.let { store.loadProject(it) }
        if (p == null) { finish(); return }
        project = p
        for ((n, b) in project.assets) Assets.decode(b)?.let { bitmaps[n] = it }
        buildUi()
    }

    override fun onPause() {
        super.onPause()
        if (::project.isInitialized) saveNow()
    }

    override fun onDestroy() {
        runner?.stop()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun saveNow() {
        project.spec.script = code.text?.toString() ?: ""
        try { store.saveProject(project) } catch (e: Exception) { /* shown on next explicit action */ }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        root.addView(MaterialToolbar(this).apply {
            title = getString(R.string.script_editor)
            subtitle = project.spec.name
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            navigationContentDescription = getString(R.string.back)
            setNavigationOnClickListener { finish() }
        })

        val holder = FrameLayout(this).apply {
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurfaceVariant))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = getString(R.string.preview_note) }
        holder.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150), Gravity.CENTER))
        root.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(4), dp(8), dp(0)) }
        bar.addView(MaterialButton(this).apply { text = getString(R.string.run); setIconResource(android.R.drawable.ic_media_play); setOnClickListener { run() } })
        bar.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.stop); setOnClickListener { stopRun(getString(R.string.script_stopped)) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        bar.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.test_update); setOnClickListener {
                val r = runner
                if (r == null) previewNote("Press Run first") else { previewNote("Test update: running onUpdate handlers"); r.update { } }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        bar.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.test_notification_tap); setOnClickListener {
                val r = runner; val k = lastClickKey
                if (r == null || k.isEmpty()) previewNote("No notification with onClick yet: call widget.notify(..., { onClick: fn })")
                else { previewNote("Test notification tap: running onClick"); r.click(k) }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        bar.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = getString(R.string.examples); setOnClickListener { pickExample() }
        })
        bar.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = getString(R.string.api_reference); setOnClickListener { showMessage(getString(R.string.api_reference), ApiDocs.text) }
        })
        root.addView(android.widget.HorizontalScrollView(this).apply { addView(bar) })

        status = TextView(this).apply { textSize = 12f; setPadding(dp(16), dp(2), dp(16), 0); setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)) }
        root.addView(status)
        console = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            setPadding(dp(16), dp(4), dp(16), dp(4))
            maxLines = 5
            text = getString(R.string.console_empty)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setTextIsSelectable(true)
        }
        root.addView(console)

        code = CodeEditText(this)
        Symbols.suggestOn(code)
        code.setCode(project.spec.script)
        code.onCodeChanged = { src ->
            val prob = if (src.isBlank()) null else ScriptEngine.check(src)
            code.errorLine = prob?.line ?: -1
            status.text = if (prob != null) "Line ${prob.line}: ${prob.message}" else getString(R.string.script_syntax_ok)
            status.setTextColor(if (prob != null) 0xFFE53935.toInt() else themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            main.removeCallbacks(saveTask); main.postDelayed(saveTask, 600)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(code, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        preview.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val vw = v.width.toFloat(); val vh = v.height.toFloat()
                val scale = min(vw / bmpW, vh / bmpH)
                val ox = (vw - bmpW * scale) / 2f; val oy = (vh - bmpH * scale) / 2f
                val bx = (ev.x - ox) / scale; val by = (ev.y - oy) / scale
                val hit = rects.entries.filter { it.value.contains(bx, by) }.minByOrNull { it.value.height() }?.key ?: ""
                runner?.tap(hit)
                v.performClick()
            }
            true
        }
        renderStatic()
    }

    private fun renderStatic() {
        val s = project.spec
        val vars = s.data.vars.associate { it.name to it.default }
        val r = Renderer.renderLayout(s, bitmaps, vars, s.cols * 74f - 4f, s.rows * 74f - 4f, resources.displayMetrics.density * 1.4f)
        showBitmap(r.bitmap, r.rects)
    }

    private fun showBitmap(b: Bitmap, r: Map<String, RectF>) {
        rects = r; bmpW = b.width; bmpH = b.height
        preview.setImageBitmap(b)
    }

    private fun stopRun(msg: String) {
        runner?.stop(); runner = null
        status.text = msg
    }

    private fun run() {
        stopRun("")
        val src = code.text?.toString() ?: ""
        project.spec.script = src
        val prob = if (src.isBlank()) ScriptProblem(0, "The script is empty") else ScriptEngine.check(src)
        if (prob != null) { showProblems(listOf(prob)); return }
        val s = project.spec
        val vars = s.data.vars.associate { it.name to it.default }
        val dens = resources.displayMetrics.density * 1.4f
        previewLog.clear(); lastClickKey = ""
        val env = ScriptEnv(vars = { vars }, storage = MemoryKV(),
            requestUpdate = { previewNote("requestUpdate(): runs onUpdate on a real widget when the setting is on"); runner?.update { } },
            launch = s.launch, zoneAreas = s.tapZones.map { it.area }.toSet(),
            notify = { t, x, o ->
                if (o.clickKey.isNotEmpty()) lastClickKey = o.clickKey
                previewNote("notify: \"$t\" \"$x\"" + (if (o.sound) " +sound" else "") + (if (o.url.isNotEmpty()) " tap→${o.url}" else "") +
                    (if (o.app.isNotEmpty()) " tap→open app ${o.app}" else "") + (if (o.link.isNotEmpty()) " tap→${o.link}" else "") +
                    (if (o.clickKey.isNotEmpty()) " tap→onClick (use Test notification tap)" else ""))
            },
            playSound = { n -> previewNote("playSound: $n") })
        val session = ScriptSession(src, s.elementTypes(), env)
        val r = ScriptRunner(session) { f ->
            lastFrame = f
            val out = Renderer.renderLayout(s, bitmaps, vars, s.cols * 74f - 4f, s.rows * 74f - 4f, dens, f.overrides)
            main.post { if (!isFinishing && !isDestroyed) { showBitmap(out.bitmap, out.rects); showConsole(f) } }
        }
        runner = r
        status.text = getString(R.string.script_ok)
        status.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        r.start()
    }

    private fun showConsole(f: Frame) {
        val lines = ArrayList<String>()
        f.problems.forEach { lines += (if (it.line > 0) "Line ${it.line}: " else "") + it.message }
        lines += f.logs.takeLast(20)
        synchronized(previewLog) { lines += previewLog.toList() }
        console.text = if (lines.isEmpty()) getString(R.string.console_empty) else lines.joinToString("\n")
        console.setTextColor(if (f.problems.isNotEmpty()) 0xFFE53935.toInt() else themeColor(com.google.android.material.R.attr.colorOnSurface))
        if (f.problems.isNotEmpty()) {
            code.errorLine = f.problems.firstOrNull { it.line > 0 }?.line ?: -1
            status.text = f.problems.first().message
            status.setTextColor(0xFFE53935.toInt())
        }
    }

    private fun showProblems(list: List<ScriptProblem>) {
        console.text = list.joinToString("\n") { (if (it.line > 0) "Line ${it.line}: " else "") + it.message }
        console.setTextColor(0xFFE53935.toInt())
        code.errorLine = list.firstOrNull { it.line > 0 }?.line ?: -1
    }

    private fun pickExample() {
        val names = Examples.all.map { it.name + " – " + it.blurb }.toTypedArray()
        MaterialAlertDialogBuilder(this).setTitle(R.string.examples).setItems(names) { _, i ->
            val ex = Examples.all[i]
            fun apply() {
                stopRun("")
                project.spec.elements.clear()
                project.spec.elements.addAll(ex.elements())
                project.assets.clear(); bitmaps.clear()
                code.setCode(ex.script)
                project.spec.script = ex.script
                saveNow()
                renderStatic()
                Toast.makeText(this, ex.name, Toast.LENGTH_SHORT).show()
            }
            if ((code.text?.isNotBlank() == true) || project.spec.elements.isNotEmpty()) {
                MaterialAlertDialogBuilder(this).setTitle(R.string.example_apply_title).setMessage(R.string.example_apply_msg)
                    .setPositiveButton(android.R.string.ok) { _, _ -> apply() }.setNegativeButton(android.R.string.cancel, null).show()
            } else apply()
        }.show()
    }
}
