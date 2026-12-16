package dev.dickey.herdroid.ui.text

import dev.dickey.herdroid.ui.theme.TerminalPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPrepTest {
    private fun prep(s: String) = ScreenPrep.prepare(s, TerminalPalette.ANSI)

    @Test fun `empty rows above and below are cut, rows between stay`() {
        val p = prep("\n\n   \nfirst\n\nsecond   \n\n\n")
        assertEquals(listOf("first", "", "second"), p.lines.map { l -> l.joinToString("") { it.text } })
    }

    @Test fun `row padding is trimmed so width is the text, not the 120 columns`() {
        val p = prep("a".repeat(30) + " ".repeat(90) + "\nshort" + " ".repeat(100))
        assertEquals(30, p.cols)
    }

    @Test fun `a screen of only blanks is empty`() {
        assertTrue(prep("  \n \n\n").isEmpty)
    }

    @Test fun `width counts code points, so a private-use glyph above the BMP is one column`() {
        assertEquals(3, prep("a\uDB80\uDC01b").cols)
    }

    @Test fun `the text size shrinks to fit the width and stops at the floor, then wrapping takes over`() {
        // 120 columns on a 360 dp wide box: too wide even at the floor
        assertEquals(8.5f, ScreenPrep.fontSp(120, 340f), 0.001f)
        assertTrue(ScreenPrep.needsWrap(120, 340f))
        // 60 columns fits at a size between the floor and the ceiling
        val s = ScreenPrep.fontSp(60, 340f)
        assertTrue(s in 8.5f..12f)
        assertFalse(ScreenPrep.needsWrap(60, 340f))
        // a short screen keeps the full size
        assertEquals(12f, ScreenPrep.fontSp(40, 340f), 0.001f)
    }

    @Test fun `only private-use code points are symbols`() {
        assertTrue(ScreenPrep.isSymbol(0xE0B0)); assertTrue(ScreenPrep.isSymbol(0xF015)); assertTrue(ScreenPrep.isSymbol(0xF0001))
        assertFalse(ScreenPrep.isSymbol('a'.code)); assertFalse(ScreenPrep.isSymbol(0x2588))
    }
}
