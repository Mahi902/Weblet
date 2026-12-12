package com.mahi902.weblet

import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.ScriptRuntime
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.util.Calendar
import java.util.LinkedList
import java.util.TimeZone
import kotlin.math.roundToInt

/** Thrown from the instruction observer when a script exceeds its time budget. Not catchable from JavaScript. */
class ScriptBudgetExceeded(msg: String) : Error(msg)

class ScriptProblem(val line: Int, val message: String)

object ScriptLimits {
    const val INIT_MS = 1500L
    const val CALL_MS = 250L
    const val MAX_TIMERS = 8
    const val MAX_TAPS = 32
    const val MIN_INTERVAL_MS = 100.0
    const val MAX_INTERVAL_MS = 86_400_000.0
    const val MAX_LOGS = 100
    const val MAX_LOG_LEN = 300
    const val MAX_KEYS = 16
    const val MAX_VALUE = 256
    const val MAX_PROBLEMS = 20
}

class ElementOverride {
    var text: String? = null
    var color: String? = null
    var visible: Boolean? = null
    var value: Int? = null
    fun copy() = ElementOverride().also { it.text = text; it.color = color; it.visible = visible; it.value = value }
}

/** What a script asked for in widget.notify. */
class NotifyOpts(val sound: Boolean = false, val url: String = "", val clickKey: String = "", val app: String = "", val link: String = "")

/** Runtime changes a script made on top of the static widget definition. */
class OverrideGradient(val angle: Int, val colors: List<String>)

class Overrides {
    var gradient: OverrideGradient? = null
    val taps = HashMap<String, LaunchTarget>()
    val elements = HashMap<String, ElementOverride>()
    var background: String? = null
    fun el(id: String) = elements.getOrPut(id) { ElementOverride() }
    fun copy(): Overrides {
        val o = Overrides()
        o.background = background
        o.taps.putAll(taps)
        o.gradient = gradient
        elements.forEach { (k, v) -> o.elements[k] = v.copy() }
        return o
    }
}

/** Tiny persistent key/value store a script can use (counters, last values). */
interface KeyValue {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>
}

class MemoryKV : KeyValue {
    private val m = LinkedHashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun put(key: String, value: String) { m[key] = value }
    override fun remove(key: String) { m.remove(key) }
    override fun keys(): Set<String> = m.keys.toSet()
}

class ScriptEnv(
    val vars: () -> Map<String, String> = { emptyMap() },
    val clock: () -> Long = { System.currentTimeMillis() },
    val zone: () -> TimeZone = { TimeZone.getDefault() },
    val storage: KeyValue = MemoryKV(),
    val requestUpdate: () -> Unit = {},
    val notify: (title: String, text: String, opts: NotifyOpts) -> Unit = { _, _, _ -> },
    val launch: Launch = Launch(),
    val zoneAreas: Set<String> = emptySet(),
    val playSound: (name: String) -> Unit = {},
)

fun WidgetSpec.elementTypes(): Map<String, String> =
    elements.filter { it.id.isNotEmpty() }.associate { it.id to it.type }

object ScriptEngine {
    internal val deadline = ThreadLocal<Long>()

    internal val factory: ContextFactory = object : ContextFactory() {
        override fun makeContext(): Context {
            val cx = super.makeContext()
            cx.setOptimizationLevel(-1) // interpreter only: required on Android, also keeps limits enforceable
            cx.setLanguageVersion(Context.VERSION_ES6)
            cx.setInstructionObserverThreshold(10_000)
            cx.setMaximumInterpreterStackDepth(200)
            cx.setClassShutter(ClassShutter { false }) // scripts can never see any Java class
            return cx
        }

        override fun hasFeature(cx: Context, featureIndex: Int): Boolean =
            if (featureIndex == Context.FEATURE_ENHANCED_JAVA_ACCESS) false else super.hasFeature(cx, featureIndex)

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            val d = deadline.get() ?: return
            if (System.nanoTime() > d) throw ScriptBudgetExceeded("Script ran too long and was stopped (infinite loop?)")
        }
    }

    /** Compiles only; returns the first syntax problem or null. */
    fun check(source: String): ScriptProblem? {
        val cx = factory.enterContext()
        try {
            deadline.set(System.nanoTime() + 2_000_000_000L)
            cx.compileString(source, "widget.js", 1, null)
            return null
        } catch (e: RhinoException) {
            return ScriptProblem(e.lineNumber(), e.details())
        } catch (e: Throwable) {
            return ScriptProblem(0, e.message ?: "Script error")
        } finally {
            Context.exit()
        }
    }
}

