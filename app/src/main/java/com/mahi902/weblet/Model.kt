package com.mahi902.weblet

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val FORMAT_VERSION = 1
const val APP_VERSION_CODE = 4
const val BUILDER_NAME = "Weblet 1.10.0"

class ValidationException(val problems: List<String>) : Exception(problems.joinToString("; ")) {
    constructor(problem: String) : this(listOf(problem))
}

object Limits {
    const val MAX_PACKAGE_BYTES = 4_000_000L
    const val MAX_JSON_FILE = 512_000L
    const val MAX_ENTRIES = 24
    const val MAX_ASSET_BYTES = 600_000L
    const val MAX_ASSETS = 8
    const val MAX_ELEMENTS = 30
    const val MAX_TEXT = 500
    const val MAX_VARS = 16
    const val MAX_JSON_RESPONSE = 262_144
    const val MIN_REFRESH = 1
    const val MAX_REFRESH = 1440
    const val MAX_SCRIPT = 20_000
}

object Rx {
    val id = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
    val version = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}$")
    val color = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
    val varName = Regex("^[A-Za-z][A-Za-z0-9_]{0,31}$")
    val path = Regex("^[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*$")
    val template = Regex("\\{\\{\\s*([A-Za-z][A-Za-z0-9_]{0,31})\\s*\\}\\}")
    val elementId = Regex("^[A-Za-z][A-Za-z0-9_-]{0,31}$")
    val asset = Regex("^assets/[A-Za-z0-9._-]{1,64}\\.(png|jpg|jpeg|webp)$")
}

