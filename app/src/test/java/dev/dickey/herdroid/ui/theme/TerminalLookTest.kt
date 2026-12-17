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

    @Test fun `every palette has 16 colours, and text that reads, also when it is selected`() {
        TerminalLook.entries.forEach { look ->
            assertEquals("${look.id} needs 16 ANSI colours", 16, look.ansi.size)
            assertTrue("${look.id} text must be readable", look.ansi.all { it and 0xFF000000.toInt() != 0 })
            assertTrue("${look.id} text on background is ${look.textContrast()}", look.textContrast() >= 4.5)
            assertTrue("${look.id} selected text", AccentColor.contrast(look.foreground, look.selection) >= 4.0)
            assertTrue("${look.id} selection must differ from the ground", look.selection != look.background)
        }
    }

    @Test fun `the palettes are the published ones`() {
        fun hex(l: TerminalLook) = l.ansi.joinToString(" ") { "%06x".format(it and 0xFFFFFF) }
        assertEquals("282828 cc241d 98971a d79921 458588 b16286 689d6a a89984 928374 fb4934 b8bb26 fabd2f 83a598 d3869b 8ec07c ebdbb2", hex(TerminalLook.GruvboxDark))
        assertEquals("45475a f38ba8 a6e3a1 f9e2af 89b4fa f5c2e7 94e2d5 a6adc8 585b70 f37799 89d88b ebd391 74a8fc f2aede 6bd7ca bac2de", hex(TerminalLook.CatppuccinMocha))
        assertEquals("3b4252 bf616a a3be8c ebcb8b 81a1c1 b48ead 88c0d0 e5e9f0 4c566a bf616a a3be8c ebcb8b 81a1c1 b48ead 8fbcbb eceff4", hex(TerminalLook.Nord))
        assertEquals("073642 dc322f 859900 b58900 268bd2 d33682 2aa198 eee8d5 002b36 cb4b16 586e75 657b83 839496 6c71c4 93a1a1 fdf6e3", hex(TerminalLook.SolarizedLight))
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
