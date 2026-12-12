package com.mahi902.weblet

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.MetricAffectingSpan
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** A symbol glyph drawn with the Material Symbols font; size and colour come from the surrounding text. */
class SymbolSpan(private val tf: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) { tp.typeface = tf }
    override fun updateMeasureState(tp: TextPaint) { tp.typeface = tf }
}

/**
 * Offline Material Symbols. Write [SYM_home] in any widget text and the home icon is drawn there.
 * The three font files (Outlined, Rounded, Sharp) are variable fonts bundled in assets, so the weight and
 * fill can be changed without any download.
 */
object Symbols {
    private val tokenRx = Regex("\\[SYM_([A-Za-z0-9_]+)]")
    private val styles = arrayOf("Outlined", "Rounded", "Sharp")
    val styleNames = styles.toList()

    @Volatile private var app: Context? = null
    @Volatile var style = 0
    @Volatile var fill = false
    @Volatile var weight = 400

    private val codes = HashMap<String, Int>()
    private var names: List<String> = emptyList()
    private val faces = HashMap<String, Typeface>()

    @Synchronized
    fun init(ctx: Context) {
        app = ctx.applicationContext
        reload()
        if (names.isNotEmpty()) return
        try { ctx.assets.open("symbols.txt").bufferedReader().useLines { loadNames(it) } } catch (e: Exception) { }
    }

    /** Parses lines of "name hexcodepoint". Separate from init so it can be unit-tested. */
    @Synchronized
    fun loadNames(lines: Sequence<String>) {
        val list = ArrayList<String>(4400)
        for (l in lines) {
            val i = l.indexOf(' ')
            if (i <= 0) continue
            val cp = l.substring(i + 1).trim().toIntOrNull(16) ?: continue
            codes[l.substring(0, i)] = cp; list += l.substring(0, i)
        }
        names = list.sorted()
    }

    fun reload() {
        val c = app ?: return
        val s = Store(c)
        style = s.symStyle.coerceIn(0, 2); fill = s.symFill; weight = s.symWeight.coerceIn(100, 700)
    }

    @Synchronized
    private fun typeface(): Typeface? {
        val c = app ?: return null
        val key = "$style/$fill/$weight"
        return faces.getOrPut(key) {
            try {
                Typeface.Builder(c.assets, "fonts/MaterialSymbols${styles[style]}.ttf")
                    .setFontVariationSettings("'FILL' ${if (fill) 1 else 0}, 'wght' $weight").build() ?: return null
            } catch (e: Exception) { return null }
        }
    }

    fun has(name: String) = codes.containsKey(name.lowercase())