fun nowIso(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

class Style(
    var background: String = "#FFFFF59D",
    var textColor: String = "#FF1A1A1A",
    var accentColor: String = "#FF8A6D00",
    var cornerRadius: Int = 20,
    var padding: Int = 14,
    /** Optional gradient end colour; empty = solid [background]. */
    var background2: String = "",
    var borderColor: String = "",
    var borderWidth: Int = 0,
    /** sans | serif | mono | casual | condensed, or a bundled font id such as lobster (see Fonts.kt) */
    var fontFamily: String = "sans",
    /** 2–6 colours, evenly spaced along [gradientAngle]; overrides [background2] when set. */
    var gradientColors: MutableList<String> = mutableListOf(),
    /** CSS-style: 0 = towards the top, 90 = towards the right, 180 = towards the bottom. */
    var gradientAngle: Int = 135,
    /** Optional picture behind everything (an entry in assets/). */
    var bgImage: String = "",
    /** cover | contain | stretch */
    var bgImageFit: String = "cover",
    /** 0–80 percent black laid over the picture so text stays readable. */
    var bgImageDim: Int = 0,
)

/** One layout element. type is one of: text, image, divider, spacer, progress. [id] lets scripts address it. */
class Element(
    var type: String,
    var text: String = "",
    var textSize: Int = 16,
    var bold: Boolean = false,
    var align: String = "start",
    var color: String = "",
    var maxLines: Int = 3,
    var asset: String = "",
    var height: Int = 40,
    var id: String = "",
    var value: Int = 0,
    var italic: Boolean = false,
)

/** One tappable region of the home-screen widget. [area] is left|center|right, top|bottom or topleft|topright|bottomleft|bottomright;
 *  [url] (https) opens a link, empty means the script handles it with widget.onTap(area, fn). */
class TapZone(var area: String, var url: String = "", var app: String = "", var link: String = "")

/** A place a tap can go: an installed app (package name) or a link such as tel:… or https://… . */
class LaunchTarget(val app: String = "", val link: String = "")

/** What a widget declares it may open: app package names and link schemes (https is always allowed). */
class Launch(val apps: MutableList<String> = mutableListOf(), val schemes: MutableList<String> = mutableListOf()) {
    fun isEmpty() = apps.isEmpty() && schemes.isEmpty()
    fun allowsApp(pkg: String) = pkg in apps
    fun allowsLink(link: String): Boolean {
        if (!Launching.validLink(link)) return false
        val s = Launching.scheme(link) ?: return false
        return s == "https" || s in schemes
    }
}

object Launching {
    const val MAX_APPS = 10
    const val MAX_SCHEMES = 10
    val appRx = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    val schemeRx = Regex("^[a-z][a-z0-9+.-]{1,30}$")
    /** Schemes that can run code, read files or hand control to arbitrary components; never allowed. */
    val BLOCKED = setOf("intent", "javascript", "file", "content", "data", "android-app", "about", "blob", "view-source", "http", "ftp", "vbscript", "weblet")

    fun scheme(link: String): String? {
        val i = link.indexOf(':')
        if (i < 2) return null
        val s = link.substring(0, i).lowercase()
        return if (schemeRx.matches(s)) s else null
    }

    fun validLink(link: String): Boolean {
        if (link.isEmpty() || link.length > 2000 || link.any { it.isWhitespace() || it.isISOControl() }) return false
        val s = scheme(link) ?: return false
        if (s in BLOCKED) return false
        return if (s == "https") Validation.isHttps(link) else true
    }
}

object TapZones {
    val FAMILIES = listOf(
        setOf("left", "right"), setOf("left", "center", "right"), setOf("top", "bottom"),
        setOf("topleft", "topright", "bottomleft", "bottomright"),
    )
    val ALL: Set<String> = FAMILIES.flatten().toSet()
    const val MAX = 4

    /** "left=script; right=https://example.com" <-> zones (editor text form). */
    fun format(z: List<TapZone>) = z.joinToString("; ") {
        it.area + "=" + when {
            it.app.isNotEmpty() -> "app:" + it.app
            it.link.isNotEmpty() -> it.link
            else -> it.url.ifEmpty { "script" }
        }
    }
    fun parse(t: String): List<TapZone> = t.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map {
        val i = it.indexOf('=')
        val a = (if (i < 0) it else it.substring(0, i)).trim().lowercase()
        val u = if (i < 0) "" else it.substring(i + 1).trim()
        when {
            u.equals("script", true) || u.isEmpty() -> TapZone(a)
            u.startsWith("app:", true) -> TapZone(a, app = u.substring(4).trim())
            u.startsWith("https:", true) -> TapZone(a, url = u)
            else -> TapZone(a, link = u)
        }
    }
}

class VarDef(var name: String, var path: String, var default: String = "")

class DataSource(
    var url: String = "",
    var refreshMinutes: Int = 60,
    val vars: MutableList<VarDef> = mutableListOf(),
)

class WidgetSpec(
    var name: String,
    var description: String = "",
    var author: String = "",
    var cols: Int = 2,
    var rows: Int = 2,
    var style: Style = Style(),
    val elements: MutableList<Element> = mutableListOf(),
    var data: DataSource = DataSource(),
    var tapUrl: String = "",
    var script: String = "",
    val tapZones: MutableList<TapZone> = mutableListOf(),
    val launch: Launch = Launch(),
)

/** Every asset the widget needs: image elements plus the background picture. */
fun WidgetSpec.usedAssets(): Set<String> =
    elements.filter { it.type == "image" }.map { it.asset }.toSet() + (if (style.bgImage.isNotEmpty()) setOf(style.bgImage) else emptySet())

/** Lowest format feature level that can express this widget (see FORMAT.md). */
fun WidgetSpec.minApp(): Int = if (!launch.isEmpty() || tapZones.any { it.app.isNotEmpty() || it.link.isNotEmpty() }) 4 else if (tapZones.isNotEmpty()) 3 else if (script.isNotEmpty()) 2 else 1

// ---------------------------------------------------------------- JSON

fun Element.toJson(): JSONObject {
    val o = JSONObject().put("type", type)
    when (type) {
        "text" -> {
            o.put("text", text).put("size", textSize).put("bold", bold).put("align", align).put("maxLines", maxLines)
            if (color.isNotEmpty()) o.put("color", color)
            if (italic) o.put("italic", true)
        }
        "image" -> o.put("asset", asset).put("height", height).put("align", align)
        "spacer" -> o.put("height", height)
        "progress" -> {
            o.put("value", value).put("height", height)
            if (color.isNotEmpty()) o.put("color", color)
        }
        else -> {}
    }
    if (id.isNotEmpty()) o.put("id", id)
    return o
}

fun WidgetSpec.toJson(): JSONObject {
    val o = JSONObject()
    o.put("name", name).put("description", description).put("author", author)
    o.put("size", JSONObject().put("cols", cols).put("rows", rows))
    o.put(
        "style",
        JSONObject().put("background", style.background).put("textColor", style.textColor)
            .put("accentColor", style.accentColor).put("cornerRadius", style.cornerRadius).put("padding", style.padding)
            .also { j ->
                if (style.background2.isNotEmpty()) j.put("background2", style.background2)
                if (style.borderColor.isNotEmpty()) j.put("borderColor", style.borderColor)
                if (style.borderWidth != 0) j.put("borderWidth", style.borderWidth)
                if (style.fontFamily != "sans") j.put("fontFamily", style.fontFamily)
                if (style.gradientColors.size >= 2) j.put("gradient", JSONObject().put("angle", style.gradientAngle).put("colors", JSONArray(style.gradientColors)))
                if (style.bgImage.isNotEmpty()) j.put("backgroundImage", JSONObject().put("asset", style.bgImage).put("fit", style.bgImageFit).put("dim", style.bgImageDim))
            },
    )
    val els = JSONArray()
    elements.forEach { els.put(it.toJson()) }
    o.put("elements", els)
    val vars = JSONArray()
    data.vars.forEach { vars.put(JSONObject().put("name", it.name).put("path", it.path).put("default", it.default)) }
    o.put("data", JSONObject().put("url", data.url).put("refreshMinutes", data.refreshMinutes).put("vars", vars))
    o.put("tapUrl", tapUrl)
    if (script.isNotEmpty()) o.put("script", script)
    if (tapZones.isNotEmpty()) o.put("tapZones", JSONArray().also { a -> tapZones.forEach { a.put(JSONObject().put("area", it.area).put("url", it.url).also { j ->
        if (it.app.isNotEmpty()) j.put("app", it.app)
        if (it.link.isNotEmpty()) j.put("link", it.link)
    }) } })
    if (!launch.isEmpty()) o.put("launch", JSONObject().put("apps", JSONArray(launch.apps)).put("schemes", JSONArray(launch.schemes)))
    return o
}

val FONT_FAMILIES get() = Fonts.ids

private val ELEMENT_TYPES = setOf("text", "image", "divider", "spacer", "progress")

/** Structural parse. Throws [ValidationException] for malformed JSON shapes; semantic rules live in [Validation]. */
fun parseWidget(o: JSONObject): WidgetSpec {
    try {
        val size = o.getJSONObject("size")
        val st = o.getJSONObject("style")
        val spec = WidgetSpec(
            name = o.getString("name"),
            description = o.optString("description", ""),
            author = o.optString("author", ""),
            cols = size.getInt("cols"),
            rows = size.getInt("rows"),
            style = Style(
                st.getString("background"), st.getString("textColor"), st.getString("accentColor"),
                st.getInt("cornerRadius"), st.getInt("padding"),
                background2 = st.optString("background2", ""), borderColor = st.optString("borderColor", ""),
                borderWidth = st.optInt("borderWidth", 0), fontFamily = st.optString("fontFamily", "sans"),
            ).also { sty ->
                st.optJSONObject("gradient")?.let { g ->
                    sty.gradientAngle = g.optInt("angle", 135)
                    g.optJSONArray("colors")?.let { a -> for (i in 0 until a.length()) sty.gradientColors += a.getString(i) }
                }
                st.optJSONObject("backgroundImage")?.let { bi ->
                    sty.bgImage = bi.optString("asset", ""); sty.bgImageFit = bi.optString("fit", "cover"); sty.bgImageDim = bi.optInt("dim", 0)
                }
            },
            tapUrl = o.optString("tapUrl", ""),
            script = o.optString("script", ""),
        )
        val els = o.optJSONArray("elements") ?: JSONArray()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val type = e.getString("type")
            if (type !in ELEMENT_TYPES) throw ValidationException("elements[$i]: unknown type '$type'")
            spec.elements += Element(
                type = type,
                text = e.optString("text", ""),
                textSize = e.optInt("size", 16),
                bold = e.optBoolean("bold", false),
                align = e.optString("align", "start"),
                color = e.optString("color", ""),
                maxLines = e.optInt("maxLines", 3),
                asset = e.optString("asset", ""),
                height = e.optInt("height", if (type == "spacer" || type == "progress") 8 else 40),
                id = e.optString("id", ""),
                value = e.optInt("value", 0),
                italic = e.optBoolean("italic", false),
            )
        }
        val tz = o.optJSONArray("tapZones")
        if (tz != null) for (i in 0 until tz.length()) {
            val z = tz.getJSONObject(i)
            spec.tapZones += TapZone(z.getString("area"), z.optString("url", ""), z.optString("app", ""), z.optString("link", ""))
        }
        o.optJSONObject("launch")?.let { l ->
            l.optJSONArray("apps")?.let { a -> for (i in 0 until a.length()) spec.launch.apps += a.getString(i) }
            l.optJSONArray("schemes")?.let { a -> for (i in 0 until a.length()) spec.launch.schemes += a.getString(i) }
        }
        val d = o.optJSONObject("data")
        if (d != null) {
            spec.data.url = d.optString("url", "")
            spec.data.refreshMinutes = d.optInt("refreshMinutes", 60)
            val vs = d.optJSONArray("vars") ?: JSONArray()
            for (i in 0 until vs.length()) {
                val v = vs.getJSONObject(i)
                spec.data.vars += VarDef(v.getString("name"), v.getString("path"), v.optString("default", ""))
            }
        }
        return spec
    } catch (e: JSONException) {
        throw ValidationException("Invalid widget definition: ${e.message}")
    }
}

