package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.NextWaiting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NextWaitingTest {
    private fun row(id: String, state: AgentState, kind: BlockedKind? = null, since: Long = 1000, live: Boolean = true) =
        AgentRow(Agent("m", id, id, state = state, kind = kind, sinceMs = since, live = live), "Laptop")

    @Test fun `picks the longest-waiting blocked agent, skipping the one just answered`() {
        val rows = listOf(row("a", AgentState.Blocked, BlockedKind.Permission, 500), row("b", AgentState.Blocked, BlockedKind.Question, 900), row("c", AgentState.Blocked, BlockedKind.Permission, 100))
        assertEquals("c", NextWaiting.pick(rows, AgentRef("m", "x"))?.agent?.id)
        assertEquals("a", NextWaiting.pick(rows, AgentRef("m", "c"))?.agent?.id)
    }

    @Test fun `blocked comes before an error, and finished or idle agents never count`() {
        val rows = listOf(row("e", AgentState.Error, since = 1), row("w", AgentState.Working), row("d", AgentState.Done), row("g", AgentState.Blocked, BlockedKind.Question, 9, live = false), row("b", AgentState.Blocked, BlockedKind.Question, 50))
        assertEquals("b", NextWaiting.pick(rows, AgentRef("m", "x"))?.agent?.id)
        assertEquals("e", NextWaiting.pick(rows, AgentRef("m", "b"))?.agent?.id)
        assertNull(NextWaiting.pick(rows.filter { it.agent.id in setOf("w", "d", "g") }, AgentRef("m", "x")))
    }

    @Test fun `the pill names the next agent and its reason, then goes after four seconds`() = runTest {
        val rows = listOf(row("infra", AgentState.Blocked, BlockedKind.Question), row("api", AgentState.Blocked, BlockedKind.Permission))
        val s = NextWaitingState(this, { rows })
        s.after(AgentRef("m", "api"))
        assertEquals("Next: infra · has a question", (s.offer as NextOffer.Next).text)
        advanceTimeBy(3_900); assertTrue(s.offer is NextOffer.Next)
        advanceTimeBy(200); testScheduler.runCurrent()
        assertNull(s.offer)
    }

    @Test fun `all clear when nothing else needs you, and a newer answer replaces the older pill`() = runTest {
        var rows = listOf(row("a", AgentState.Blocked, BlockedKind.Permission), row("b", AgentState.Blocked, BlockedKind.Permission))
        val s = NextWaitingState(this, { rows })
        s.after(AgentRef("m", "a"))
        assertEquals(AgentRef("m", "b"), (s.offer as NextOffer.Next).ref)
        advanceTimeBy(3_000)
        rows = listOf(row("a", AgentState.Working))
        s.after(AgentRef("m", "b"))
        assertTrue(s.offer is NextOffer.AllClear)
        advanceTimeBy(3_500); assertTrue("the first pill's timer must not clear the new one", s.offer is NextOffer.AllClear)
        assertTrue(s.takeHaptic(s.offer!!)); assertTrue(!s.takeHaptic(s.offer!!))
        advanceTimeBy(1_000); testScheduler.runCurrent(); assertNull(s.offer)
    }

    private fun src(path: String) = java.io.File("src/main/java/dev/dickey/herdroid/$path").takeIf { it.exists() } ?: java.io.File("app/src/main/java/dev/dickey/herdroid/$path")

    @Test fun `sending a message never raises the pill and All clear never navigates (issue 71)`() {
        // Send paths: the reply state of the agent screen, the terminal and the list sheet must not call next.after.
        for (f in listOf("ui/agent/AgentRoute.kt", "ui/terminal/TerminalRoute.kt", "ui/shell/HerdroidRoot.kt")) {
            val afterSend = Regex("""afterSend\s*=\s*\{[^}]*\}|ListReplySheet\([^\n]*""").findAll(src(f).readText()).map { it.value }.toList()
            assertTrue("$f: send must not call next.after: $afterSend", afterSend.none { it.contains("next.after") })
        }
        // The pill has no navigation hook at all.
        val params = Class.forName("dev.dickey.herdroid.ui.agent.NextWaitingStateKt").methods.filter { it.name == "NextPill" }.flatMap { it.parameters.map { p -> p.name } }
        assertTrue(params.none { it.contains("AllClear", ignoreCase = true) })
        assertTrue(!src("ui/agent/NextWaitingState.kt").readText().contains("onAllClear()"))
    }
}