    /** Replaces every known [SYM_name] with its glyph (a styled span). Unknown names stay as typed. */
    fun apply(text: String): CharSequence {
        if (!text.contains("[SYM_")) return text
        val tf = typeface() ?: return text
        val out = SpannableStringBuilder()
        var last = 0
        for (m in tokenRx.findAll(text)) {
            val cp = codes[m.groupValues[1].lowercase()] ?: continue
            out.append(text, last, m.range.first)
            val start = out.length
            out.append(String(Character.toChars(cp)))
            out.setSpan(SymbolSpan(tf), start, out.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            last = m.range.last + 1
        }
        out.append(text, last, text.length)
        return out
    }

    /** Text for screen readers: the symbol's name instead of the glyph. */
    fun plain(text: String): String =
        if (!text.contains("[SYM_")) text
        else tokenRx.replace(text) { if (codes.containsKey(it.groupValues[1].lowercase())) it.groupValues[1].replace('_', ' ') else it.value }

    private val popular = listOf("home", "settings", "search", "favorite", "star", "notifications", "schedule", "check_circle",
        "cloud", "bolt", "battery_full", "wifi", "light_mode", "dark_mode", "thermostat", "calendar_month")

    /** Nearest names first: exact, prefix, word prefix, substring, then loose in-order letter matches. */
    fun search(query: String, limit: Int = 8): List<String> {
        val q = query.lowercase()
        if (q.isEmpty()) return popular.filter { codes.containsKey(it) }.take(limit)
        fun score(n: String): Int = when {
            n == q -> 0
            n.startsWith(q) -> 1
            n.contains("_$q") -> 2
            n.contains(q) -> 3
            isSubsequence(q, n) -> 4
            else -> 99
        }
        return names.asSequence().map { it to score(it) }.filter { it.second < 99 }
            .sortedWith(compareBy({ it.second }, { it.first.length }, { it.first })).take(limit).map { it.first }.toList()
    }

    private fun isSubsequence(q: String, n: String): Boolean {
        var i = 0
        for (ch in n) if (i < q.length && ch == q[i]) i++
        return i == q.length
    }

    fun glyph(name: String): String? = codes[name]?.let { String(Character.toChars(it)) }
    fun face(): Typeface? = typeface()

    class Token(val start: Int, val end: Int, val query: String, val closed: Boolean)

    private fun isWord(c: Char) = c.isLetterOrDigit() && c.code < 128 || c == '_'

    // Finds the symbol token the cursor is in or just after: its whole name (letters on both sides of the cursor)
    // and every closing bracket after it, so a pick replaces the entire token and never leaves a stray bracket.
    fun tokenAt(full: String, cursor: Int): Token? {
        if (cursor < 0 || cursor > full.length) return null
        var c = cursor
        if (c > 0 && full[c - 1] == ']') c -= 1          // cursor sits right after the closing bracket
        if (c < 5) return null
        val p = full.lastIndexOf("[SYM_", c - 5)          // nearest opener that starts at least 5 chars before the cursor
        if (p < 0) return null
        val nameStart = p + 5
        for (i in nameStart until c) if (!isWord(full[i])) return null
        var e = c
        while (e < full.length && isWord(full[e])) e++
        val nameEnd = e
        while (e < full.length && full[e] == ']') e++
        return Token(p, e, full.substring(nameStart, nameEnd), e > nameEnd)
    }

    /**
     * Shows matching symbols next to the field while the user types "[SYM_...". Picking one finishes the token.
     * Drawn as a plain overlay inside the window (not a popup window), so the keyboard and dialogs can't break it.
     */
    fun suggestOn(et: EditText) {
        val ctx = et.context
        var overlay: View? = null
        var busy = false

        fun dismiss() {
            overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            overlay = null
        }

        fun show(results: List<String>, pick: (String) -> Unit) {
            val root = et.rootView as? android.widget.FrameLayout ?: return
            dismiss()
            val tf = typeface()
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(ctx.themeColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, ctx.themeColor(com.google.android.material.R.attr.colorSurface)))
                elevation = ctx.dp(12).toFloat()
            }
            for (name in results) {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
                    isClickable = true; isFocusable = false
                    val ta = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)); background = ta.getDrawable(0); ta.recycle()
                    setOnClickListener { pick(name) }
                }
                row.addView(TextView(ctx).apply {
                    text = glyph(name) ?: ""; textSize = 24f; if (tf != null) typeface = tf
                    setTextColor(ctx.themeColor(com.google.android.material.R.attr.colorOnSurface))
                }, LinearLayout.LayoutParams(ctx.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
                row.addView(TextView(ctx).apply {
                    text = name; textSize = 15f
                    setTextColor(ctx.themeColor(com.google.android.material.R.attr.colorOnSurface))
                })
                col.addView(row)
            }
            val loc = IntArray(2); et.getLocationInWindow(loc)
            val rootLoc = IntArray(2); root.getLocationInWindow(rootLoc)
            val vis = android.graphics.Rect(); root.getWindowVisibleDisplayFrame(vis)
            val rowH = ctx.dp(48)
            val h = rowH * results.size
            val x = (loc[0] - rootLoc[0]).coerceAtLeast(0)
            val below = loc[1] - rootLoc[1] + et.height
            val spaceBelow = vis.bottom - (loc[1] + et.height)
            val top = if (spaceBelow >= h + ctx.dp(8)) below else (loc[1] - rootLoc[1] - h).coerceAtLeast(0)
            val lp = android.widget.FrameLayout.LayoutParams(et.width.coerceAtLeast(ctx.dp(240)), ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.leftMargin = x; lp.topMargin = top
            root.addView(col, lp)
            overlay = col
        }

        fun update() {
            if (busy || !et.isAttachedToWindow || !et.hasFocus()) { dismiss(); return }
            val full = et.text.toString()
            val tk = tokenAt(full, et.selectionStart)
            if (tk == null) { dismiss(); return }
            // A finished token with a real name needs no help (this also stops the list reopening after a pick).
            if (tk.closed && codes.containsKey(tk.query.lowercase())) { dismiss(); return }
            val results = search(tk.query, 6)
            if (results.isEmpty()) { dismiss(); return }
            show(results) { chosen ->
                // Re-read the field: it may have changed since the list was built.
                val now = et.text.toString()
                val t2 = tokenAt(now, et.selectionStart) ?: tk
                val insert = "[SYM_$chosen]"
                busy = true
                et.text.replace(t2.start.coerceIn(0, now.length), t2.end.coerceIn(0, now.length), insert)
                et.setSelection((t2.start + insert.length).coerceIn(0, et.text.length))
                busy = false
                dismiss()
            }
        }

        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { if (!busy) et.post { update() } }
        })
        val prev = et.onFocusChangeListener
        et.setOnFocusChangeListener { v, f -> prev?.onFocusChange(v, f); if (!f) dismiss() }
        et.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { dismiss() }
        })
    }
}
