package com.mahi902.weblet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTest {
    private fun spec(block: Style.() -> Unit): WidgetSpec = WidgetSpec(name = "bg").also { it.style.block() }

    @Test fun gradientRoundTrip() {
        val s = spec { gradientColors = mutableListOf("#FFFF0000", "#FF00FF00", "#FF0000FF"); gradientAngle = 45 }
        val back = parseWidget(s.toJson())
        assertEquals(listOf("#FFFF0000", "#FF00FF00", "#FF0000FF"), back.style.gradientColors)
        assertEquals(45, back.style.gradientAngle)
        assertTrue(Validation.validate(back, emptySet()).isEmpty())
    }

    @Test fun gradientValidation() {
        assertTrue(Validation.validate(spec { gradientColors = mutableListOf("#FFFF0000") }, emptySet()).any { it.contains("2–6") })
        assertTrue(Validation.validate(spec { gradientColors = MutableList(7) { "#FF000000" } }, emptySet()).any { it.contains("2–6") })
        assertTrue(Validation.validate(spec { gradientColors = mutableListOf("red", "#FF000000") }, emptySet()).any { it.contains("colours") })
        assertTrue(Validation.validate(spec { gradientColors = mutableListOf("#FF000000", "#FFFFFFFF"); gradientAngle = 400 }, emptySet()).any { it.contains("angle") })
    }

    @Test fun imageBackgroundRoundTripAndAssets() {
        val s = spec { bgImage = "assets/img-12345678.png"; bgImageFit = "contain"; bgImageDim = 40 }
        val back = parseWidget(s.toJson())
        assertEquals("assets/img-12345678.png", back.style.bgImage)
        assertEquals("contain", back.style.bgImageFit)
        assertEquals(40, back.style.bgImageDim)
        assertEquals(setOf("assets/img-12345678.png"), back.usedAssets())
        assertTrue(Validation.validate(back, setOf("assets/img-12345678.png")).isEmpty())
        assertTrue(Validation.validate(back, emptySet()).any { it.contains("Background image is missing") })
    }

    @Test fun imageValidation() {
        val assets = setOf("assets/img-12345678.png")
        assertTrue(Validation.validate(spec { bgImage = "assets/img-12345678.png"; bgImageFit = "tile" }, assets).any { it.contains("fit") })
        assertTrue(Validation.validate(spec { bgImage = "assets/img-12345678.png"; bgImageDim = 95 }, assets).any { it.contains("0–80") })
    }

    @Test fun oldFilesStillRead() {
        val s = spec { background2 = "#FF123456" }
        val back = parseWidget(s.toJson())
        assertEquals("#FF123456", back.style.background2)
        assertTrue(back.style.gradientColors.isEmpty())
        assertTrue(back.usedAssets().isEmpty())
    }

    @Test fun scriptGradientOverride() {
        val s = ScriptSession("widget.setGradient(90, ['#FF000000', '#FFFF0000']);", emptyMap(), ScriptEnv())
        assertTrue(s.start())
        val g = s.prepareFrame().gradient
        assertNotNull(g)
        assertEquals(90, g!!.angle)
        assertEquals(listOf("#FF000000", "#FFFF0000"), g.colors)
        val s2 = ScriptSession("widget.setGradient(0, ['#FF000000', '#FFFF0000']); widget.setBackground('#FF112233');", emptyMap(), ScriptEnv())
        s2.start()
        assertNull(s2.prepareFrame().gradient)           // setBackground replaces the gradient
        val s3 = ScriptSession("widget.setGradient(0, ['#FF000000']);", emptyMap(), ScriptEnv())
        s3.start()
        assertTrue(s3.problems.any { it.message.contains("2–6") })
    }
}
