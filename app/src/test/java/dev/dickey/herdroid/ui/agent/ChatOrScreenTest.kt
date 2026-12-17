package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.chat.ChatSnapshot
import dev.dickey.herdroid.backend.chat.ChatStatus
import dev.dickey.herdroid.backend.chat.TranscriptSource
import dev.dickey.herdroid.backend.chat.UserMsg
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Opening a session must not show the screen text for a moment before the chat. */
class ChatOrScreenTest {
    private val loading = ChatSnapshot.LOADING
    private val ready = ChatSnapshot(ChatStatus.Ready, listOf(UserMsg("u1", "hello")))
    private val none = ChatSnapshot(ChatStatus.Unavailable, reason = "no transcript")

    @Test fun `a chat that is loading is a loading state, never the screen text`() {
        assertEquals(AgentBody.Loading, agentBody(true, true, loading, waited = false))
        assertEquals(AgentBody.Chat, agentBody(true, true, ready, waited = false))
        assertEquals("a new conversation has nothing in it yet", AgentBody.Chat, agentBody(true, true, ChatSnapshot(ChatStatus.Ready, newConversation = true), false))
    }

    @Test fun `a choice that has not been read yet shows neither view`() {
        for (c in listOf(loading, ready)) {
            assertEquals(AgentBody.Loading, agentBody(null, true, c, waited = false))
            assertEquals(AgentBody.Loading, agentBody(true, null, c, waited = false))
        }
    }

    @Test fun `the screen text shows at once when it was chosen or there is no chat`() {
        assertEquals(AgentBody.Screen, agentBody(false, null, loading, waited = false))
        assertEquals(AgentBody.Screen, agentBody(null, false, loading, waited = false))
        assertEquals(AgentBody.Screen, agentBody(true, false, ready, waited = false))
        assertEquals(AgentBody.Screen, agentBody(true, true, none, waited = false))
        assertEquals(AgentBody.Screen, agentBody(true, true, ChatSnapshot(ChatStatus.Unavailable, degraded = true), waited = false))
    }

    @Test fun `a slow read ends at the screen text, and a chat that comes later still shows`() {
        assertEquals(AgentBody.Screen, agentBody(true, true, loading, waited = true))
        assertEquals(AgentBody.Chat, agentBody(true, true, ready, waited = true))
    }

    @Test fun `a link that fails every read ends at the screen text`() = runTest {
        val src = TranscriptSource(AgentProgram.Claude, "/work/app", null, { null })
        val seen = List(3) { agentBody(true, true, src.poll(), waited = false) }
        assertEquals(listOf(AgentBody.Loading, AgentBody.Loading, AgentBody.Screen), seen)
    }

    private fun key(id: String, session: String? = null, created: Long = 1) = ChatKey(AgentRef("m1", id), AgentProgram.Claude, "/work/app", session, created)

    @Test fun `a chat opened before is there at once, for the same conversation only`() {
        val l = LastChats(); l.read(key("t1", "s1"), ready)
        assertEquals(ready, l[key("t1", "s1")])
        assertNull("a new session", l[key("t1", "s2")])
        assertNull("another terminal that got the same id", l[key("t1", "s1", created = 2)])
    }

    @Test fun `a lost link keeps the last chat, a chat that is gone or unreadable does not`() {
        val l = LastChats(); val k = key("t1"); l.read(k, ready)
        l.read(k, loading); l.read(k, ChatSnapshot(ChatStatus.Unavailable, reason = "link"))
        assertEquals(ready, l[k])
        l.read(k, none)
        assertNull(l[k])
    }

    @Test fun `only the last few chats are kept`() {
        val l = LastChats(max = 2)
        l.read(key("t1"), ready); l.read(key("t2"), ready); l[key("t1")]; l.read(key("t3"), ready)
        assertEquals(listOf(true, false, true), listOf("t1", "t2", "t3").map { l[key(it)] != null })
    }
}
