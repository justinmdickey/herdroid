package dev.dickey.herdroid.ui.agents

import org.junit.Assert.assertEquals
import org.junit.Test

class LastLineTest {
    @Test fun `takes the last line that has text`() {
        assertEquals("tester@box:~$", LastLine.of("ls\nfile\n\ntester@box:~$   \n\n\n"))
    }

    @Test fun `empty screen gives an empty line`() {
        assertEquals("", LastLine.of("   \n\n"))
        assertEquals("", LastLine.of(""))
    }

    @Test fun `collapses runs of spaces and cuts very long lines`() {
        assertEquals("a b c", LastLine.of("a    b\tc"))
        assertEquals(120, LastLine.of("x".repeat(500)).length)
    }

    @Test fun `drops terminal escape sequences that survived`() {
        assertEquals("ready", LastLine.of("\u001B[32mready\u001B[0m"))
    }
}
