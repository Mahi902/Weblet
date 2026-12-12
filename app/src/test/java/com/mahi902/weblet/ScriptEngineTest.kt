package com.mahi902.weblet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ScriptEngineTest {
    private var now = 1_767_359_045_000L // 2026-01-02 13:04:05 UTC

    private fun session(src: String, types: Map<String, String>, vars: Map<String, String> = emptyMap()) =
        ScriptSession(src, types, ScriptEnv(vars = { vars }, clock = { now }, zone = { TimeZone.getTimeZone("UTC") }))

    private fun text(s: ScriptSession, id: String) = s.prepareFrame().elements[id]?.text

    @Test fun digitalClockTicksEverySecondOffline() {
        val ex = Examples.all.first { it.name == "Digital clock" }
        val s = session(ex.script, ex.elements().filter { it.id.isNotEmpty() }.associate { it.id to it.type })
        assertTrue(s.start())
        assertEquals("13:04:05", text(s, "time"))
        assertEquals(1000L, s.nextDelayMs())
        now += 1000
        assertTrue(s.tick())
        assertEquals("13:04:06", text(s, "time"))
        now += 55_000
        s.tick()
        assertEquals("13:05:01", text(s, "time"))
        assertEquals("Friday, January 2", text(s, "date"))
        assertTrue(s.problems.isEmpty())
    }

    @Test fun progressValueIsClamped() {
        val s = session("widget.setValue('bar', 250);", mapOf("bar" to "progress"))
        assertTrue(s.start())
        assertEquals(100, s.prepareFrame().elements["bar"]?.value)
    }

    @Test fun infiniteLoopIsStopped() {
        val s = session("while (true) {}", emptyMap())
        val t0 = System.nanoTime()
        assertFalse(s.start())
        assertTrue(s.halted)
        assertTrue(s.problems.isNotEmpty())
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 5000)
    }

    @Test fun scriptCannotReachJavaOrHost() {
        val s = session(
            "widget.setText('a', typeof Packages + ',' + typeof java + ',' + typeof widget.getClass + ',' + typeof process + ',' + typeof require);",
            mapOf("a" to "text"),
        )
        assertTrue(s.start())
        assertEquals("undefined,undefined,undefined,undefined,undefined", text(s, "a"))
    }

    @Test fun tapHandlersRunAndPersistState() {
        val s = session("let n = 0; widget.onTap('widget', function(){ n++; widget.setText('c', n); });", mapOf("c" to "text"))
        assertTrue(s.start())
        assertTrue(s.hasTap("widget"))
        s.tap("widget"); s.tap("widget")
        assertEquals("2", text(s, "c"))
    }

    @Test fun unknownElementIsReportedNotSilent() {
        val s = session("widget.setText('nope', 'x');", emptyMap())
        assertFalse(s.start())
        assertTrue(s.problems.first().message.contains("no element"))
        assertEquals(1, s.problems.first().line)
    }

    @Test fun runtimeErrorInTimerStopsOnlyThatTimer() {
        val s = session("widget.setInterval(function(){ undefinedFn(); }, 100); widget.setText('a', 'ok');", mapOf("a" to "text"))
        assertTrue(s.start())
        now += 100
        s.tick()
        assertTrue(s.problems.isNotEmpty())
        assertNull(s.nextDelayMs())
        assertEquals("ok", text(s, "a"))
    }

    @Test fun getDataAndStorage() {
        val s = session("widget.save('k','v1'); widget.setText('a', widget.getData('city') + widget.load('k') + widget.load('zz','d'));",
            mapOf("a" to "text"), mapOf("city" to "Oslo"))
        assertTrue(s.start())
        assertEquals("Oslov1d", text(s, "a"))
    }

    @Test fun syntaxCheckReportsLine() {
        assertNull(ScriptEngine.check("var a = 1;\nwidget.setText('a', 'b');"))
        val p = ScriptEngine.check("var a = 1;\nvar = ;")
        assertNotNull(p)
        assertEquals(2, p!!.line)
    }

    @Test fun scriptsRoundTripThroughWebletAndWledit() {
        val spec = WidgetSpec(name = "Clock", author = "Me")
        spec.elements += Element("text", id = "time", text = "--")
        spec.elements += Element("progress", id = "bar", height = 8, value = 10)
        spec.script = "widget.setText('time', 'hi');"
        val bytes = Packages.writeWeblet(spec, "clock", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        val pkg = Packages.readWeblet(bytes)
        assertEquals(spec.script, pkg.spec.script)
        assertEquals("time", pkg.spec.elements[0].id)
        assertEquals("progress", pkg.spec.elements[1].type)
        assertTrue(String(Packages.readZip(bytes).getValue("manifest.json")).contains("\"minAppVersion\": 2"))
        val proj = Project("proj-12345678", "clock", "1.0.0", spec, mutableMapOf(), nowIso(), nowIso())
        assertEquals(spec.script, Packages.readWledit(Packages.writeWledit(proj)).spec.script)
    }

    @Test fun staticWidgetsStayCompatible() {
        val spec = WidgetSpec(name = "Static", author = "Me")
        spec.elements += Element("text", text = "hello")
        val bytes = Packages.writeWeblet(spec, "static", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        assertTrue(String(Packages.readZip(bytes).getValue("manifest.json")).contains("\"minAppVersion\": 1"))
        assertFalse(String(Packages.readZip(bytes).getValue("widget.json")).contains("\"script\""))
        assertEquals("", Packages.readWeblet(bytes).spec.script)
    }

    @Test fun validationCoversScriptsAndIds() {
        val spec = WidgetSpec(name = "X")
        spec.elements += Element("text", id = "a")
        spec.elements += Element("text", id = "a")
        spec.elements += Element("progress", id = "widget", value = 500)
        val p = Validation.validate(spec, emptySet())
        assertTrue(p.any { it.contains("unique") })
        assertTrue(p.any { it.contains("ID must be") })
        assertTrue(p.any { it.contains("0–100") })
        spec.elements.clear()
        spec.script = "var = ;"
        assertTrue(Validation.validateExport(spec, emptySet(), "x", "1.0.0").any { it.startsWith("Script line") })
    }

    @Test fun everyExampleCompilesAndRuns() {
        for (ex in Examples.all) {
            val types = ex.elements().filter { it.id.isNotEmpty() }.associate { it.id to it.type }
            val s = session(ex.script, types)
            assertTrue(ex.name + ": " + s.problems.joinToString { it.message }, s.start())
            now += 1000
            s.tick()
            assertTrue(ex.name, s.problems.isEmpty())
        }
    }
}
