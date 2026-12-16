package dev.dickey.herdroid.ui.agent

import dev.dickey.herdroid.backend.AgentRef
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DelayedEndTest {
    private val ref = AgentRef("m", "t1")

    private class Rig(scope: kotlinx.coroutines.CoroutineScope, result: ActionResult) {
        val log = mutableListOf<String>()
        val end = DelayedEnd(scope, { log += "hide" }, { log += "restore" }, { log += "send"; result }, { _, why -> log += "fail:$why" }, { log += "ended" })
    }

    @Test fun `the row hides at once and the end is sent only after the delay`() = runTest {
        val r = Rig(this, ActionResult(true))
        r.end.start(ref)
        assertEquals(listOf("hide"), r.log)
        advanceTimeBy(3_900); assertEquals(listOf("hide"), r.log)
        advanceTimeBy(200); testScheduler.runCurrent()
        assertEquals(listOf("hide", "send", "ended"), r.log)
    }

    @Test fun `undo inside the window cancels the request and brings the row back`() = runTest {
        val r = Rig(this, ActionResult(true))
        r.end.start(ref)
        advanceTimeBy(2_000)
        assertTrue(r.end.undo(ref))
        advanceTimeBy(10_000); testScheduler.runCurrent()
        assertEquals(listOf("hide", "restore"), r.log)
        assertFalse(r.end.isPending(ref))
    }

    @Test fun `a refusal brings the row back with the reason`() = runTest {
        val r = Rig(this, ActionResult(false, "denied"))
        r.end.start(ref)
        advanceTimeBy(4_100); testScheduler.runCurrent()
        assertEquals(listOf("hide", "send", "restore", "fail:denied"), r.log)
    }

    @Test fun `undo after the end was sent does nothing`() = runTest {
        val r = Rig(this, ActionResult(true))
        r.end.start(ref)
        advanceTimeBy(4_100); testScheduler.runCurrent()
        assertFalse(r.end.undo(ref))
    }
}
