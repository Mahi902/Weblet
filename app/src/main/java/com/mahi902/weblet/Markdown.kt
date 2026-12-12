package com.mahi902.weblet

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan

/** Tiny, safe Markdown subset: #/##/### headings, - bullets, 1. lists, **bold**, `code`, [text](https://link), ---. */
object Markdown {
    private val inline = Regex("""\*\*(.+?)\*\*|`([^`]+)`|\[([^\]]+)]\((https://[^)\s]+)\)""")

    fun render(src: String, accent: Int, codeBg: Int, vars: Map<String, String> = emptyMap()): CharSequence {
        var text = src.take(64 * 1024).replace("\r", "")
        for ((k, v) in vars) text = text.replace("{{$k}}", v)
        val out = SpannableStringBuilder()
        var prevBlank = true
        for (raw in text.split("\n")) {
            val line = raw.trimEnd()
            if (line.isBlank()) { if (!prevBlank) out.append("\n"); prevBlank = true; continue }
            prevBlank = false
            when {
                line.startsWith("### ") -> heading(out, line.drop(4), 1.1f, accent, false)
                line.startsWith("## ") -> heading(out, line.drop(3), 1.3f, accent, true)
                line.startsWith("# ") -> heading(out, line.drop(2), 1.8f, accent, false)
                line.trim() == "---" -> out.append("\n")
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    out.append("  \u2022  "); inline(out, line.trimStart().drop(2), codeBg); out.append("\n")
                }
                Regex("^\\d+\\. .*").matches(line.trimStart()) -> {
                    val body = line.trimStart()
                    val dot = body.indexOf(". ")
                    out.append("  ").append(body.substring(0, dot + 1)).append("  "); inline(out, body.substring(dot + 2), codeBg); out.append("\n")
                }
                else -> { inline(out, line, codeBg); out.append("\n") }
            }
        }
        return out
    }

    private fun heading(out: SpannableStringBuilder, t: String, size: Float, accent: Int, colored: Boolean) {
        if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append("\n")
        val s = out.length
        out.append(t).append("\n")
        out.setSpan(RelativeSizeSpan(size), s, out.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(StyleSpan(Typeface.BOLD), s, out.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (colored) out.setSpan(ForegroundColorSpan(accent), s, out.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun inline(out: SpannableStringBuilder, line: String, codeBg: Int) {
        var last = 0
        for (m in inline.findAll(line)) {
            out.append(line.substring(last, m.range.first))
            val s = out.length
            when {
                m.groupValues[1].isNotEmpty() -> { out.append(m.groupValues[1]); out.setSpan(StyleSpan(Typeface.BOLD), s, out.length, 0) }
                m.groupValues[2].isNotEmpty() -> {
                    out.append(m.groupValues[2])
                    out.setSpan(TypefaceSpan("monospace"), s, out.length, 0)
                    out.setSpan(BackgroundColorSpan(codeBg), s, out.length, 0)
                }
                else -> { out.append(m.groupValues[3]); out.setSpan(URLSpan(m.groupValues[4]), s, out.length, 0) }
            }
            last = m.range.last + 1
        }
        out.append(line.substring(last))
    }
}
