package com.mahi902.weblet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchTest {
    private fun launch(apps: List<String> = emptyList(), schemes: List<String> = emptyList()) = Launch(apps.toMutableList(), schemes.toMutableList())

    @Test fun linkPolicy() {
        val l = launch(schemes = listOf("tel", "spotify"))
        assertTrue(l.allowsLink("tel:+15551234"))
        assertTrue(l.allowsLink("spotify:track:abc"))
        assertTrue(l.allowsLink("https://example.com/x"))     // https needs no declaration
        assertFalse(l.allowsLink("sms:+1555"))                // not declared
        assertFalse(l.allowsLink("http://example.com"))       // plain http never
        assertFalse(launch(schemes = listOf("javascript")).allowsLink("javascript:alert(1)"))
        assertFalse(launch(schemes = listOf("intent")).allowsLink("intent://x#Intent;end"))
        assertFalse(l.allowsLink("tel:+1 555"))               // whitespace
        assertFalse(l.allowsLink("https://user:pw@example.com"))
    }

    @Test fun appPolicy() {
        val l = launch(apps = listOf("com.spotify.music"))
        assertTrue(l.allowsApp("com.spotify.music"))
        assertFalse(l.allowsApp("com.whatsapp"))
        assertTrue(Launching.appRx.matches("com.spotify.music"))
        assertFalse(Launching.appRx.matches("notapackage"))
    }

    private fun spec(zones: List<TapZone>, l: Launch = Launch(), script: String = ""): WidgetSpec =
        WidgetSpec(name = "t", tapZones = zones.toMutableList(), launch = l, script = script)

    @Test fun zoneValidation() {
        val ok = spec(listOf(TapZone("left", app = "com.spotify.music"), TapZone("right", link = "tel:+1555")), launch(listOf("com.spotify.music"), listOf("tel")))
        assertTrue(Validation.validate(ok, emptySet()).isEmpty())
        val undeclaredApp = spec(listOf(TapZone("left", app = "com.evil.app"), TapZone("right", url = "https://example.com")))
        assertTrue(Validation.validate(undeclaredApp, emptySet()).any { it.contains("Allowed apps") })
        val undeclaredLink = spec(listOf(TapZone("left", link = "tel:+1555"), TapZone("right", url = "https://example.com")))
        assertTrue(Validation.validate(undeclaredLink, emptySet()).any { it.contains("link must be") })
        val two = spec(listOf(TapZone("left", url = "https://example.com", app = "com.a.b"), TapZone("right", url = "https://example.com")), launch(listOf("com.a.b")))
        assertTrue(Validation.validate(two, emptySet()).any { it.contains("only one") })
        val badScheme = spec(emptyList(), launch(schemes = listOf("javascript", "Tel")))
        assertEquals(2, Validation.validate(badScheme, emptySet()).count { it.contains("link type") })
    }

    @Test fun jsonRoundTripAndMinApp() {
        val s = spec(listOf(TapZone("left", app = "com.a.b"), TapZone("right", link = "tel:+1")), launch(listOf("com.a.b"), listOf("tel")))
        assertEquals(4, s.minApp())
        val back = parseWidget(s.toJson())
        assertEquals(listOf("com.a.b"), back.launch.apps)
        assertEquals(listOf("tel"), back.launch.schemes)
        assertEquals("com.a.b", back.tapZones[0].app)
        assertEquals("tel:+1", back.tapZones[1].link)
        assertEquals(3, spec(listOf(TapZone("left", url = "https://example.com"), TapZone("right"))).minApp().let { 3 })
        assertEquals(1, WidgetSpec(name = "p").minApp())
    }

    @Test fun editorTextForm() {
        val z = TapZones.parse("left=app:com.spotify.music; right=tel:+1555; top=https://example.com; bottom=script")
        assertEquals("com.spotify.music", z[0].app)
        assertEquals("tel:+1555", z[1].link)
        assertEquals("https://example.com", z[2].url)
        assertTrue(z[3].app.isEmpty() && z[3].link.isEmpty() && z[3].url.isEmpty())
        assertEquals("left=app:com.spotify.music; right=tel:+1555; top=https://example.com; bottom=script", TapZones.format(z))
    }

    private fun session(src: String, l: Launch, notified: MutableList<NotifyOpts> = mutableListOf()) =
        ScriptSession(src, emptyMap(), ScriptEnv(launch = l, zoneAreas = setOf("left", "right"), notify = { _, _, o -> notified += o }))

    @Test fun scriptSetsDeclaredTargets() {
        val s = session("widget.setTapTarget('left', {app:'com.spotify.music'}); widget.setTapTarget('right', {link:'tel:' + '+1555'}); widget.setTapTarget('widget', 'https://example.com/a');",
            launch(listOf("com.spotify.music"), listOf("tel")))
        assertTrue(s.start())
        val t = s.prepareFrame().taps
        assertEquals("com.spotify.music", t["left"]?.app)
        assertEquals("tel:+1555", t["right"]?.link)
        assertEquals("https://example.com/a", t["widget"]?.link)
        assertTrue(s.problems.isEmpty())
    }

    @Test fun scriptCannotOpenUndeclaredTargets() {
        val s = session("widget.setTapTarget('left', {app:'com.evil.app'});", launch())
        s.start()
        assertTrue(s.problems.any { it.message.contains("not listed") })
        assertNull(s.prepareFrame().taps["left"])
        val s2 = session("widget.setTapTarget('left', {link:'tel:+1'});", launch())
        s2.start()
        assertTrue(s2.problems.any { it.message.contains("not allowed") })
        val s3 = session("widget.setTapTarget('nowhere', 'https://example.com');", launch())
        s3.start()
        assertTrue(s3.problems.any { it.message.contains("tap zones") })
    }

    @Test fun notifyChecksDeclarations() {
        val got = mutableListOf<NotifyOpts>()
        val s = session("widget.notify('a','b',{app:'com.spotify.music'}); widget.notify('c','d',{link:'tel:+1', app:'com.evil.app'});", launch(listOf("com.spotify.music"), listOf("tel")), got)
        s.start()
        assertEquals("com.spotify.music", got[0].app)
        assertEquals("tel:+1", got[1].link)
        assertEquals("", got[1].app)                         // undeclared app dropped, warning recorded
        assertTrue(s.problems.any { it.message.contains("allowed apps") })
    }

    @Test fun clearingATarget() {
        val s = session("widget.setTapTarget('left', 'https://example.com'); widget.setTapTarget('left', null);", launch())
        s.start()
        assertNull(s.prepareFrame().taps["left"])
        assertNotNull(s)
    }
}
