package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The one decision "this quick key becomes this call with this modifier"; the bytes themselves are checked on an emulator. */
class QuickSendTest {
    @Test fun `a plain key goes out with no modifier`() {
        assertEquals(QuickSend.Key(0, VTermKey.ESCAPE), quickSend(QuickKey.Key("esc"), false))
        assertEquals(QuickSend.Key(0, VTermKey.TAB), quickSend(QuickKey.Key("tab"), false))
        assertEquals(QuickSend.Char(0, '1'.code), quickSend(QuickKey.Key("1"), false))
        assertEquals(QuickSend.Char(0, ' '.code), quickSend(QuickKey.Key("space"), false))
    }

    @Test fun `the sticky Ctrl joins the next key and the key clears it`() {
        assertEquals(QuickSend.ToggleCtrl(true), quickSend(QuickKey.StickyCtrl, false))
        assertEquals(QuickSend.ToggleCtrl(false), quickSend(QuickKey.StickyCtrl, true))
        assertEquals(QuickSend.Key(CTRL_MOD, VTermKey.ESCAPE), quickSend(QuickKey.Key("esc"), true))
        assertEquals(QuickSend.Char(CTRL_MOD, 'c'.code), quickSend(QuickKey.Key("c", QuickKeys.MOD_CTRL), true))   // ctrl+c with Ctrl sticky: one bit, not two
    }

    @Test fun `a saved modifier rides along`() {
        assertEquals(QuickSend.Key(QuickKeys.MOD_SHIFT, VTermKey.TAB), quickSend(QuickKey.Key("tab", QuickKeys.MOD_SHIFT), false))
        assertEquals(QuickSend.Char(QuickKeys.MOD_CTRL or QuickKeys.MOD_ALT, 'x'.code), quickSend(QuickKey.Key("x", QuickKeys.MOD_CTRL or QuickKeys.MOD_ALT), false))
        assertEquals(QuickSend.Key(CTRL_MOD or QuickKeys.MOD_ALT, VTermKey.LEFT), quickSend(QuickKey.Key("left", QuickKeys.MOD_ALT), true))
    }

    @Test fun `shift with a letter types the capital without the shift modifier`() {
        assertEquals(QuickSend.Char(0, 'A'.code), quickSend(QuickKey.Key("a", QuickKeys.MOD_SHIFT), false))
        assertEquals(QuickSend.Char(0, ' '.code), quickSend(QuickKey.Key("space", QuickKeys.MOD_SHIFT), false))
        // Ctrl and Alt keep every modifier they carry, shift included, and the character stays as saved.
        assertEquals(QuickSend.Char(QuickKeys.MOD_CTRL or QuickKeys.MOD_SHIFT, 'a'.code), quickSend(QuickKey.Key("a", QuickKeys.MOD_CTRL or QuickKeys.MOD_SHIFT), false))
        assertEquals(QuickSend.Char(QuickKeys.MOD_ALT or QuickKeys.MOD_SHIFT, 'a'.code), quickSend(QuickKey.Key("a", QuickKeys.MOD_ALT or QuickKeys.MOD_SHIFT), false))
    }

    @Test fun `a snippet is one write of its text and the sticky Ctrl stays`() {
        assertEquals(QuickSend.Snippet("lgtm 🎉"), quickSend(QuickKey.Text("lgtm 🎉"), false))
        assertEquals(QuickSend.Snippet("lgtm"), quickSend(QuickKey.Text("lgtm"), true))   // no control bit rides into a snippet
    }

    @Test fun `paste and a name with no key`() {
        assertEquals(QuickSend.Paste, quickSend(QuickKey.Paste, false))
        assertNull(quickSend(QuickKey.Key("f13"), false))   // never saved, but nothing goes out if one arrives
    }

    @Test fun `a capital after the sticky ctrl is the plain control key`() {
        val capital = QuickKey.Key("a", QuickKeys.MOD_SHIFT)
        assertEquals(QuickSend.Char(CTRL_MOD, 'a'.code), quickSend(capital, sticky = true))
        assertEquals(QuickSend.Char(0, 'A'.code), quickSend(capital, sticky = false))
    }
}
