package dev.dickey.herdroid.ui.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class PeekLinesTest {
    @Test fun `keeps the last twelve lines and drops trailing blanks`() {
        val screen = (1..30).joinToString("\n") { "line $it" } + "\n\n   \n"
        val got = PeekLines.last(screen)
        assertEquals(12, got.size)
        assertEquals("line 19", got.first())
        assertEquals("line 30", got.last())
    }

    @Test fun `a short screen is shown whole and trailing spaces are trimmed`() {
        assertEquals(listOf("a", "", "b"), PeekLines.last("a  \n\nb   \n\n"))
    }

    @Test fun `an empty screen has no lines`() {
        assertEquals(emptyList<String>(), PeekLines.last("  \n\n"))
        assertEquals(emptyList<String>(), PeekLines.last(""))
    }
}
