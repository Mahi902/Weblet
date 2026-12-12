package com.mahi902.weblet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackagesTest {
    private fun spec(): WidgetSpec {
        val s = WidgetSpec(name = "Test", author = "Me")
        s.elements += Element("text", text = "Hi {{who}}")
        s.elements += Element("divider")
        s.data.vars += VarDef("who", "user.name", "world")
        return s
    }

    private fun expectInvalid(block: () -> Unit): ValidationException {
        try {
            block()
        } catch (e: ValidationException) {
            return e
        }
        fail("expected ValidationException")
        throw IllegalStateException()
    }

    @Test fun webletRoundTrip() {
        val bytes = Packages.writeWeblet(spec(), "test.widget", "1.2.3", emptyMap(), "2026-01-01T00:00:00Z")
        val pkg = Packages.readWeblet(bytes)
        assertEquals("test.widget", pkg.id)
        assertEquals("1.2.3", pkg.version)
        assertEquals("Test", pkg.spec.name)
        assertEquals(2, pkg.spec.elements.size)
        assertEquals("user.name", pkg.spec.data.vars[0].path)
        assertEquals(Packages.sha256(bytes), pkg.sha256)
    }

    @Test fun webletOutputIsReproducible() {
        val a = Packages.writeWeblet(spec(), "test.widget", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        val b = Packages.writeWeblet(spec(), "test.widget", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        assertArrayEquals(a, b)
    }

    @Test fun tamperedWidgetIsRejected() {
        val files = Packages.readZip(Packages.writeWeblet(spec(), "test.widget", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z"))
        val evil = String(files.getValue("widget.json")).replace("Test", "Evil").toByteArray()
        val rebuilt = Packages.zipOf(listOf("manifest.json" to files.getValue("manifest.json"), "widget.json" to evil))
        val e = expectInvalid { Packages.readWeblet(rebuilt) }
        assertTrue(e.message!!.contains("Integrity"))
    }

    @Test fun pathTraversalIsRejected() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("../evil.txt")); z.write(1); z.closeEntry()
        }
        expectInvalid { Packages.readZip(bos.toByteArray()) }
    }

    @Test fun unexpectedEntryIsRejected() {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("classes.dex")); z.write(1); z.closeEntry()
        }
        expectInvalid { Packages.readZip(bos.toByteArray()) }
    }

    @Test fun webletCannotBeOpenedAsProjectAndViceVersa() {
        val weblet = Packages.writeWeblet(spec(), "test.widget", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        expectInvalid { Packages.readWledit(weblet) }
        val p = Project("proj-12345678", "test.widget", "1.0.0", spec(), mutableMapOf(), nowIso(), nowIso())
        expectInvalid { Packages.readWeblet(Packages.writeWledit(p)) }
    }

    @Test fun wleditRoundTrip() {
        val p = Project("proj-12345678", "test.widget", "0.9.0", spec(), mutableMapOf(), "2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z")
        val q = Packages.readWledit(Packages.writeWledit(p))
        assertEquals("proj-12345678", q.projectId)
        assertEquals("0.9.0", q.version)
        assertEquals("Test", q.spec.name)
    }

    @Test fun newerFormatIsRejected() {
        val files = Packages.readZip(Packages.writeWeblet(spec(), "test.widget", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z"))
        val m = String(files.getValue("manifest.json")).replace("\"formatVersion\": 1", "\"formatVersion\": 99").toByteArray()
        val e = expectInvalid { Packages.readWeblet(Packages.zipOf(listOf("manifest.json" to m, "widget.json" to files.getValue("widget.json")))) }
        assertTrue(e.message!!.contains("newer"))
    }

    @Test fun validationRules() {
        val s = spec()
        s.data.url = "http://insecure.example.com/x.json"
        s.elements += Element("text", text = "{{missing}}")
        s.tapUrl = "javascript:alert(1)"
        s.style.background = "red"
        val problems = Validation.validate(s, emptySet())
        assertTrue(problems.any { it.contains("https://") && it.contains("Data URL") })
        assertTrue(problems.any { it.contains("missing") })
        assertTrue(problems.any { it.contains("Tap URL") })
        assertTrue(problems.any { it.contains("Background") })
        assertTrue(Validation.validate(spec(), emptySet()).isEmpty())
    }

    @Test fun httpsCheck() {
        assertTrue(Validation.isHttps("https://example.com/a.weblet"))
        assertTrue(!Validation.isHttps("http://example.com/a.weblet"))
        assertTrue(!Validation.isHttps("https://user:pw@example.com/"))
        assertTrue(!Validation.isHttps("file:///etc/passwd"))
    }

    @Test fun exportRequiresValidIdAndVersion() {
        expectInvalid { Packages.writeWeblet(spec(), "Bad Id!", "1.0.0", emptyMap(), "x") }
        expectInvalid { Packages.writeWeblet(spec(), "ok", "v1", emptyMap(), "x") }
    }
}
