package com.mahi902.weblet

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import androidx.appcompat.widget.AppCompatEditText

private class HlSpan(color: Int) : ForegroundColorSpan(color)
private class ErrSpan(color: Int) : BackgroundColorSpan(color)

/** Regex tokenizer for JavaScript, good enough for highlighting widget scripts. */
object Highlighter {
    private val rx = Regex(
        """(//[^\n]*|/\*[\s\S]*?(?:\*/|$))|("(?:\\.|[^"\\\n])*"?|'(?:\\.|[^'\\\n])*'?|`(?:\\.|[^`\\])*`?)|(\b\d+(?:\.\d+)?\b)|(\b[A-Za-z_${'$'}][\w${'$'}]*\b)""",
    )
    private val keywords = setOf(
        "var", "let", "const", "function", "return", "if", "else", "for", "while", "do", "break", "continue", "switch", "case",
        "default", "new", "this", "typeof", "in", "of", "try", "catch", "finally", "throw", "true", "false", "null", "undefined",
    )
    private val api = setOf(
        "widget", "console", "setText", "setValue", "setColor", "setBackground", "show", "hide", "onTap", "getData", "setInterval", "onUpdate", "requestUpdate", "notify", "playSound",
        "clearInterval", "setTimeout", "clearTimeout", "getCurrentTime", "getDate", "pad", "save", "load", "remove",
        "onInit", "onRender", "onClick", "sound", "url", "onData", "onDestroy", "Math", "Date", "JSON", "Number", "String", "Array", "Object",
    )

    fun apply(text: Editable, dark: Boolean) {
        text.getSpans(0, text.length, HlSpan::class.java).forEach { text.removeSpan(it) }
        val cKeyword = if (dark) 0xFFC792EA.toInt() else 0xFF7B3FA0.toInt()
        val cString = if (dark) 0xFFC3E88D.toInt() else 0xFF2E7D32.toInt()
        val cNumber = if (dark) 0xFFF78C6C.toInt() else 0xFFB85C00.toInt()
        val cComment = if (dark) 0xFF7A8499.toInt() else 0xFF7A8499.toInt()
        val cApi = if (dark) 0xFF82AAFF.toInt() else 0xFF1565C0.toInt()
        for (m in rx.findAll(text)) {
            val color = when {
                m.groups[1] != null -> cComment
                m.groups[2] != null -> cString
                m.groups[3] != null -> cNumber
                else -> when (m.value) {
                    in keywords -> cKeyword
                    in api -> cApi
                    else -> continue
                }
            }
            text.setSpan(HlSpan(color), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}

/** Monospace editor with line numbers, syntax highlighting and error-line marking. */
class CodeEditText(ctx: Context) : AppCompatEditText(ctx) {
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gutterPaint = Paint()
    private val errPaint = Paint()
    private val gutterW: Float
    private val dark: Boolean
    var errorLine = -1
        set(v) { field = v; markError(); invalidate() }
    var onCodeChanged: ((String) -> Unit)? = null
    private var timerRunnable: Runnable? = null

    init {
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        filters = arrayOf(InputFilter.LengthFilter(Limits.MAX_SCRIPT))
        setBackgroundColor(if (dark) 0xFF1B1D26.toInt() else 0xFFF6F7FB.toInt())
        setTextColor(if (dark) 0xFFE0E4F0.toInt() else 0xFF1C1E26.toInt())
        numPaint.typeface = Typeface.MONOSPACE
        numPaint.textSize = textSize * 0.9f
        numPaint.textAlign = Paint.Align.RIGHT
        numPaint.color = if (dark) 0xFF6B7390.toInt() else 0xFF8A90A8.toInt()
        gutterPaint.color = if (dark) 0xFF151720.toInt() else 0xFFE9ECF5.toInt()
        errPaint.color = 0xFFE53935.toInt()
        gutterW = numPaint.measureText("0000") + context.dp(14)
        setPadding(gutterW.toInt() + context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (s == null) return
                timerRunnable?.let { removeCallbacks(it) }
                val r = Runnable { Highlighter.apply(s, dark); markError(); onCodeChanged?.invoke(s.toString()) }
                timerRunnable = r
                postDelayed(r, 180)
            }
        })
    }

    fun setCode(code: String) {
        setText(code)
        text?.let { Highlighter.apply(it, dark) }
    }

    private fun markError() {
        val t = text ?: return
        t.getSpans(0, t.length, ErrSpan::class.java).forEach { t.removeSpan(it) }
        if (errorLine < 1) return
        var start = 0
        var line = 1
        while (line < errorLine) {
            val i = t.indexOf('\n', start)
            if (i < 0) return
            start = i + 1; line++
        }
        var end = t.indexOf('\n', start)
        if (end < 0) end = t.length
        if (end > start) t.setSpan(ErrSpan(0x55E53935), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, gutterW, height.toFloat(), gutterPaint)
        val lay = layout
        if (lay != null) {
            val t = text ?: ""
            var number = 0
            for (i in 0 until lay.lineCount) {
                val start = lay.getLineStart(i)
                if (start == 0 || t[start - 1] == '\n') {
                    number++
                    val y = lay.getLineBaseline(i) + totalPaddingTop
                    numPaint.color = if (number == errorLine) 0xFFE53935.toInt() else numPaint.color
                    canvas.drawText(number.toString(), gutterW - context.dp(8), y.toFloat(), numPaint)
                    numPaint.color = if (dark) 0xFF6B7390.toInt() else 0xFF8A90A8.toInt()
                    if (number == errorLine) canvas.drawRect(0f, (lay.getLineTop(i) + totalPaddingTop).toFloat(), context.dp(3).toFloat(), (lay.getLineBottom(i) + totalPaddingTop).toFloat(), errPaint)
                }
            }
        }
        super.onDraw(canvas)
    }
}
