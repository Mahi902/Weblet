package com.mahi902.weblet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class SymbolsTest {
    @Before fun load() {
        val f = listOf("src/main/assets/symbols.txt", "app/src/main/assets/symbols.txt").map { File(it) }.first { it.exists() }
        Symbols.loadNames(f.readLines().asSequence())
    }

    @Test fun namesLoaded() {
        assertTrue(Symbols.has("home"))
        assertTrue(Symbols.has("thermostat"))
    }

    @Test fun searchRanksNearestFirst() {
        val r = Symbols.search("ho")
        assertTrue(r.isNotEmpty())
        assertTrue(r.all { it.startsWith("ho") })
        assertEquals("home", Symbols.search("home").first())
        assertTrue(Symbols.search("").isNotEmpty())
    }

    @Test fun openTokenAtCursor() {
        val t = Symbols.tokenAt("Temp [SYM_ho", 12)!!
        assertEquals(5, t.start); assertEquals(12, t.end); assertEquals("ho", t.query)
        val empty = Symbols.tokenAt("[SYM_", 5)!!
        assertEquals("", empty.query)
    }

    @Test fun closedAndStrayBracketsAreReplacedTogether() {
        val s = "[SYM_ho]]"
        val t = Symbols.tokenAt(s, 7)!!            // cursor before the first ]
        assertEquals(0, t.start); assertEquals(9, t.end); assertEquals("ho", t.query)
        val t2 = Symbols.tokenAt(s, 8)!!           // cursor right after the first ]
        assertEquals(0, t2.start); assertEquals(9, t2.end)
        assertEquals("[SYM_home]", s.replaceRange(t.start, t.end, "[SYM_home]"))
    }

    @Test fun cursorInsideNameUsesWholeName() {
        val t = Symbols.tokenAt("a [SYM_hom] b", 8)!!
        assertEquals("hom", t.query); assertEquals(2, t.start); assertEquals(10, t.end)
    }

    @Test fun notATokenReturnsNull() {
        assertNull(Symbols.tokenAt("hello", 5))
        assertNull(Symbols.tokenAt("[SYM_ho x", 9))
        assertNull(Symbols.tokenAt("[SYM_ho] more", 13))
        assertNotNull(Symbols.tokenAt("[SYM_home]", 10))
    }
}
