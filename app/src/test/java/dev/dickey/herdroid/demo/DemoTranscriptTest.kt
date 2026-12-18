package dev.dickey.herdroid.demo

import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.chat.ChatStatus
import dev.dickey.herdroid.backend.chat.TranscriptSource
import dev.dickey.herdroid.backend.chat.UserMsg
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** In the demo a message you send shows up in that agent's chat a moment later, as with a real one. */
class DemoTranscriptTest {
    @Test fun `a sent message reaches the chat of its own agent after a moment`() = runTest {
        var now = 1_800_000_000_000L
        val b = DemoBackend("demo-a") { now }
        fun source(id: String) = b.agents.value.first { it.id == id }.let { a -> TranscriptSource(a.programKind, a.cwd, a.sessionId, { b.readOutput(it) }) }
        val docs = source("t2"); val tests = source("t3")
        suspend fun TranscriptSource.last() = poll().also { assertEquals(ChatStatus.Ready, it.status) }.items.filterIsInstance<UserMsg>().last().text
        val before = docs.last()
        b.sendText("t2", "Keep it \"short\",\nplease", force = false)
        assertEquals(before, docs.last())
        now += DemoTranscript.DELAY_MS
        assertEquals("Keep it \"short\",\nplease", docs.last())
        assertEquals("the other agents' chats stay as they were", before, tests.last())
    }

    @Test fun `any key answers a waiting agent, whatever a quick key spells it`() = runTest {
        val b = DemoBackend("demo-a") { 1_800_000_000_000L }
        val blocked = b.agents.value.filter { it.state == AgentState.Blocked }.map { it.id }
        assertEquals(listOf("t1", "t6", "t9"), blocked)
        // "shift+tab" and "y" are quick keys a real machine would get; the demo must not stay stuck on the question.
        b.sendKeys("t1", listOf("shift+tab"))
        b.sendKeys("t6", listOf("y"))
        assertEquals(2, blocked.count { id -> b.agents.value.first { it.id == id }.state == AgentState.Working })
        assertEquals("● Continuing\n\n  Thinking...\n", b.readScreen("t1").text)
        // An empty list of keys is no key at all.
        val idle = DemoBackend("demo-b") { 1_800_000_000_000L }
        idle.sendKeys("t1", emptyList())
        assertEquals(AgentState.Blocked, idle.agents.value.first { it.id == "t1" }.state)
    }
}
