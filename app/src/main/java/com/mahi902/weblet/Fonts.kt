package com.mahi902.weblet

import android.content.Context
import android.graphics.Typeface

/**
 * Widget text fonts. The first five use the phone's built-in fonts; the rest are bundled in the app
 * (SIL Open Font License / Apache 2.0, see assets/textfonts/LICENSES.txt), so they work offline and look the
 * same on every phone.
 */
object Fonts {
    class Entry(val id: String, val label: String, val file: String?)

    val all: List<Entry> = listOf(
        Entry("sans", "Sans (system)", null), Entry("serif", "Serif (system)", null), Entry("mono", "Mono (system)", null),
        Entry("casual", "Casual (system)", null), Entry("condensed", "Condensed (system)", null),
        Entry("lobster", "Lobster", "lobster.ttf"), Entry("pacifico", "Pacifico", "pacifico.ttf"),
        Entry("bebas-neue", "Bebas Neue", "bebas-neue.ttf"), Entry("anton", "Anton", "anton.ttf"),
        Entry("playfair-display", "Playfair Display", "playfair-display.ttf"), Entry("lora", "Lora", "lora.ttf"),
        Entry("montserrat", "Montserrat", "montserrat.ttf"), Entry("poppins", "Poppins", "poppins.ttf"),
        Entry("raleway", "Raleway", "raleway.ttf"), Entry("comfortaa", "Comfortaa", "comfortaa.ttf"),
        Entry("dancing-script", "Dancing Script", "dancing-script.ttf"), Entry("caveat", "Caveat", "caveat.ttf"),
        Entry("permanent-marker", "Permanent Marker", "permanent-marker.ttf"), Entry("righteous", "Righteous", "righteous.ttf"),
        Entry("orbitron", "Orbitron", "orbitron.ttf"), Entry("press-start-2p", "Press Start 2P", "press-start-2p.ttf"),
        Entry("special-elite", "Special Elite", "special-elite.ttf"), Entry("abril-fatface", "Abril Fatface", "abril-fatface.ttf"),
        Entry("quicksand", "Quicksand", "quicksand.ttf"), Entry("space-mono", "Space Mono", "space-mono.ttf"),
    )

    val ids = all.map { it.id }
    val labels = all.map { it.label }

    @Volatile private var app: Context? = null
    private val cache = HashMap<String, Typeface?>()

    fun init(ctx: Context) { app = ctx.applicationContext }

    @Synchronized
    private fun bundled(entry: Entry): Typeface? = cache.getOrPut(entry.id) {
        val c = app
        if (c == null || entry.file == null) null
        else try { Typeface.createFromAsset(c.assets, "textfonts/${entry.file}") } catch (e: Exception) { null }
    }

    fun typeface(family: String, bold: Boolean, italic: Boolean): Typeface {
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        val base = when (family) {
            "serif" -> Typeface.SERIF
            "mono" -> Typeface.MONOSPACE
            "casual" -> Typeface.create("casual", Typeface.NORMAL)
            "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            "sans" -> Typeface.DEFAULT
            else -> all.firstOrNull { it.id == family }?.let { bundled(it) } ?: Typeface.DEFAULT
        }
        return Typeface.create(base, style)
    }
}
