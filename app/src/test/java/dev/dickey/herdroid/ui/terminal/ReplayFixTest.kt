package dev.dickey.herdroid.ui.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ReplayFixTest {
    private fun b(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    @Test fun `the alternate screen resets of a replay are dropped`() {
        val replay = b("\u0018\u001b[!p\u001b[?2004l\u001b[?1049l\u001b[?1047l\u001b[?47l\u001b[H\u001b[2Jhello")
        assertArrayEquals(b("\u0018\u001b[!p\u001b[?2004l\u001b[H\u001b[2Jhello"), ReplayFix.patch(replay))
    }

    @Test fun `entering the alternate screen is left alone`() {
        val d = b("\u001b[?1049hTUI")
        assertArrayEquals(d, ReplayFix.patch(d))
    }

    @Test fun `plain output is passed through untouched`() {
        val d = b("just text\r\n")
        assertSame(d, ReplayFix.patch(d))
    }
}
