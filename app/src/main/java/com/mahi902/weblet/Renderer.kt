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
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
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
class Rendered(val bitmap: Bitmap, val rects: Map<String, RectF>)

object Renderer {
    private const val MAX_PIXELS = 480_000f // keeps the bitmap well below the RemoteViews memory limit

    fun expand(t: String, vars: Map<String, String>): String = Rx.template.replace(t) { vars[it.groupValues[1]] ?: "" }

    fun describe(spec: WidgetSpec, vars: Map<String, String>, ov: Overrides? = null): String =
        spec.elements.filter { it.type == "text" && ov?.elements?.get(it.id)?.visible != false }
            .map { Symbols.plain(ov?.elements?.get(it.id)?.text ?: expand(it.text, vars)) }.filter { it.isNotBlank() }
            .joinToString(". ").ifBlank { spec.name }

    private fun typefaceFor(family: String, bold: Boolean, italic: Boolean): Typeface {
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        val base = when (family) {
            "serif" -> Typeface.SERIF
            "mono" -> Typeface.MONOSPACE
            "casual" -> Typeface.create("casual", Typeface.NORMAL)
            "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            else -> Typeface.DEFAULT
        }
        return Typeface.create(base, style)
    }

    /** CSS-style linear gradient: angle 0 points up, 90 right, 180 down; colours are evenly spaced edge to edge. */
    internal fun gradientShader(w: Int, h: Int, angleDeg: Int, colors: List<Int>): android.graphics.Shader {
        val a = Math.toRadians(angleDeg.toDouble())
        val dx = sin(a).toFloat(); val dy = (-cos(a)).toFloat()
        val half = (abs(w * dx) + abs(h * dy)) / 2f
        val cx = w / 2f; val cy = h / 2f
        return android.graphics.LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, colors.toIntArray(), null, android.graphics.Shader.TileMode.CLAMP)
    }

    private fun parse(s: String, fallback: Int): Int = try { Color.parseColor(s) } catch (e: Exception) { fallback }

    private fun align(a: String) = when (a) {
        "center" -> Layout.Alignment.ALIGN_CENTER
        "end" -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_NORMAL
    }

    fun render(spec: WidgetSpec, assets: Map<String, Bitmap>, vars: Map<String, String>, wDp: Float, hDp: Float, density: Float, ov: Overrides? = null): Bitmap =
        renderLayout(spec, assets, vars, wDp, hDp, density, ov).bitmap

    /** Like [render] but also reports where each element with an ID was drawn (bitmap pixels), for tap hit-testing. */
    fun renderLayout(spec: WidgetSpec, assets: Map<String, Bitmap>, vars: Map<String, String>, wDp: Float, hDp: Float, density: Float, ov: Overrides? = null): Rendered {
        val rects = LinkedHashMap<String, RectF>()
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
        val bgColor = parse(ov?.background ?: st.background, Color.DKGRAY)
        val gradColors: List<String>? = when {
            ov?.gradient != null -> ov.gradient!!.colors
            ov?.background != null -> null
            st.gradientColors.size >= 2 -> st.gradientColors
            st.background2.isNotEmpty() -> listOf(st.background, st.background2)
            else -> null
        }
        val gradAngle = ov?.gradient?.angle ?: if (st.gradientColors.size >= 2) st.gradientAngle else 135
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            if (gradColors != null) shader = gradientShader(w, h, gradAngle, gradColors.map { parse(it, bgColor) })
        }
        c.drawRoundRect(rect, radius, radius, bgPaint)
        c.clipPath(Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) })
        val bgBitmap = if (ov?.background == null && ov?.gradient == null && st.bgImage.isNotEmpty()) assets[st.bgImage] else null
        if (bgBitmap != null) {
            val fp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val bw = bgBitmap.width.toFloat(); val bh = bgBitmap.height.toFloat()
            val dst = when (st.bgImageFit) {
                "stretch" -> RectF(0f, 0f, w.toFloat(), h.toFloat())
                "contain" -> { val s = min(w / bw, h / bh); RectF((w - bw * s) / 2, (h - bh * s) / 2, (w + bw * s) / 2, (h + bh * s) / 2) }
                else -> { val s = max(w / bw, h / bh); RectF((w - bw * s) / 2, (h - bh * s) / 2, (w + bw * s) / 2, (h + bh * s) / 2) }
            }
            c.drawBitmap(bgBitmap, null, dst, fp)
            if (st.bgImageDim > 0) c.drawColor(Color.argb((st.bgImageDim * 255 / 100).coerceIn(0, 255), 0, 0, 0))
        }
        if (st.borderWidth > 0 && st.borderColor.isNotEmpty()) {
            val bw = d(st.borderWidth.toFloat())
            val inset = RectF(bw / 2, bw / 2, w - bw / 2, h - bw / 2)
            c.drawRoundRect(inset, max(0f, radius - bw / 2), max(0f, radius - bw / 2), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = bw; color = parse(st.borderColor, Color.WHITE)
            })
        }

        val pad = d(st.padding.toFloat())
        val innerW = (w - 2 * pad).toInt().coerceAtLeast(1)
        val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        var y = pad
        for (el in spec.elements) {
            if (y >= h) break
            val o = if (el.id.isNotEmpty()) ov?.elements?.get(el.id) else null
            if (o?.visible == false) continue
            val top = y
            when (el.type) {
                "text" -> {
                    val raw = o?.text ?: expand(el.text, vars)
                    val txt = Symbols.apply(raw)
                    if (txt.isNotEmpty()) {
                        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = d(el.textSize.toFloat())
                            color = parse(o?.color ?: el.color.ifEmpty { st.textColor }, Color.WHITE)
                            typeface = Fonts.typeface(st.fontFamily, el.bold, el.italic)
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
                "progress" -> {
                    val hh = d(el.height.toFloat())
                    val r = hh / 2f
                    val accent = parse(st.accentColor, Color.GRAY)
                    c.drawRoundRect(RectF(pad, y, pad + innerW, y + hh), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 60 })
                    val frac = ((o?.value ?: el.value).coerceIn(0, 100)) / 100f
                    if (frac > 0f) {
                        val fw = max(hh, innerW * frac)
                        c.drawRoundRect(RectF(pad, y, pad + fw, y + hh), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = parse(o?.color ?: el.color.ifEmpty { st.accentColor }, accent)
                        })
                    }
                    y += hh + d(6f)
                }
            }
            if (el.id.isNotEmpty()) rects[el.id] = RectF(0f, top, w.toFloat(), y)
        }
        return Rendered(bmp, rects)
    }
}
