package dev.dickey.herdroid.ui.text

import dev.dickey.herdroid.ui.theme.TerminalPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiTest {
    private val pal = TerminalPalette.ANSI
    private fun parse(s: String) = Ansi.parse(s, pal)
    private val E = "\u001b"

    @Test fun `plain text is one unstyled run per line`() {
        val l = parse("one\ntwo")
        assertEquals(2, l.size)
        assertEquals(listOf(AnsiRun("one")), l[0])
    }

    @Test fun `16 colours use the terminal palette, bright ones the upper half`() {
        val l = parse("$E[31mred$E[0m $E[92mgreen$E[0m")[0]
        assertEquals(pal[1], l[0].style.fg); assertEquals("red", l[0].text)
        assertNull(l[1].style.fg)
        assertEquals(pal[10], l[2].style.fg)
    }

    @Test fun `256 colours map into the cube and the greys`() {
        val l = parse("$E[38;5;196mA$E[38;5;244mB$E[38;5;4mC$E[48;5;21mD")[0]
        assertEquals(0xFFFF0000.toInt(), l[0].style.fg)
        assertEquals(0xFF808080.toInt(), l[1].style.fg)
        assertEquals(pal[4], l[2].style.fg)
        assertEquals(0xFF0000FF.toInt(), l[3].style.bg)
    }

    @Test fun `truecolour is read for foreground and background`() {
        val l = parse("$E[38;2;18;52;86;48;2;1;2;3mX")[0][0]
        assertEquals(0xFF123456.toInt(), l.style.fg)
        assertEquals(0xFF010203.toInt(), l.style.bg)
    }

    @Test fun `bold dim italic underline inverse switch on and off`() {
        val l = parse("$E[1;2;3;4;7mA$E[22;23;24;27mB")[0]
        val a = l[0].style; val b = l[1].style
        assertTrue(a.bold && a.dim && a.italic && a.underline && a.inverse)
        assertFalse(b.bold || b.dim || b.italic || b.underline || b.inverse)
    }

    @Test fun `other escapes never leak into the text`() {
        val t = "$E[2J$E[H$E]0;title\u0007hi$E]8;;http://x$E\\link$E]8;;$E\\ $E[?25l$E[1;5Hok\r"
        assertEquals("hilink ok", parse(t)[0].joinToString("") { it.text })
    }

    @Test fun `powerline and nerd glyphs pass through untouched with their colours`() {
        val s = "$E[38;2;255;0;0m\uE0B0$E[0m \uF015 \uDB80\uDC01"
        val runs = parse(s)[0]
        assertEquals("\uE0B0", runs[0].text)
        assertEquals(" \uF015 \uDB80\uDC01", runs[1].text)
    }
}
