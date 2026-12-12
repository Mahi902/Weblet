package com.mahi902.weblet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TapZonesTest {
    private fun spec(script: String = "widget.onTap('right', function(){});"): WidgetSpec {
        val s = WidgetSpec(name = "Zones", author = "Me", script = script)
        s.elements += Element("text", text = "Hi")
        return s
    }

    @Test fun validLeftRight() {
        val s = spec()
        s.tapZones += TapZone("left", "https://example.com/a")
        s.tapZones += TapZone("right")
        assertTrue(Validation.validate(s, emptySet()).isEmpty())
    }

    @Test fun mixedLayoutsRejected() {
        val s = spec()
        s.tapZones += TapZone("left", "https://example.com")
        s.tapZones += TapZone("top", "https://example.com")
        assertTrue(Validation.validate(s, emptySet()).any { it.contains("one layout") })
    }

    @Test fun scriptZoneNeedsScriptAndLinkNeedsHttps() {
        val s = spec(script = "")
        s.tapZones += TapZone("left")
        s.tapZones += TapZone("right", "http://example.com")
        val p = Validation.validate(s, emptySet())
        assertTrue(p.any { it.contains("needs a link") })
        assertTrue(p.any { it.contains("https://") })
    }

    @Test fun unknownAreaAndDuplicatesRejected() {
        val s = spec()
        s.tapZones += TapZone("middle", "https://example.com")
        s.tapZones += TapZone("middle", "https://example.com")
        val p = Validation.validate(s, emptySet())
        assertTrue(p.any { it.contains("unique") })
        assertTrue(p.any { it.contains("must be one of") })
    }

    @Test fun jsonRoundTripAndMinAppVersion() {
        val s = spec()
        s.tapZones += TapZone("left", "https://example.com/a")
        s.tapZones += TapZone("right")
        val back = parseWidget(s.toJson())
        assertEquals(listOf("left", "right"), back.tapZones.map { it.area })
        assertEquals("https://example.com/a", back.tapZones[0].url)
        val pkg = Packages.writeWeblet(s, "zones", "1.0.0", emptyMap(), "2026-01-01T00:00:00Z")
        val m = java.util.zip.ZipInputStream(pkg.inputStream()).use { z ->
            generateSequence { z.nextEntry }.first { it.name == "manifest.json" }
            org.json.JSONObject(String(z.readBytes()))
        }
        assertEquals(3, m.getInt("minAppVersion"))
    }

    @Test fun textForm() {
        val z = TapZones.parse("left=https://example.com; right=script")
        assertEquals("left=https://example.com; right=script", TapZones.format(z))
    }
}
