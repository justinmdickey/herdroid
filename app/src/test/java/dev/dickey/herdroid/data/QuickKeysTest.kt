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
        assertEquals("y", QuickKeys.label(QuickKey.Key("y")))   // a plain letter is drawn as it is saved
        assertEquals("Y", QuickKeys.label(QuickKey.Key("y", QuickKeys.MOD_SHIFT)))   // Shift with it is the capital
        assertEquals("Alt+X", QuickKeys.label(QuickKey.Key("x", QuickKeys.MOD_ALT)))
        assertEquals("hi there", QuickKeys.label(QuickKey.Text("hi there")))
    }

    @Test fun `a chip cuts a long snippet and the screen reader gets words`() {
        val long = "a".repeat(40)
        assertEquals("a".repeat(16) + "\u2026", QuickKeys.chipLabel(QuickKey.Text(long)))
        assertEquals("short", QuickKeys.chipLabel(QuickKey.Text("short")))
        assertEquals("Esc", QuickKeys.chipLabel(QuickKey.Key("esc")))
        assertEquals(long, QuickKeys.chipSpeech(QuickKey.Text(long)))
        assertEquals("Left", QuickKeys.chipSpeech(QuickKey.Key("left")))
        assertEquals("Up", QuickKeys.chipSpeech(QuickKey.Key("up")))
        assertEquals("Down", QuickKeys.chipSpeech(QuickKey.Key("down")))
        assertEquals("Right", QuickKeys.chipSpeech(QuickKey.Key("right")))
        assertEquals("Esc", QuickKeys.chipSpeech(QuickKey.Key("esc")))
        assertEquals("Paste", QuickKeys.chipSpeech(QuickKey.Paste))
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
        assertTrue(!QuickKeys.valid(QuickKey.Key("a", 8)))    // ... and bit 3, which the old check let through
        assertTrue(QuickKeys.valid(QuickKey.Key("a", QuickKeys.MOD_SHIFT)))
        assertTrue(QuickKeys.valid(QuickKey.Key("z", QuickKeys.MOD_CTRL or QuickKeys.MOD_ALT)))
        assertTrue(!QuickKeys.valid(QuickKey.Key("A")))       // a single character is only a-z or 0-9
        assertTrue(!QuickKeys.valid(QuickKey.Key("!")))
        assertTrue(QuickKeys.valid(QuickKey.Text("ok")))
        assertTrue(!QuickKeys.valid(QuickKey.Text("   ")))    // blank is not a snippet
        assertTrue(!QuickKeys.valid(QuickKey.Text("a\u0085b")))  // a C1 control character
        assertTrue(!QuickKeys.valid(QuickKey.Text("a\u2028b")))  // a line separator
        assertTrue(!QuickKeys.valid(QuickKey.Text("a\u2029b")))
    }

    @Test fun `moves and removes name the entry and ignore what is gone`() {
        val a = QuickKey.Key("a"); val b = QuickKey.Key("b"); val c = QuickKey.Key("c")
        val list = listOf(a, b, c)
        assertEquals(listOf(b, a, c), QuickKeys.moved(list, a, 1))
        assertEquals(list, QuickKeys.moved(list, a, 0))          // onto its own spot: nothing
        assertEquals(list, QuickKeys.moved(list, QuickKey.Key("z"), 1))   // not in the list: nothing
        assertEquals(list, QuickKeys.moved(list, a, 5))          // out of range: nothing
        assertEquals(listOf(b, c), QuickKeys.removed(list, a))
        assertEquals(list, QuickKeys.removed(list, QuickKey.Key("z")))
        assertEquals(listOf(a, b, c, QuickKey.Key("d")), QuickKeys.added(list, QuickKey.Key("d")))
        val full = (1..QuickKeys.MAX_ENTRIES).map { QuickKey.Key("esc") }
        assertEquals(full, QuickKeys.added(full, QuickKey.Key("d")))   // a full list stays full
    }

    @Test fun `a snippet lands in the draft on its own space`() {
        assertEquals("lgtm", QuickKeys.insertSnippet("", "lgtm"))
        assertEquals("fix lgtm", QuickKeys.insertSnippet("fix", "lgtm"))
        assertEquals("fix lgtm", QuickKeys.insertSnippet("fix ", "lgtm"))
        assertEquals("fix\nlgtm", QuickKeys.insertSnippet("fix\n", "lgtm"))
        assertEquals("fix", QuickKeys.insertSnippet("fix", ""))
    }

    @Test fun `a damaged line never breaks a whole list`() {
        val decoded = QuickKeys.decode("k:esc\n??? \nk:tab:1\ns:yes", QuickKeys.DEFAULT_SCREEN)
        assertEquals(listOf(QuickKey.Key("esc"), QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("yes")), decoded)
        assertEquals(QuickKeys.DEFAULT_SCREEN, QuickKeys.decode(null, QuickKeys.DEFAULT_SCREEN))
        assertEquals("k:tab:1", QuickKeys.encode(listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT))))
        assertEquals(QuickKeys.MAX_ENTRIES, QuickKeys.decode((1..25).joinToString("\n") { "k:${'a' + it - 1}" }, QuickKeys.DEFAULT_SCREEN).size)
        assertEquals(QuickKeys.MAX_ENTRIES, QuickKeys.encode((1..25).map { QuickKey.Key("esc") }).lines().size)
    }

    @Test fun `a snippet keeps what it holds`() {
        assertEquals(listOf(QuickKey.Text("a:b=c d")), QuickKeys.decode("s:a:b=c d", emptyList()))
    }

    @Test fun `two fast edits apply in order to the stored list`() = runBlocking {
        val s = Settings(MemoryKv())
        val a = QuickKey.Key("a"); val c = QuickKey.Key("c")
        s.setQuickScreen(listOf(a, QuickKey.Key("b"), c))
        // Two removes of the last entry in a row: the first takes it, the second finds no "c" and changes nothing.
        s.editQuickScreen { QuickKeys.removed(it, c) }
        s.editQuickScreen { QuickKeys.removed(it, c) }
        assertEquals(listOf(a, QuickKey.Key("b")), s.quickScreen.first())
        // Two fast taps of "move down" on the first entry both name it and the target the stale list gave: it moves once.
        s.editQuickScreen { QuickKeys.moved(it, a, 1) }
        s.editQuickScreen { QuickKeys.moved(it, a, 1) }
        assertEquals(listOf(QuickKey.Key("b"), a), s.quickScreen.first())
    }

    @Test fun `reset clears the saved value and the default shows`() = runBlocking {
        val kv = MemoryKv()
        val s = Settings(kv)
        s.setQuickScreen(listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT)))
        s.setQuickTerminal(listOf(QuickKey.Paste))
        s.clearQuickScreen()
        assertNull(kv.get("quick_screen_keys"))
        assertEquals(QuickKeys.DEFAULT_SCREEN, s.quickScreen.first())
        assertEquals(listOf(QuickKey.Paste), s.quickTerminal.first())   // the other list is untouched
        s.clearQuickTerminal()
        assertNull(kv.get("quick_terminal_keys"))
        assertEquals(QuickKeys.DEFAULT_TERMINAL, s.quickTerminal.first())
    }

    @Test fun `a key is in a list once, and a shift nobody can tell is dropped`() {
        val list = listOf(QuickKey.Key("a"), QuickKey.Text("hi"))
        assertEquals(list, QuickKeys.added(list, QuickKey.Key("a")))
        assertEquals(list, QuickKeys.added(list, QuickKey.Text("hi")))
        fun add(name: String, mods: Int) = QuickKeys.added(emptyList(), QuickKey.Key(name, mods)).single() as QuickKey.Key
        assertEquals(0, add("1", QuickKeys.MOD_SHIFT).mods)
        assertEquals(0, add("space", QuickKeys.MOD_SHIFT).mods)
        assertEquals(QuickKeys.MOD_CTRL, add("a", QuickKeys.MOD_CTRL or QuickKeys.MOD_SHIFT).mods)
        assertEquals(QuickKeys.MOD_SHIFT, add("a", QuickKeys.MOD_SHIFT).mods)
        assertEquals(QuickKeys.MOD_SHIFT, add("tab", QuickKeys.MOD_SHIFT).mods)
        assertEquals(listOf(QuickKey.Key("a"), QuickKey.Key("b")), QuickKeys.decode("k:a\nk:a\nk:b", emptyList()))
    }

    @Test fun `a shortened snippet never ends in half an emoji`() {
        assertEquals("a".repeat(15) + "\u2026", QuickKeys.chipLabel(QuickKey.Text("a".repeat(15) + "\uD83D\uDE00 and more")))
    }
}
