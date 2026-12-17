package dev.dickey.herdroid.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The terminal palettes: the published values, a readable ground, and the app's own colours left exactly as they were. */
class TerminalLookTest {
    @Test fun `the app theme is the terminal palette byte for byte`() {
        val app = TerminalLook.APP
        assertEquals(TerminalPalette.FOREGROUND, app.foreground)
        assertEquals(TerminalPalette.BACKGROUND, app.background)
        assertEquals(TerminalPalette.SELECTION, app.selection)
        assertTrue(app.ansi contentEquals TerminalPalette.ANSI)
        assertEquals("app", app.id)
    }

    @Test fun `every palette has 16 colours, text on its ground and a cursor that reads`() {
        TerminalLook.entries.forEach { look ->
            assertEquals("${look.id} needs 16 ANSI colours", 16, look.ansi.size)
            assertTrue("${look.id} text must be readable", look.ansi.all { it and 0xFF000000.toInt() != 0 })
            assertTrue("${look.id} text on background is ${look.textContrast()}", look.textContrast() >= 4.5)
            assertTrue("${look.id} cursor must read on its ground", look.cursor != look.background && AccentColor.contrast(look.cursor, look.background) >= 3.0)
            assertTrue("${look.id} selection must differ from the ground", look.selection != look.background)
        }
    }

    @Test fun `an unknown or missing saved value falls back to the app theme`() {
        assertEquals(TerminalLook.APP, TerminalLook.byId(null))
        assertEquals(TerminalLook.APP, TerminalLook.byId(""))
        assertEquals(TerminalLook.APP, TerminalLook.byId("gruvbox-light"))
        assertEquals(TerminalLook.Nord, TerminalLook.byId("nord"))
    }

    @Test fun `every palette has its own id and label`() {
        assertEquals(TerminalLook.entries.size, TerminalLook.entries.map { it.id }.toSet().size)
        assertEquals(TerminalLook.entries.size, TerminalLook.entries.map { it.label }.toSet().size)
    }
}