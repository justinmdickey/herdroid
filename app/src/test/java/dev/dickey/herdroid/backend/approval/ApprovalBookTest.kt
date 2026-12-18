package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.PromptChanged
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.answerPrompt
import dev.dickey.herdroid.demo.DemoBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ApprovalBookTest {
    private class Screen(var text: String) : HerdrBackend by DemoBackend("demo-a") {
        val keys = mutableListOf<List<String>>()
        var after: String? = null
        override suspend fun readScreen(id: String, historyLines: Int) = ScreenText(text)
        override suspend fun readOutput(command: String, maxBytes: Int, timeoutMs: Long): ByteArray? = null
        override suspend fun sendKeys(id: String, keys: List<String>) { this.keys += keys; after?.let { text = it } }
    }

    private val scope = CoroutineScope(Dispatchers.Default)
    @After fun end() = scope.cancel()

    private val ref = AgentRef("m", "t1")
    private fun bash(c: String, vararg o: String = arrayOf("Yes", "No")) = ApprovalSamples.dialog("Bash command", listOf(c), options = o.toList())
    private fun row(a: Agent = ApprovalSamples.agent()) = listOf(AgentRow(a, "Laptop"))

    @Test fun `a waiting agent gets a summary, and loses it when it goes on`() = runBlocking<Unit> {
        val rows = MutableStateFlow(row())
        val b = Screen(bash("npm test"))
        val book = ApprovalBook(scope, rows, { b }, looks = listOf(0)).apply { start() }
        assertEquals("Run npm test", withTimeout(5_000) { book.all.first { it.isNotEmpty() } }[ref]!!.title)
        rows.value = row(ApprovalSamples.agent().copy(state = AgentState.Working, kind = null))
        withTimeout(5_000) { book.all.first { it.isEmpty() } }
    }

    @Test fun `a new prompt is read again, and one that left the screen is no longer certain`() = runBlocking<Unit> {
        val b = Screen(bash("npm test"))
        val book = ApprovalBook(scope, MutableStateFlow(row()), { b }, looks = listOf(0)).apply { start() }
        withTimeout(5_000) { book.all.first { it.isNotEmpty() } }
        b.text = bash("npm publish"); book.refresh(ref)
        assertEquals("Run npm publish", book.all.value[ref]!!.title)
        b.text = "redrawing"; book.refresh(ref)
        assertTrue(book.all.value[ref]!!.certain)
        book.refresh(ref)
        assertFalse(book.all.value[ref]!!.certain)
    }

    @Test fun `a screen that is not drawn yet is looked at again`() = runBlocking<Unit> {
        val b = Screen("")
        val book = ApprovalBook(scope, MutableStateFlow(row()), { b }, looks = listOf(0, 300)).apply { start() }
        withTimeout(5_000) { book.all.first { it.isNotEmpty() } }
        b.text = bash("npm test")
        withTimeout(5_000) { book.all.first { it[ref]?.title == "Run npm test" } }
    }

    private fun shown(text: String) = Approvals.of(ApprovalSamples.agent(), text, emptyList())

    @Test fun `an answer is picked by moving to it`() = runBlocking<Unit> {
        val text = bash("npm test", "Yes", "Yes, and don't ask again", "No")
        val b = Screen(text).apply { after = "● Running" }
        val a = shown(text)
        b.choose("t1", a, a.choices.single(), settleMs = 0)
        assertEquals(listOf(listOf("down", "enter")), b.keys)
    }

    @Test fun `nothing is sent when the prompt is another one`() = runBlocking<Unit> {
        val a = shown(bash("npm test", "Yes", "Yes, and don't ask again", "No"))
        val b = Screen(bash("npm publish", "Yes", "Yes, and don't ask again", "No"))
        for (f in listOf<suspend () -> Unit>({ b.choose("t1", a, a.choices.single(), 0) }, { b.expectShown("t1", a) })) {
            try { f(); fail("sent to another prompt") } catch (e: PromptChanged) { delay(1) }
        }
        assertEquals(emptyList<List<String>>(), b.keys)
    }

    @Test fun `approve refuses a menu whose only yes lasts`() = runBlocking<Unit> {
        val b = Screen(bash("npm test", "Yes, and don't ask again", "No"))
        try { b.answerPrompt("t1", yes = true, settleMs = 0); fail("picked a lasting yes") } catch (e: PromptChanged) { delay(1) }
        assertEquals(emptyList<List<String>>(), b.keys)
    }

    @Test fun `the demo shows good examples`() = runBlocking<Unit> {
        val a = DemoBackend("demo-a"); val b = DemoBackend("demo-b")
        val rows = a.agents.value.map { AgentRow(it, "A") } + b.agents.value.map { AgentRow(it, "B") }
        val book = ApprovalBook(scope, MutableStateFlow(rows), { if (it == "demo-a") a else b }, looks = listOf(0)).apply { start() }
        val all = withTimeout(5_000) { book.all.first { it.size == 4 } }
        val script = all[AgentRef("demo-a", "t1")]!!
        assertEquals("Run rm -rf build/ and 10 more", script.title); assertEquals("Add a rounding test and run it", script.about); assertEquals("Hook: Deletes a folder (rm -rf). User must confirm.", script.reason)
        assertEquals("rm -rf build/", script.preview(6).lines.single { it.mark }.text); assertTrue(script.certain)
        val push = all[AgentRef("demo-a", "t6")]!!
        assertTrue(push.certain)
        assertEquals("git push origin v2.1", push.preview(6).lines.first().text); assertEquals("Rule: ask before Bash(git push:*)", push.reason); assertEquals(1, push.choices.size)
        assertEquals(listOf("eu-west-1", "us-east-1"), all[AgentRef("demo-b", "t1")]!!.choices.map { it.text })
    }

    @Test fun `approve presses the answer that was read with the prompt, also far from the end of the screen`() = runBlocking<Unit> {
        val options = listOf("Yes") + (2..18).map { "Yes, and don't ask again for folder number $it" } + "No"
        val text = bash("npm test", *options.toTypedArray())
        val a = shown(text)
        assertTrue(a.pair)
        val b = Screen(text).apply { after = "● Running" }
        b.answerShown("t1", null, a, yes = true, settleMs = 0)
        assertEquals(listOf(listOf("enter")), b.keys)
        val c = Screen(text).apply { after = "● Running" }
        c.answerShown("t1", null, a, yes = false, settleMs = 0)
        assertEquals(List(18) { "down" } + "enter", c.keys.single())
    }

    @Test fun `what was never read is not answered while there is a prompt to read`() = runBlocking<Unit> {
        val b = Screen(bash("npm test"))
        val agent = ApprovalSamples.agent("Run: ls")
        try { b.answerShown("t1", agent, Approvals.of(agent), yes = true, settleMs = 0); fail("answered unread") } catch (e: PromptChanged) { delay(1) }
        assertEquals(emptyList<List<String>>(), b.keys)
        val rows = row(agent)
        assertFalse(emptyMap<AgentRef, Approval>().withUnread(rows)[ref]!!.quick)
    }
}
