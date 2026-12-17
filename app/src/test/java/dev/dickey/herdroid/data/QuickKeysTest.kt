package dev.dickey.herdroid.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickKeysTest {
    @Test fun `defaults are the keys of today`() {
        assertEquals(listOf(QuickKey.Key("esc"), QuickKey.Key("c", QuickKeys.MOD_CTRL), QuickKey.Key("tab")), QuickKeys.DEFAULT_SCREEN)
        assertEquals(
            listOf(QuickKey.Key("esc"), QuickKey.Key("tab"), QuickKey.StickyCtrl, QuickKey.Key("left"), QuickKey.Key("down"), QuickKey.Key("up"), QuickKey.Key("right"), QuickKey.Paste, QuickKey.Key("1"), QuickKey.Key("2"), QuickKey.Key("3"), QuickKey.Key("enter")),
            QuickKeys.DEFAULT_TERMINAL,
        )
    }

    @Test fun `labels are the words the screens show today`() {
        assertEquals("Esc", QuickKeys.label(QuickKey.Key("esc")))
        assertEquals("Ctrl+C", QuickKeys.label(QuickKey.Key("c", QuickKeys.MOD_CTRL)))
        assertEquals("Tab", QuickKeys.label(QuickKey.Key("tab")))
        assertEquals("Shift+Tab", QuickKeys.label(QuickKey.Key("tab", QuickKeys.MOD_SHIFT)))
        assertEquals("Ctrl", QuickKeys.label(QuickKey.StickyCtrl))
        assertEquals("Paste", QuickKeys.label(QuickKey.Paste))
        assertEquals("\u2190", QuickKeys.label(QuickKey.Key("left")))
        assertEquals("Y", QuickKeys.label(QuickKey.Key("y")))
        assertEquals("Alt+X", QuickKeys.label(QuickKey.Key("x", QuickKeys.MOD_ALT)))
        assertEquals("hi there", QuickKeys.label(QuickKey.Text("hi there")))
    }

    @Test fun `a key is spelled the way the servers spell it`() {
        assertEquals("esc", QuickKeys.wire(QuickKey.Key("esc")))
        assertEquals("ctrl+c", QuickKeys.wire(QuickKey.Key("c", QuickKeys.MOD_CTRL)))
        assertEquals("shift+tab", QuickKeys.wire(QuickKey.Key("tab", QuickKeys.MOD_SHIFT)))
        assertEquals("y", QuickKeys.wire(QuickKey.Key("y")))
        assertEquals("ctrl+alt+x", QuickKeys.wire(QuickKey.Key("x", QuickKeys.MOD_CTRL or QuickKeys.MOD_ALT)))
        assertNull(QuickKeys.wire(QuickKey.Paste))
        assertNull(QuickKeys.wire(QuickKey.StickyCtrl))
        assertNull(QuickKeys.wire(QuickKey.Text("hi")))
    }

    @Test fun `save and restore keeps order, modifiers and snippets`() = runBlocking {
        val kv = MemoryKv()
        val s = Settings(kv)
        val list = listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("lgtm"), QuickKey.StickyCtrl, QuickKey.Key("x", QuickKeys.MOD_ALT))
        s.setQuickScreen(list)
        s.setQuickTerminal(list.reversed())
        assertEquals(list, s.quickScreen.first())
        assertEquals(list.reversed(), s.quickTerminal.first())
    }

    @Test fun `never saved means the default of today`() = runBlocking {
        val s = Settings(MemoryKv())
        assertEquals(QuickKeys.DEFAULT_SCREEN, s.quickScreen.first())
        assertEquals(QuickKeys.DEFAULT_TERMINAL, s.quickTerminal.first())
    }

    @Test fun `damaged data falls back to the default and skips what it cannot read`() = runBlocking {
        val kv = MemoryKv()
        val s = Settings(kv)
        kv.put("quick_screen_keys", "{ not a list")
        assertEquals(QuickKeys.DEFAULT_SCREEN, s.quickScreen.first())
        kv.put("quick_screen_keys", "k:esc\nnonsense\nk:nope:4\ns:\nk:\n")
        assertEquals(listOf(QuickKey.Key("esc")), s.quickScreen.first())
        kv.put("quick_terminal_keys", "")   // saved empty: the user removed everything
        assertEquals(emptyList<QuickKey>(), s.quickTerminal.first())
    }

    @Test fun `the caps hold`() {
        assertTrue(QuickKeys.valid(QuickKey.Key("home")))
        assertTrue(QuickKeys.valid(QuickKey.Key("7", QuickKeys.MOD_CTRL)))
        assertTrue(QuickKeys.valid(QuickKey.Text("a".repeat(QuickKeys.MAX_TEXT))))
        assertTrue(!QuickKeys.valid(QuickKey.Text("a".repeat(QuickKeys.MAX_TEXT + 1))))
        assertTrue(!QuickKeys.valid(QuickKey.Text("two\nlines")))
        assertTrue(!QuickKeys.valid(QuickKey.Text("tab\there")))
        assertTrue(!QuickKeys.valid(QuickKey.Key("")))
        assertTrue(!QuickKeys.valid(QuickKey.Key("f13")))
        assertTrue(!QuickKeys.valid(QuickKey.Key("a", 16)))   // an unknown modifier bit
    }

    @Test fun `a damaged line never breaks a whole list`() {
        val decoded = QuickKeys.decode("k:esc\n??? \nk:tab:1\ns:yes", QuickKeys.DEFAULT_SCREEN)
        assertEquals(listOf(QuickKey.Key("esc"), QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("yes")), decoded)
        assertEquals(QuickKeys.DEFAULT_SCREEN, QuickKeys.decode(null, QuickKeys.DEFAULT_SCREEN))
        assertEquals("k:tab:1", QuickKeys.encode(listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT))))
        assertEquals(QuickKeys.MAX_ENTRIES, QuickKeys.decode((1..25).joinToString("\n") { "k:esc" }, QuickKeys.DEFAULT_SCREEN).size)
        assertEquals(QuickKeys.MAX_ENTRIES, QuickKeys.encode((1..25).map { QuickKey.Key("esc") }).lines().size)
    }

    @Test fun `a snippet keeps what it holds`() {
        assertEquals(listOf(QuickKey.Text("a:b=c d")), QuickKeys.decode("s:a:b=c d", emptyList()))
    }
}