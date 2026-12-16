package dev.dickey.herdroid.ui.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AltScrollTest {
    private fun modes(vararg chunks: String) = ScreenModes().also { m -> chunks.forEach { m.feed(it.toByteArray(Charsets.ISO_8859_1)) } }
    private fun s(b: ByteArray) = String(b, Charsets.ISO_8859_1)

    @Test fun `a shell stays on the normal screen with no mouse`() {
        val m = modes("\u001b[?2004h\$ ls\r\n")
        assertFalse(m.alternate); assertFalse(m.mouse)
    }

    @Test fun `entering and leaving the alternate screen is followed, even across chunks`() {
        assertTrue(modes("\u001b[?1049h").alternate)
        assertTrue(modes("hello \u001b[?10", "49h").alternate)
        assertFalse(modes("\u001b[?1049h", "\u001b[?1049l").alternate)
        assertTrue(modes("\u001b[?47h").alternate)
    }

    @Test fun `mouse reporting and its SGR encoding are followed`() {
        val m = modes("\u001b[?1049h\u001b[?1000h\u001b[?1006h")
        assertTrue(m.mouse && m.sgr)
        assertTrue(modes("\u001b[?1002h").mouse); assertTrue(modes("\u001b[?1003h").mouse)
        assertFalse(modes("\u001b[?1000h", "\u001b[?1000l").mouse)
        assertTrue(modes("\u001b[?1049;1000;1006h").let { it.alternate && it.mouse && it.sgr })
    }

    @Test fun `with mouse reporting a drag becomes wheel events`() {
        val m = modes("\u001b[?1049h\u001b[?1000h\u001b[?1006h")
        assertEquals("\u001b[<64;10;5M\u001b[<64;10;5M", s(WheelScroll.encode(m, 2, 10, 5)))
        assertEquals("\u001b[<65;10;5M", s(WheelScroll.encode(m, -1, 10, 5)))
    }

    @Test fun `mouse without SGR uses the classic encoding`() {
        val m = modes("\u001b[?1049h\u001b[?1000h")
        assertEquals("\u001b[M" + 96.toChar() + 33.toChar() + 33.toChar(), s(WheelScroll.encode(m, 1)))
    }

    @Test fun `without a mouse a drag becomes Page keys, and no movement sends nothing`() {
        val m = modes("\u001b[?1049h")
        assertEquals("\u001b[5~", s(WheelScroll.encode(m, 1)))
        assertEquals("\u001b[6~\u001b[6~", s(WheelScroll.encode(m, -2)))
        assertArrayEquals(ByteArray(0), WheelScroll.encode(m, 0))
    }

    @Test fun `page keys step further apart than wheel notches`() {
        assertTrue(WheelScroll.stepPx(modes("\u001b[?1049h"), 40f) > WheelScroll.stepPx(modes("\u001b[?1049h\u001b[?1000h"), 40f))
    }
}
