package com.mahi902.weblet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

object Assets {
    fun decode(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return null
        var sample = 1
        while (o.outWidth / sample > 1024 || o.outHeight / sample > 1024) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun decodeAll(assets: Map<String, ByteArray>): Map<String, Bitmap> {
        val out = LinkedHashMap<String, Bitmap>()
        for ((n, b) in assets) out[n] = decode(b) ?: throw ValidationException("Invalid or oversized image: $n")
        return out
    }
}

/**
 * Renders a declarative [WidgetSpec] to a bitmap. The same code draws editor previews, library
 * thumbnails and the image shown inside the Android home-screen widget (RemoteViews cannot host
 * arbitrary views, so a bitmap is the realistic way to support free-form layouts).
 */
object Renderer {
    private const val MAX_PIXELS = 480_000f // keeps the bitmap well below the RemoteViews memory limit

    fun expand(t: String, vars: Map<String, String>): String = Rx.template.replace(t) { vars[it.groupValues[1]] ?: "" }

    fun describe(spec: WidgetSpec, vars: Map<String, String>): String =
        spec.elements.filter { it.type == "text" }.map { expand(it.text, vars) }.filter { it.isNotBlank() }
            .joinToString(". ").ifBlank { spec.name }

    private fun parse(s: String, fallback: Int): Int = try { Color.parseColor(s) } catch (e: Exception) { fallback }

    private fun align(a: String) = when (a) {
        "center" -> Layout.Alignment.ALIGN_CENTER
        "end" -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_NORMAL
    }

    fun render(spec: WidgetSpec, assets: Map<String, Bitmap>, vars: Map<String, String>, wDp: Float, hDp: Float, density: Float): Bitmap {
        var scale = density
        val area = wDp * hDp * scale * scale
        if (area > MAX_PIXELS) scale *= sqrt(MAX_PIXELS / area)
        val w = max(1, (wDp * scale).roundToInt())
        val h = max(1, (hDp * scale).roundToInt())
        fun d(v: Float) = v * scale

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val st = spec.style
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val radius = d(st.cornerRadius.toFloat())
        c.drawRoundRect(rect, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = parse(st.background, Color.DKGRAY) })
        c.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })

        val pad = d(st.padding.toFloat())
        val innerW = (w - 2 * pad).toInt().coerceAtLeast(1)
        val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        var y = pad
        for (el in spec.elements) {
            if (y >= h) break
            when (el.type) {
                "text" -> {
                    val txt = expand(el.text, vars)
                    if (txt.isNotEmpty()) {
                        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = d(el.textSize.toFloat())
                            color = parse(el.color.ifEmpty { st.textColor }, Color.WHITE)
                            typeface = if (el.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        }
                        val lay = StaticLayout.Builder.obtain(txt, 0, txt.length, p, innerW)
                            .setAlignment(align(el.align)).setMaxLines(el.maxLines)
                            .setEllipsize(TextUtils.TruncateAt.END).build()
                        c.save(); c.translate(pad, y); lay.draw(c); c.restore()
                        y += lay.height + d(6f)
                    }
                }
                "image" -> {
                    val b = assets[el.asset]
                    if (b != null) {
                        val ratio = b.width.toFloat() / b.height
                        var dh = d(el.height.toFloat())
                        var dw = dh * ratio
                        if (dw > innerW) { dw = innerW.toFloat(); dh = dw / ratio }
                        val left = when (el.align) {
                            "center" -> pad + (innerW - dw) / 2
                            "end" -> pad + innerW - dw
                            else -> pad
                        }
                        c.drawBitmap(b, null, RectF(left, y, left + dw, y + dh), imgPaint)
                        y += dh + d(6f)
                    }
                }
                "divider" -> {
                    val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = parse(st.accentColor, Color.GRAY); alpha = 150; strokeWidth = d(1f)
                    }
                    c.drawLine(pad, y + d(4f), pad + innerW, y + d(4f), lp)
                    y += d(9f)
                }
                "spacer" -> y += d(el.height.toFloat())
            }
        }
        return bmp
    }
}
