package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private fun r(id: String, state: AgentState, msg: String = "", name: String = id, live: Boolean = true) =
    AgentRow(Agent("m1", id, name, state = state, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null, message = msg, live = live, promptKey = msg), "Laptop")

class RollUpTest {
    @Test fun `nobody blocked means no summary`() {
        assertNull(RollUp.of(listOf(r("a", AgentState.Working), r("b", AgentState.Done))))
        assertNull(RollUp.of(listOf(r("a", AgentState.Blocked, live = false))))
    }

    @Test fun `words for one, many and the rest`() {
        val one = RollUp.of(listOf(r("infra", AgentState.Blocked, "Run rm?"), r("b", AgentState.Working)))!!
        assertEquals("1 needs you", one.title)
        assertEquals("1 needs you · 1 working", one.subText)
        val many = RollUp.of(listOf(r("infra", AgentState.Blocked, "Run rm?"), r("build", AgentState.Blocked), r("w", AgentState.Working), r("d1", AgentState.Done), r("d2", AgentState.Done)))!!
        assertEquals("2 need you", many.title)
        assertEquals("2 need you · 1 working · 2 done", many.subText)
        assertEquals("infra, build", many.names)
        assertEquals("infra · Laptop · Run rm?", many.lines[0])
    }

    @Test fun `at most five lines and the rest counted`() {
        val s = RollUp.of((1..8).map { r("a$it", AgentState.Blocked) })!!
        assertEquals(5, s.lines.size); assertEquals(3, s.more); assertEquals("a1, a2, a3, +5", s.names)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `the engine posts the summary when its words change and takes it down at zero`() = runTest {
        val log = mutableListOf<String>()
        val sink = object : AlertSink {
            override fun blocked(row: AgentRow, token: BlockToken) {}
            override fun finished(row: AgentRow) {}
            override fun cleared(ref: AgentRef) {}
            override fun clearAll() { log += "clearAll" }
            override fun rollUp(summary: RollUp?) { log += summary?.title ?: "none" }
        }
        val rows = MutableStateFlow(listOf(r("a", AgentState.Working)))
        val on = MutableStateFlow(true)
        AlertEngine(backgroundScope, rows, on, MutableStateFlow(false), sink).start(); runCurrent()
        assertEquals(emptyList<String>(), log)
        rows.value = listOf(r("a", AgentState.Blocked, "x"), r("b", AgentState.Blocked, "y")); runCurrent()
        // an unrelated change (a stamp) re-publishes the list: no second post
        rows.value = listOf(r("a", AgentState.Blocked, "x").let { it.copy(agent = it.agent.copy(sinceMs = 9)) }, r("b", AgentState.Blocked, "y")); runCurrent()
        assertEquals(listOf("2 need you"), log)
        rows.value = listOf(r("a", AgentState.Working), r("b", AgentState.Blocked, "y")); runCurrent()
        assertEquals("1 needs you", log.last())
        rows.value = listOf(r("a", AgentState.Working), r("b", AgentState.Working)); runCurrent()
        assertEquals("none", log.last())
        on.value = false; runCurrent()
        assertEquals("clearAll", log.last())
    }
}
