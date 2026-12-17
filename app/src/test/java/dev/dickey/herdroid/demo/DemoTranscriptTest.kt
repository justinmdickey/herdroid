package dev.dickey.herdroid.demo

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
}