private class Timer(val id: Int, val fn: Function, val every: Long, var due: Long, val repeat: Boolean)

/**
 * One running instance of a widget script. Not thread-safe: all calls must come from one thread
 * (the host uses a dedicated script thread). The script only ever sees the `widget` and `console`
 * objects defined here plus the standard ECMAScript built-ins; no Java classes, files, network or
 * Android APIs are reachable.
 */
class ScriptSession(
    private val source: String,
    private val elementTypes: Map<String, String>,
    private val env: ScriptEnv,
) {
    val problems = ArrayList<ScriptProblem>()
    val logs = LinkedList<String>()
    var halted = false
        private set

    private val overrides = Overrides()
    private var dirty = false
    private var scope: ScriptableObject? = null
    private val timers = LinkedHashMap<Int, Timer>()
    private val taps = HashMap<String, MutableList<Function>>()
    private val updates = ArrayList<Function>()
    private val clicks = LinkedHashMap<String, Function>()
    private var clickSeq = 0
    private var nextId = 1
    private val none = arrayOf<Any?>()

    // ------------------------------------------------------------ lifecycle

    fun start(): Boolean {
        val ok = guarded(ScriptLimits.INIT_MS) { cx ->
            val s = cx.initSafeStandardObjects()
            scope = s
            installApi(cx, s)
            cx.evaluateString(s, source, "widget.js", 1, null)
            callGlobal(cx, "onInit", none)
        }
        if (!ok) { halted = true; timers.clear() }
        return ok
    }

    /** Runs timers that are due. Returns true when the visible state changed. */
    fun tick(): Boolean {
        if (halted) return false
        val now = env.clock()
        val due = timers.values.filter { it.due <= now }.sortedBy { it.due }
        for (t in due) {
            if (!timers.containsKey(t.id)) continue
            val ok = guarded(ScriptLimits.CALL_MS) { cx -> t.fn.call(cx, scope!!, scope!!, none) }
            if (!ok) {
                timers.remove(t.id)
                problem(0, "Timer #${t.id} was stopped because it raised an error")
                continue
            }
            if (t.repeat) {
                t.due += t.every
                if (t.due <= now) t.due = now + t.every
            } else timers.remove(t.id)
        }
        return dirty
    }

    fun nextDelayMs(): Long? {
        if (halted) return null
        val next = timers.values.minOfOrNull { it.due } ?: return null
        return (next - env.clock()).coerceAtLeast(0)
    }

    fun hasTap(id: String) = taps[id]?.isNotEmpty() == true

    /** Runs tap handlers for the element and for the whole widget ("widget"). */
    fun tap(id: String): Boolean {
        if (halted) return false
        var ran = false
        for (key in listOf(id, "widget").filter { it.isNotEmpty() }.distinct()) {
            for (f in taps[key]?.toList() ?: emptyList()) {
                ran = true
                guarded(ScriptLimits.CALL_MS) { cx -> f.call(cx, scope!!, scope!!, arrayOf<Any?>(key)) }
            }
        }
        return ran
    }

    /** Runs the onClick handler registered by a notification. */
    fun click(key: String): Boolean {
        if (halted) return false
        val f = clicks[key] ?: return false
        return guarded(ScriptLimits.CALL_MS) { cx -> f.call(cx, scope!!, scope!!, arrayOf<Any?>(key)) }
    }

    fun hasUpdateHandlers() = updates.isNotEmpty()

    /** Runs widget.onUpdate handlers (on-demand update). Passes the current data variables. */
    fun runUpdate(): Boolean {
        if (halted || updates.isEmpty()) return false
        for (f in updates.toList()) guarded(ScriptLimits.CALL_MS) { cx ->
            val o = cx.newObject(scope!!)
            env.vars().forEach { (k, v) -> ScriptableObject.putProperty(o, k, v) }
            f.call(cx, scope!!, scope!!, arrayOf<Any?>(o))
        }
        return true
    }

    /** Tell the script that data variables changed (calls global onData(vars)). */
    fun dataChanged() {
        if (halted) return
        guarded(ScriptLimits.CALL_MS) { cx ->
            val o = cx.newObject(scope!!)
            env.vars().forEach { (k, v) -> ScriptableObject.putProperty(o, k, v) }
            callGlobal(cx, "onData", arrayOf<Any?>(o))
        }
    }

    /** Calls global onRender() then returns an immutable snapshot of the script's changes. */
    fun prepareFrame(): Overrides {
        if (!halted && scope != null) guarded(ScriptLimits.CALL_MS) { cx -> callGlobal(cx, "onRender", none) }
        dirty = false
        return overrides.copy()
    }

    fun destroy() {
        if (scope != null && !halted) guarded(ScriptLimits.CALL_MS) { cx -> callGlobal(cx, "onDestroy", none) }
        timers.clear(); taps.clear(); halted = true; scope = null
    }

    // ------------------------------------------------------------ internals

    private fun callGlobal(cx: Context, name: String, args: Array<Any?>) {
        val s = scope ?: return
        val f = ScriptableObject.getProperty(s, name)
        if (f is Function) f.call(cx, s, s, args)
    }

    private fun problem(line: Int, msg: String) {
        if (problems.size < ScriptLimits.MAX_PROBLEMS) problems += ScriptProblem(line, msg)
    }

    private fun log(msg: String) {
        logs.add(msg.take(ScriptLimits.MAX_LOG_LEN))
        while (logs.size > ScriptLimits.MAX_LOGS) logs.removeFirst()
    }

    private fun guarded(ms: Long, block: (Context) -> Unit): Boolean {
        if (halted && scope != null) return false
        val cx = ScriptEngine.factory.enterContext()
        try {
            ScriptEngine.deadline.set(System.nanoTime() + ms * 1_000_000L)
            block(cx)
            return true
        } catch (e: ScriptBudgetExceeded) {
            halted = true; timers.clear(); problem(0, e.message ?: "Script stopped")
        } catch (e: RhinoException) {
            problem(e.lineNumber(), e.details())
        } catch (e: StackOverflowError) {
            problem(0, "Script recursed too deeply")
        } catch (e: OutOfMemoryError) {
            halted = true; timers.clear(); problem(0, "Script used too much memory and was stopped")
        } catch (e: Exception) {
            problem(0, e.message ?: "Script error")
        } finally {
            Context.exit()
        }
        return false
    }

    // ------------------------------------------------------------ the widget API

    private fun installApi(cx: Context, scope: ScriptableObject) {
        val w = cx.newObject(scope) as ScriptableObject
        val ro = ScriptableObject.READONLY or ScriptableObject.PERMANENT

        fun def(target: ScriptableObject, name: String, f: (Array<Any?>) -> Any?) {
            val fn = object : BaseFunction() {
                override fun call(c: Context, s: Scriptable, thisObj: Scriptable, args: Array<Any?>): Any? = f(args) ?: Undefined.instance
                override fun getFunctionName(): String = name
                override fun getArity(): Int = 0
                override fun getLength(): Int = 0
            }
            ScriptRuntime.setFunctionProtoAndParent(fn, scope)
            target.defineProperty(name, fn, ro)
        }

        fun arg(a: Array<Any?>, i: Int): Any? = if (i < a.size) a[i] else Undefined.instance
        fun text(a: Array<Any?>, i: Int, what: String): String {
            val v = arg(a, i)
            if (v === Undefined.instance || v == null) throw ScriptRuntime.typeError("$what is required")
            return Context.toString(v)
        }
        fun elId(a: Array<Any?>, fn: String): String {
            val id = text(a, 0, "elementId")
            if (!elementTypes.containsKey(id)) {
                throw ScriptRuntime.typeError("$fn: no element with ID '${id.take(40)}'. Give the element an ID in the editor.")
            }
            return id
        }
        fun callback(a: Array<Any?>, i: Int, fn: String): Function =
            arg(a, i) as? Function ?: throw ScriptRuntime.typeError("$fn: argument ${i + 1} must be a function")
        fun clip(s: String) = if (s.length > Limits.MAX_TEXT) s.substring(0, Limits.MAX_TEXT) else s
        fun color(a: Array<Any?>, i: Int, fn: String): String {
            val c = text(a, i, "color")
            if (!Rx.color.matches(c)) throw ScriptRuntime.typeError("$fn: colors look like #RRGGBB or #AARRGGBB")
            return c
        }
        fun interval(a: Array<Any?>, fn: String, repeat: Boolean): Any? {
            val f = callback(a, 0, fn)
            val ms = Context.toNumber(arg(a, 1))
            if (ms.isNaN()) throw ScriptRuntime.typeError("$fn: milliseconds must be a number")
            if (timers.size >= ScriptLimits.MAX_TIMERS) throw ScriptRuntime.typeError("$fn: at most ${ScriptLimits.MAX_TIMERS} timers per widget")
            val every = ms.coerceIn(ScriptLimits.MIN_INTERVAL_MS, ScriptLimits.MAX_INTERVAL_MS).toLong()
            val id = nextId++
            timers[id] = Timer(id, f, every, env.clock() + every, repeat)
            return id
        }

        // --- content
        def(w, "setText") { a -> val id = elId(a, "setText"); overrides.el(id).text = clip(text(a, 1, "text")); dirty = true; null }
        def(w, "setValue") { a ->
            val id = elId(a, "setValue")
            if (elementTypes[id] == "progress") {
                val n = Context.toNumber(arg(a, 1))
                overrides.el(id).value = (if (n.isNaN()) 0.0 else n).coerceIn(0.0, 100.0).roundToInt()
            } else overrides.el(id).text = clip(text(a, 1, "value"))
            dirty = true; null
        }
        def(w, "setColor") { a -> val id = elId(a, "setColor"); overrides.el(id).color = color(a, 1, "setColor"); dirty = true; null }
        def(w, "setBackground") { a -> overrides.background = color(a, 0, "setBackground"); overrides.gradient = null; dirty = true; null }
        def(w, "setGradient") { a ->
            val angle = Context.toNumber(arg(a, 0)).let { if (it.isNaN()) 0 else it.toInt() }.mod(360)
            val arr = arg(a, 1) as? org.mozilla.javascript.NativeArray ?: throw ScriptRuntime.typeError("setGradient: argument 2 must be an array of 2–6 colors")
            if (arr.length !in 2L..6L) throw ScriptRuntime.typeError("setGradient: give 2–6 colors")
            val cols = (0 until arr.length.toInt()).map { i ->
                val c = Context.toString(arr.get(i, arr))
                if (!Rx.color.matches(c)) throw ScriptRuntime.typeError("setGradient: colors look like #RRGGBB or #AARRGGBB")
                c
            }
            overrides.gradient = OverrideGradient(angle, cols); overrides.background = null; dirty = true; null
        }
        def(w, "show") { a -> overrides.el(elId(a, "show")).visible = true; dirty = true; null }
        def(w, "hide") { a -> overrides.el(elId(a, "hide")).visible = false; dirty = true; null }

        // --- events, timers
        def(w, "onTap") { a ->
            val id = text(a, 0, "elementId")
            if (id != "widget" && id !in TapZones.ALL && !elementTypes.containsKey(id)) throw ScriptRuntime.typeError("onTap: no element with ID '${id.take(40)}' (use \"widget\" for the whole widget, or a tap zone name such as \"left\")")
            val f = callback(a, 1, "onTap")
            if (taps.values.sumOf { it.size } >= ScriptLimits.MAX_TAPS) throw ScriptRuntime.typeError("onTap: too many tap handlers")
            taps.getOrPut(id) { ArrayList() }.add(f); null
        }
        def(w, "onUpdate") { a ->
            val f = callback(a, 0, "onUpdate")
            if (updates.size >= ScriptLimits.MAX_TAPS) throw ScriptRuntime.typeError("onUpdate: too many handlers")
            updates.add(f); null
        }
        def(w, "notify") { a ->
            val title = clip(text(a, 0, "title")).take(80)
            val body = if (a.size > 1 && arg(a, 1) !== Undefined.instance) clip(Context.toString(arg(a, 1))) else ""
            val o = if (a.size > 2) arg(a, 2) else null
            var sound = false; var url = ""; var key = ""
            if (o is Scriptable) {
                fun prop(n: String): Any? = ScriptableObject.getProperty(o, n).takeIf { it !== Scriptable.NOT_FOUND && it !== Undefined.instance }
                sound = prop("sound")?.let { Context.toBoolean(it) } ?: false
                prop("url")?.let { u -> Context.toString(u).let { if (Validation.isHttps(it)) url = it else problem(0, "notify: url must be a valid https:// address (ignored)") } }
                (prop("onClick") as? Function)?.let { f ->
                    key = "c" + (++clickSeq)
                    clicks[key] = f
                    while (clicks.size > 16) clicks.remove(clicks.keys.first())
                }
            } else if (o != null) sound = Context.toBoolean(o)
            var app = ""; var link = ""
            if (o is Scriptable) {
                fun prop2(n: String): Any? = ScriptableObject.getProperty(o, n).takeIf { it !== Scriptable.NOT_FOUND && it !== Undefined.instance }
                prop2("app")?.let { v -> Context.toString(v).let { if (env.launch.allowsApp(it)) app = it else problem(0, "notify: app '$it' is not listed in the widget's allowed apps (ignored)") } }
                prop2("link")?.let { v -> Context.toString(v).let { if (env.launch.allowsLink(it)) link = it else problem(0, "notify: link is invalid or its type is not allowed (ignored)") } }
            }
            env.notify(title, body, NotifyOpts(sound, url, key, app, link)); null
        }
        def(w, "setTapTarget") { a ->
            val area = text(a, 0, "area")
            if (area != "widget" && area !in env.zoneAreas) throw ScriptRuntime.typeError("setTapTarget: '$area' is not \"widget\" or one of this widget's tap zones")
            val t = arg(a, 1)
            if (t == null || t === Undefined.instance) overrides.taps.remove(area)
            else {
                var app = ""; var link = ""
                if (t is Scriptable) {
                    ScriptableObject.getProperty(t, "app").takeIf { it !== Scriptable.NOT_FOUND && it !== Undefined.instance }?.let { app = Context.toString(it) }
                    ScriptableObject.getProperty(t, "link").takeIf { it !== Scriptable.NOT_FOUND && it !== Undefined.instance }?.let { link = Context.toString(it) }
                } else link = Context.toString(t)
                if (app.isNotEmpty() && link.isNotEmpty()) throw ScriptRuntime.typeError("setTapTarget: give an app or a link, not both")
                if (app.isNotEmpty() && !env.launch.allowsApp(app)) throw ScriptRuntime.typeError("setTapTarget: app '$app' is not listed in the widget's allowed apps")
                if (link.isNotEmpty() && !env.launch.allowsLink(link)) throw ScriptRuntime.typeError("setTapTarget: link is invalid or its type is not allowed (https is always allowed; other types must be declared)")
                if (app.isEmpty() && link.isEmpty()) overrides.taps.remove(area) else overrides.taps[area] = LaunchTarget(app, link)
            }
            dirty = true; null
        }
        def(w, "playSound") { a ->
            val n = if (a.isNotEmpty() && arg(a, 0) !== Undefined.instance) Context.toString(arg(a, 0)) else "notification"
            env.playSound(n.take(20)); null
        }
        def(w, "requestUpdate") { _ -> env.requestUpdate(); null }
        def(w, "setInterval") { a -> interval(a, "setInterval", true) }
        def(w, "setTimeout") { a -> interval(a, "setTimeout", false) }
        def(w, "clearInterval") { a -> timers.remove(Context.toNumber(arg(a, 0)).toInt()); null }
        def(w, "clearTimeout") { a -> timers.remove(Context.toNumber(arg(a, 0)).toInt()); null }

        // --- data and time
        def(w, "getData") { a -> env.vars()[text(a, 0, "variableName")] }
        def(w, "getCurrentTime") { _ ->
            val c = Calendar.getInstance(env.zone()).also { it.timeInMillis = env.clock() }
            val o = cx.newObject(scope)
            val h = c.get(Calendar.HOUR_OF_DAY)
            fun p(n: String, v: Any) = ScriptableObject.putProperty(o, n, v)
            p("hours", h); p("minutes", c.get(Calendar.MINUTE)); p("seconds", c.get(Calendar.SECOND))
            p("milliseconds", c.get(Calendar.MILLISECOND)); p("hours12", if (h % 12 == 0) 12 else h % 12)
            p("ampm", if (h < 12) "AM" else "PM"); p("timestamp", c.timeInMillis.toDouble())
            p("utcOffsetMinutes", c.get(Calendar.ZONE_OFFSET) / 60000 + c.get(Calendar.DST_OFFSET) / 60000)
            o
        }
        def(w, "getDate") { _ ->
            val c = Calendar.getInstance(env.zone()).also { it.timeInMillis = env.clock() }
            val o = cx.newObject(scope)
            fun p(n: String, v: Any) = ScriptableObject.putProperty(o, n, v)
            val wd = c.get(Calendar.DAY_OF_WEEK) - 1
            p("year", c.get(Calendar.YEAR)); p("month", c.get(Calendar.MONTH) + 1); p("day", c.get(Calendar.DAY_OF_MONTH))
            p("weekday", wd); p("weekdayName", DAYS[wd]); p("monthName", MONTHS[c.get(Calendar.MONTH)])
            p("dayOfYear", c.get(Calendar.DAY_OF_YEAR))
            p("iso", "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)))
            o
        }
        def(w, "pad") { a ->
            val s = Context.toString(arg(a, 0))
            val n = Context.toNumber(arg(a, 1)).let { if (it.isNaN()) 2 else it.toInt().coerceIn(0, 40) }
            if (s.length >= n) s else "0".repeat(n - s.length) + s
        }

        // --- small persistent storage
        def(w, "save") { a ->
            val k = text(a, 0, "key")
            if (!KEY.matches(k)) throw ScriptRuntime.typeError("save: key must be letters, digits or _ (max 32)")
            val v = text(a, 1, "value")
            if (v.length > ScriptLimits.MAX_VALUE) throw ScriptRuntime.typeError("save: value is longer than ${ScriptLimits.MAX_VALUE} characters")
            if (!env.storage.keys().contains(k) && env.storage.keys().size >= ScriptLimits.MAX_KEYS) throw ScriptRuntime.typeError("save: at most ${ScriptLimits.MAX_KEYS} keys")
            env.storage.put(k, v); null
        }
        def(w, "load") { a -> env.storage.get(text(a, 0, "key")) ?: (if (a.size > 1) a[1] else Undefined.instance) }
        def(w, "remove") { a -> env.storage.remove(text(a, 0, "key")); null }
        w.defineProperty("apiVersion", 1, ro)
        scope.defineProperty("widget", w, ro)

        val console = cx.newObject(scope) as ScriptableObject
        for (level in listOf("log", "info", "warn", "error")) {
            def(console, level) { a ->
                val line = a.joinToString(" ") { Context.toString(it) }
                log(if (level == "log" || level == "info") line else "[$level] $line"); null
            }
        }
        scope.defineProperty("console", console, ro)
    }

    companion object {
        private val KEY = Regex("^[A-Za-z][A-Za-z0-9_]{0,31}$")
        private val DAYS = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        private val MONTHS = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    }
}
