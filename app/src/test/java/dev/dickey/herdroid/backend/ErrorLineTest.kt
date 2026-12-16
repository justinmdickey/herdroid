package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorLineTest {
    @Test fun `takes the last failure line and cleans it`() {
        val screen = "\u001B[31m⏺ Error: connect ECONNREFUSED 127.0.0.1:5432\u001B[0m\n  ⎿  npm ERR! code ELIFECYCLE\n\n> \n"
        assertEquals("npm ERR! code ELIFECYCLE", ErrorLine.of(screen))
    }

    @Test fun `strips box drawing and caps length`() {
        assertEquals("API Error: 529 overloaded", ErrorLine.of("│ API Error: 529 overloaded │".trimEnd('│', ' ')))
        assertEquals(160, ErrorLine.of("error " + "x".repeat(400)).length)
    }

    @Test fun `no failure on the screen gives nothing`() {
        assertEquals("", ErrorLine.of("building...\nall good\n$ "))
    }

    @Test fun `overlay fills only an error row without its own message`() {
        fun row(id: String, s: AgentState, m: String = "") = AgentRow(Agent("m", id, id, state = s, message = m), "Box")
        val rows = listOf(row("a", AgentState.Error), row("b", AgentState.Error, "own"), row("c", AgentState.Working))
        val lines = rows.associate { it.ref to "from screen" }
        assertEquals(listOf("from screen", "own", ""), ErrorLine.overlay(rows, lines).map { it.agent.message })
    }
}
