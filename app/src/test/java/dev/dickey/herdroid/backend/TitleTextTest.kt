package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleTextTest {
    @Test fun `drops a status glyph, spinner or Codex mark in front of the title`() {
        assertEquals("Fix the login bug", TitleText.clean("⠋ Fix the login bug"))
        assertEquals("Claude Code", TitleText.clean("✳ Claude Code"))
        assertEquals("Fix", TitleText.clean("◐ Fix"))
        assertEquals("my-repo", TitleText.clean("[ ! ] my-repo"))
        assertEquals("my-repo", TitleText.clean("[ . ] my-repo"))
        assertEquals("Working", TitleText.clean("✦  Working"))
        assertEquals("Thinking", TitleText.clean("⠋ - Thinking"))
        assertEquals("thinking", TitleText.clean("⏳ thinking"))
    }

    @Test fun `keeps a title that starts with a letter, digit, bracket, quote or emoji`() {
        assertEquals("Fix the login bug", TitleText.clean("Fix the login bug"))
        assertEquals("[web] login", TitleText.clean("[web] login"))
        assertEquals("“quoted” title", TitleText.clean("“quoted” title"))
        assertEquals("⚠️ approval", TitleText.clean("⚠️ approval"))
        assertEquals("(wip) login", TitleText.clean("(wip) login"))
        assertEquals("🔴 login", TitleText.clean("🔴 login"))
        assertEquals("❤️ deploy", TitleText.clean("❤️ deploy"))
        assertEquals("2 tasks", TitleText.clean("2 tasks"))
    }

    @Test fun `an empty or all-glyph title is empty`() {
        assertEquals("", TitleText.clean(""))
        assertEquals("", TitleText.clean("⠋ "))
        assertEquals("", TitleText.clean("✳"))
    }
}
