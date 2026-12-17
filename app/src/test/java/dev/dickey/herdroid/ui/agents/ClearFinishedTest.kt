package dev.dickey.herdroid.ui.agents

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ClearFinishedTest {
    private fun row(id: String, machine: String = "m", live: Boolean = false) = AgentRow(Agent(machine, id, id, live = live), machine)

    private class Backend : HerdrBackend {
        override val kind = BackendKind.Core
        override val agents: StateFlow<List<Agent>> = MutableStateFlow(emptyList())
        override val serverInfo: StateFlow<ServerInfo?> = MutableStateFlow(null)
        override val latencyMs: StateFlow<Long?> = MutableStateFlow(null)
        val removed = mutableListOf<String>()
        /** Ids this backend refuses, as the server refuses `rm` on a live one. */
        var refuses: String? = null
        override suspend fun run() {}
        override suspend fun readScreen(id: String, historyLines: Int) = ScreenText("")
        override suspend fun sendText(id: String, text: String, force: Boolean) = SendResult.Sent
        override suspend fun sendKeys(id: String, keys: List<String>) {}
        override suspend fun interrupt(id: String) {}
        override suspend fun kill(id: String) {}
        override suspend fun startAgent(spec: StartSpec) = "x"
        override suspend fun remove(id: String) {
            if (id == refuses) throw RpcFailure("live", "$id is still running")
            removed += id
        }
    }

    @Test fun `removes every finished one, on every machine`() = runTest {
        val b = Backend()
        val rows = listOf(row("t1"), row("t2", machine = "n"), row("t3"))
        val r = clearFinished({ rows }, { b }, rows.map { it.ref })
        assertEquals(listOf("t1", "t2", "t3"), b.removed)
        assertEquals(3, r.removed); assertEquals(0, r.kept)
    }

    @Test fun `skips one that became live, checked again before its removal`() = runTest {
        val b = Backend()
        val current = mutableListOf(row("t1"), row("t2"))
        val removing = object : HerdrBackend by b {
            override suspend fun remove(id: String) {
                b.remove(id)
                // While t1 is removed, t2 comes back to life: the second removal must see that and skip it.
                val i = current.indexOfFirst { it.ref.encode() == "m|t2" }
                current[i] = current[i].copy(agent = current[i].agent.copy(live = true))
            }
        }
        val r = clearFinished({ current }, { removing }, listOf(AgentRef("m", "t1"), AgentRef("m", "t2")))
        assertEquals(listOf("t1"), b.removed)
        assertEquals(1, r.removed); assertEquals(1, r.kept)
    }

    @Test fun `a refusal counts as kept and does not stop the rest`() = runTest {
        val b = Backend(); b.refuses = "t2"
        val rows = listOf(row("t1"), row("t2"), row("t3"))
        val r = clearFinished({ rows }, { b }, rows.map { it.ref })
        assertEquals(listOf("t1", "t3"), b.removed)
        assertEquals(2, r.removed); assertEquals(1, r.kept)
    }

    @Test fun `a machine without a backend counts as kept, a gone terminal counts as nothing`() = runTest {
        val b = Backend()
        val r = clearFinished({ listOf(row("t1")) }, { null }, listOf(AgentRef("m", "t1"), AgentRef("m", "t9")))
        assertEquals(0, r.removed); assertEquals(1, r.kept)
    }

    @Test fun `the report says what was removed and what stayed`() {
        assertEquals("Removed 4 finished terminals", ClearReport(4, 0).message())
        assertEquals("Removed 1 finished terminal", ClearReport(1, 0).message())
        assertEquals("2 finished terminals stayed", ClearReport(0, 2).message())
        assertEquals("1 finished terminal stayed", ClearReport(0, 1).message())
        assertEquals("Removed 3 · 1 stayed", ClearReport(3, 1).message())
    }
}