// ---------------------------------------------------------------- Validation

object Validation {
    fun isHttps(u: String): Boolean {
        if (u.isEmpty() || u.length > 2000) return false
        return try {
            val uri = java.net.URI(u)
            uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrEmpty() && uri.userInfo == null
        } catch (e: Exception) {
            false
        }
    }

    fun validate(s: WidgetSpec, assets: Set<String>): List<String> {
        val p = mutableListOf<String>()
        if (s.name.isBlank() || s.name.length > 40) p += "Name must be 1–40 characters"
        if (s.description.length > 200) p += "Description must be at most 200 characters"
        if (s.author.length > 60) p += "Author must be at most 60 characters"
        if (s.cols !in 1..4 || s.rows !in 1..4) p += "Size must be between 1×1 and 4×4 cells"
        val st = s.style
        for ((label, c) in listOf("Background" to st.background, "Text color" to st.textColor, "Accent color" to st.accentColor)) {
            if (!Rx.color.matches(c)) p += "$label must be #RRGGBB or #AARRGGBB"
        }
        for ((label, c) in listOf("Gradient end" to st.background2, "Border color" to st.borderColor)) {
            if (c.isNotEmpty() && !Rx.color.matches(c)) p += "$label must be empty or #RRGGBB / #AARRGGBB"
        }
        if (st.borderWidth !in 0..8) p += "Border width must be 0–8"
        if (st.gradientColors.isNotEmpty()) {
            if (st.gradientColors.size !in 2..6) p += "Gradient needs 2–6 colours"
            if (st.gradientColors.any { !Rx.color.matches(it) }) p += "Gradient colours must be #RRGGBB or #AARRGGBB"
            if (st.gradientAngle !in 0..359) p += "Gradient angle must be 0–359"
        }
        if (st.bgImage.isNotEmpty()) {
            if (!Rx.asset.matches(st.bgImage) || st.bgImage !in assets) p += "Background image is missing"
            if (st.bgImageFit !in setOf("cover", "contain", "stretch")) p += "Background image fit must be cover, contain or stretch"
            if (st.bgImageDim !in 0..80) p += "Background image darkening must be 0–80"
        }
        if (st.fontFamily !in FONT_FAMILIES) p += "Font must be one of ${FONT_FAMILIES.joinToString()}"
        if (st.cornerRadius !in 0..40) p += "Corner radius must be 0–40"
        if (st.padding !in 0..32) p += "Padding must be 0–32"
        if (s.elements.size > Limits.MAX_ELEMENTS) p += "At most ${Limits.MAX_ELEMENTS} elements are allowed"
        if (assets.size > Limits.MAX_ASSETS) p += "At most ${Limits.MAX_ASSETS} images are allowed"

        val d = s.data
        val varNames = d.vars.map { it.name }.toSet()
        if (d.url.isNotEmpty() && !Validation.isHttps(d.url)) p += "Data URL must be a valid https:// address"
        if (d.refreshMinutes !in Limits.MIN_REFRESH..Limits.MAX_REFRESH) {
            p += "Refresh interval must be ${Limits.MIN_REFRESH}–${Limits.MAX_REFRESH} minutes"
        }
        if (d.vars.size > Limits.MAX_VARS) p += "At most ${Limits.MAX_VARS} variables are allowed"
        if (varNames.size != d.vars.size) p += "Variable names must be unique"
        d.vars.forEach { v ->
            if (!Rx.varName.matches(v.name)) p += "Variable name '${v.name}' is invalid (letters, digits, _; max 32; start with a letter)"
            if (!Rx.path.matches(v.path)) p += "Variable '${v.name}': path must look like items.0.title"
            if (v.default.length > 200) p += "Variable '${v.name}': default is too long"
        }
        if (s.tapUrl.isNotEmpty() && !isHttps(s.tapUrl)) p += "Tap URL must be a valid https:// address"

        if (s.tapZones.isNotEmpty()) {
            val areas = s.tapZones.map { it.area }
            if (areas.size > TapZones.MAX) p += "At most ${TapZones.MAX} tap zones are allowed"
            if (areas.toSet().size != areas.size) p += "Tap zone areas must be unique"
            if (areas.any { it !in TapZones.ALL }) p += "Tap zone areas must be one of ${TapZones.ALL.joinToString()}"
            else if (TapZones.FAMILIES.none { f -> areas.all { it in f } }) p += "Tap zones must come from one layout: left/center/right, top/bottom or the four corners"
            s.tapZones.forEach { z ->
                if (z.url.isNotEmpty() && !isHttps(z.url)) p += "Tap zone '${z.area}': URL must be a valid https:// address"
                if (listOf(z.url, z.app, z.link).count { it.isNotEmpty() } > 1) p += "Tap zone '${z.area}': use only one of url, app or link"
                if (z.app.isNotEmpty() && z.app !in s.launch.apps) p += "Tap zone '${z.area}': app '${z.app}' must be listed in Allowed apps"
                if (z.link.isNotEmpty() && !s.launch.allowsLink(z.link)) p += "Tap zone '${z.area}': link must be a valid https:// address or use an allowed link type"
                if (z.url.isEmpty() && z.app.isEmpty() && z.link.isEmpty() && s.script.isBlank()) p += "Tap zone '${z.area}': needs a link, an app, or a script that handles it"
            }
        }
        if (s.launch.apps.size > Launching.MAX_APPS) p += "At most ${Launching.MAX_APPS} allowed apps"
        if (s.launch.schemes.size > Launching.MAX_SCHEMES) p += "At most ${Launching.MAX_SCHEMES} allowed link types"
        s.launch.apps.forEach { if (!Launching.appRx.matches(it)) p += "Allowed app '$it' is not a package name like com.example.app" }
        s.launch.schemes.forEach {
            if (!Launching.schemeRx.matches(it) || it in Launching.BLOCKED) p += "Allowed link type '$it' is not permitted (use e.g. tel, sms, mailto, geo, spotify)"
        }
        if (s.script.length > Limits.MAX_SCRIPT) p += "Script is too long (max ${Limits.MAX_SCRIPT} characters)"
        val ids = s.elements.map { it.id }.filter { it.isNotEmpty() }
        if (ids.toSet().size != ids.size) p += "Element IDs must be unique"
        s.elements.forEachIndexed { i, e ->
            val n = i + 1
            if (e.id.isNotEmpty() && (!Rx.elementId.matches(e.id) || e.id == "widget")) {
                p += "Element $n: ID must be letters, digits, _ or - (start with a letter, max 32) and not 'widget'"
            }
            when (e.type) {
                "text" -> {
                    if (e.text.length > Limits.MAX_TEXT) p += "Element $n: text is too long"
                    if (e.textSize !in 8..64) p += "Element $n: text size must be 8–64"
                    if (e.maxLines !in 1..10) p += "Element $n: max lines must be 1–10"
                    if (e.color.isNotEmpty() && !Rx.color.matches(e.color)) p += "Element $n: invalid color"
                    if (e.align !in setOf("start", "center", "end")) p += "Element $n: invalid alignment"
                    Rx.template.findAll(e.text).forEach { m ->
                        if (m.groupValues[1] !in varNames) p += "Element $n: variable '${m.groupValues[1]}' is not defined in Data"
                    }
                }
                "image" -> {
                    if (!Rx.asset.matches(e.asset) || e.asset !in assets) p += "Element $n: image is missing"
                    if (e.height !in 8..200) p += "Element $n: image height must be 8–200"
                    if (e.align !in setOf("start", "center", "end")) p += "Element $n: invalid alignment"
                }
                "spacer" -> if (e.height !in 1..100) p += "Element $n: spacer height must be 1–100"
                "progress" -> {
                    if (e.value !in 0..100) p += "Element $n: progress value must be 0–100"
                    if (e.height !in 2..60) p += "Element $n: progress height must be 2–60"
                    if (e.color.isNotEmpty() && !Rx.color.matches(e.color)) p += "Element $n: invalid color"
                }
                "divider" -> {}
                else -> p += "Element $n: unknown type"
            }
        }
        return p
    }

    fun validateExport(s: WidgetSpec, assets: Set<String>, id: String, version: String): List<String> {
        val p = mutableListOf<String>()
        if (!Rx.id.matches(id)) p += "Widget ID must be 1–64 characters: a-z, 0-9, '.', '_' or '-', starting with a letter or digit"
        if (!Rx.version.matches(version)) p += "Version must look like 1.0.0"
        val script = if (s.script.isNotBlank()) ScriptEngine.check(s.script)?.let { listOf("Script line ${it.line}: ${it.message}") } ?: emptyList() else emptyList()
        return p + validate(s, assets) + script
    }
}
