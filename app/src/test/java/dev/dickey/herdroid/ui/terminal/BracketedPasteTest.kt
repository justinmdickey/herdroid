package dev.dickey.herdroid.ui.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BracketedPasteTest {
    private fun enc(t: String, on: Boolean) = String(BracketedPaste.encode(t, on))

    @Test fun `bracketed paste wraps the text and keeps blank lines`() {
        assertEquals("\u001b[200~a\n\nb\u001b[201~", enc("a\n\nb", true))
    }

    @Test fun `without the mode, line ends become Enter`() {
        assertEquals("a\r\rb", enc("a\n\nb", false))
        assertEquals("a\rb", enc("a\r\nb", false))
    }

    @Test fun `an end marker inside the text cannot cut the paste short`() {
        assertEquals("\u001b[200~ab\u001b[201~", enc("a\u001b[201~b", true))
    }

    @Test fun `the mode follows the program's switches, last one wins`() {
        val m = BracketedPaste.Mode()
        assertFalse(m.on)
        m.feed("prompt \u001b[?2004h$ ".toByteArray()); assertTrue(m.on)
        m.feed("\u001b[?2004l".toByteArray()); assertFalse(m.on)
        m.feed("\u001b[?2004l\u001b[?2004h".toByteArray()); assertTrue(m.on)
    }

    @Test fun `a switch split across two chunks is still seen`() {
        val m = BracketedPaste.Mode()
        m.feed("abc\u001b[?20".toByteArray()); assertFalse(m.on)
        m.feed("04h".toByteArray()); assertTrue(m.on)
    }

    @Test fun `bytes are utf-8`() {
        assertArrayEquals("\u001b[200~é\u001b[201~".toByteArray(Charsets.UTF_8), BracketedPaste.encode("é", true))
    }
}
