package dev.dickey.herdroid.backend.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingSendsTest {
    private fun u(id: String, text: String, images: Int = 0) = UserMsg(id, text, attachments = List(images) { "Image" })
    private fun PendingSends.texts() = list.map { it.text }
    private fun PendingSends.sentLast(at: Long) = sent(list.last().id, at)

    @Test fun `a message shows at once and goes when the transcript has it`() {
        val old = listOf(u("u1", "hello"), AgentMsg("a1", "hi"))
        val p = PendingSends().start("fix it", old)
        assertEquals(listOf("fix it"), p.texts())
        assertEquals(listOf("fix it"), p.sentLast(1_000).settle(old, 2_000, busy = true).texts())
        assertTrue(p.sentLast(1_000).settle(old + u("u2", "fix it"), 3_000, busy = true).list.isEmpty())
    }

    @Test fun `the transcript can be quicker than the server's answer`() {
        val p = PendingSends().start("fix it", emptyList())
        val done = p.settle(listOf(u("u1", "fix it")), 1_000, busy = true)
        assertTrue(done.list.isEmpty())
        assertTrue("a late answer brings nothing back", done.sent(p.list.single().id, 1_100).list.isEmpty())
    }

    @Test fun `an older message with the same text does not count`() {
        val old = listOf(u("u1", "yes"))
        assertEquals(listOf("yes"), PendingSends().start("yes", old).sentLast(0).settle(old, 2_500, busy = true).texts())
    }

    @Test fun `the same text sent twice is two messages all the way`() {
        var p = PendingSends().start("again", emptyList()).sentLast(0).start("again", emptyList()).sentLast(10)
        assertEquals(2, p.list.size)
        val one = listOf(u("u1", "again"))
        p = p.settle(one, 2_500, busy = true)
        assertEquals("one real, one on its way", 1, p.list.size)
        p = p.settle(one, 5_000, busy = true)
        assertEquals("the same real one is not used again", 1, p.list.size)
        p = p.settle(one + u("u2", "again"), 7_500, busy = true)
        assertTrue(p.list.isEmpty())
    }

    @Test fun `a third one after both arrived waits for its own`() {
        val two = listOf(u("u1", "again"), u("u2", "again"))
        var p = PendingSends().start("again", emptyList()).start("again", emptyList()).settle(two, 0, busy = true)
        p = p.start("again", two).settle(two, 2_500, busy = true)
        assertEquals(1, p.list.size)
        assertTrue(p.settle(two + u("u3", "again"), 5_000, busy = true).list.isEmpty())
    }

    @Test fun `a failed send leaves the others`() {
        val p = PendingSends().start("a", emptyList()).start("b", emptyList())
        assertEquals(listOf("b"), p.failed(p.list.first().id).texts())
    }

    @Test fun `one the transcript never shows goes half a minute after the agent is done`() {
        var p = PendingSends().start("/clear", emptyList()).sentLast(0)
        p = p.settle(emptyList(), 120_000, busy = true)
        assertEquals("queued while it works", 1, p.list.size)
        p = p.settle(emptyList(), 121_000, busy = false)
        p = p.settle(emptyList(), 150_000, busy = false)
        assertEquals(1, p.list.size)
        assertTrue(p.settle(emptyList(), 151_000, busy = false).list.isEmpty())
    }

    @Test fun `nothing stays longer than the limit, however long the agent works`() {
        val p = PendingSends().start("x", emptyList()).sentLast(0)
        assertEquals(1, p.settle(emptyList(), PendingSends.MAX_MS - 1, busy = true).list.size)
        assertTrue(p.settle(emptyList(), PendingSends.MAX_MS, busy = true).list.isEmpty())
    }

    @Test fun `an agent that was idle for long still gets its half minute`() {
        var p = PendingSends().settle(emptyList(), 0, busy = false)
        p = p.start("x", emptyList()).sentLast(500_000).settle(emptyList(), 502_500, busy = false)
        assertEquals(1, p.list.size)
        assertTrue(p.settle(emptyList(), 530_000, busy = false).list.isEmpty())
    }

    @Test fun `an answer to a question is not waited for while the agent works on`() {
        val p = PendingSends().start("eu-west-1", emptyList(), answer = true).sentLast(0)
        assertEquals(1, p.settle(emptyList(), 29_000, busy = true).list.size)
        assertTrue(p.settle(emptyList(), 30_000, busy = true).list.isEmpty())
    }

    @Test fun `a send in flight does not time out`() {
        assertEquals(1, PendingSends().start("x", emptyList()).settle(emptyList(), Long.MAX_VALUE / 2, busy = false).list.size)
    }

    @Test fun `spaces, line ends, an uploaded picture's path and a long paste are the same message`() {
        val path = "/home/me/.cache/herdroid/attachments/20260105-090000-shot.png"
        assertTrue(PendingSends.same("one\n\n two", u("u", "one\r\ntwo")))
        assertTrue(PendingSends.same("what is this $path", u("u", "what is this [Image #1]", 1)))
        assertTrue(PendingSends.same(path, u("u", "", 1)))
        assertTrue(PendingSends.same("read this: " + "line\n".repeat(50), u("u", "read this: [Pasted text #1 +50 lines]")))
        assertFalse(PendingSends.same("something else", u("u", "read this: [Pasted text #1 +50 lines]")))
        assertFalse(PendingSends.same("go", u("u", "go on")))
        assertFalse("an emoji is text too", PendingSends.same("👍", u("u", "👎")))
    }
}
