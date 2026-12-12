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
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListPopupWindow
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
        val list = ArrayList<String>(4400)
        try {
            ctx.assets.open("symbols.txt").bufferedReader().useLines { lines ->
                for (l in lines) {
                    val i = l.indexOf(' ')
                    if (i <= 0) continue
                    val cp = l.substring(i + 1).trim().toIntOrNull(16) ?: continue
                    codes[l.substring(0, i)] = cp; list += l.substring(0, i)
                }
            }
        } catch (e: Exception) { }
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

    /** Shows a list of matching symbols under the field while the user types "[SYM_...". Picking one finishes the token. */
    fun suggestOn(et: EditText) {
        val ctx = et.context
        val popup = ListPopupWindow(ctx).apply {
            anchorView = et; isModal = false; inputMethodMode = ListPopupWindow.INPUT_METHOD_NEEDED
        }
        var busy = false
        val open = Regex("\\[SYM_([A-Za-z0-9_]*)$")
        val tail = Regex("^[A-Za-z0-9_]*]?")

        fun update() {
            if (busy || !et.hasFocus()) { popup.dismiss(); return }
            val cursor = et.selectionStart
            if (cursor < 0) { popup.dismiss(); return }
            val text = et.text.toString()
            val m = open.find(text.substring(0, cursor))
            if (m == null) { popup.dismiss(); return }
            val results = search(m.groupValues[1])
            if (results.isEmpty()) { popup.dismiss(); return }
            val tf = typeface()
            popup.setAdapter(object : ArrayAdapter<String>(ctx, 0, results) {
                override fun getView(pos: Int, v: View?, parent: ViewGroup): View {
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL; setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10)); gravity = android.view.Gravity.CENTER_VERTICAL
                    }
                    val name = results[pos]
                    row.addView(TextView(ctx).apply {
                        text = glyph(name) ?: ""; textSize = 24f; if (tf != null) typeface = tf
                        setTextColor(ctx.themeColor(com.google.android.material.R.attr.colorOnSurface))
                    }, LinearLayout.LayoutParams(ctx.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
                    row.addView(TextView(ctx).apply {
                        text = name; textSize = 15f
                        setTextColor(ctx.themeColor(com.google.android.material.R.attr.colorOnSurface))
                    })
                    return row
                }
            })
            popup.setOnItemClickListener { _, _, pos, _ ->
                val chosen = results[pos]
                val after = text.substring(cursor)
                val end = cursor + (tail.find(after)?.value?.length ?: 0)
                busy = true
                et.text.replace(m.range.first, end, "[SYM_$chosen]")
                busy = false
                popup.dismiss()
            }
            popup.width = et.width.coerceAtLeast(ctx.dp(240))
            popup.show()
        }

        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { et.post { update() } }
        })
        et.setOnFocusChangeListener { _, f -> if (!f) popup.dismiss() }
    }
}
