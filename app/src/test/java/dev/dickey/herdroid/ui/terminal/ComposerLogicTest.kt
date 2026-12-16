package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerLogicTest {
    @Test fun `the round button sends with text, stops a working agent without, and idles otherwise`() {
        assertEquals(ComposerAction.Send, composerAction("hi", working = false))
        assertEquals("text wins over working: a typed reply is sent, not a stop", ComposerAction.Send, composerAction("hi", working = true))
        assertEquals(ComposerAction.Stop, composerAction("", working = true))
        assertEquals(ComposerAction.Stop, composerAction("  \n ", working = true))
        assertEquals(ComposerAction.Idle, composerAction("", working = false))
    }

    @Test fun `chips are the live agents in list order`() {
        fun row(id: String, live: Boolean) = AgentRow(Agent("m", id, id, live = live), "box")
        val chips = hopChips(listOf(row("a", true), row("b", false), row("c", true)))
        assertEquals(listOf("a", "c"), chips.map { it.agent.id })
    }
}
