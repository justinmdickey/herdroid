package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.testing.FakeCoreServer
import dev.dickey.herdroid.testing.Fixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoreBackendTest {
    private class Rig(val scope: TestScope) {
        val server = FakeCoreServer(scope.backgroundScope)
        val backend = CoreBackend("m1", server.opener)
        val result = scope.backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        suspend fun start() { scope.runCurrent() }
    }

    @Test fun `connects over two connections and shows the snapshot`() = runTest {
        val r = Rig(this)
        r.server.add(Fixtures.blocked()); r.server.add(Fixtures.working()); r.server.seq = 10
        r.start()
        assertEquals(2, r.server.opens) // requests and events are separate connections
        assertEquals(setOf("t1", "t2"), r.backend.agents.value.map { it.id }.toSet())
        assertEquals("0.4.0", r.backend.serverInfo.value!!.version)
        assertEquals(2, r.server.calls.count { it.first == "hello" })
        val hello = r.server.calls.first { it.first == "hello" }.second
        assertEquals(1, hello["generation"]!!.jsonPrimitive.content.toInt())
        assertEquals(false, hello["framed"]!!.jsonPrimitive.boolean)
    }

    @Test fun `events update the agents`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 10; r.start()
        r.server.event("status", "t1", Fixtures.statusData("blocked", "permission", "Allow?"))
        runCurrent()
        val a = r.backend.agents.value.single()
        assertEquals(AgentState.Blocked, a.state); assertEquals("Allow?", a.message)
        r.server.event("created", "t5", Fixtures.working("t5", "new"))
        runCurrent()
        assertEquals(2, r.backend.agents.value.size)
    }

    @Test fun `missed replaces the list and drops older queued events`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 10; r.start()
        r.server.missed(50, listOf(Fixtures.blocked("t2"), Fixtures.working("t9", "fresh")))
        runCurrent()
        assertEquals(setOf("t2", "t9"), r.backend.agents.value.map { it.id }.toSet()) // t1 is gone: resynced from the snapshot
        // an event from before the snapshot (seq 40) must not be applied, one after it (51) must
        r.server.event("removed", "t2", JsonObject(emptyMap()), atSeq = 40); runCurrent()
        assertEquals(2, r.backend.agents.value.size)
        r.server.event("removed", "t2", JsonObject(emptyMap()), atSeq = 51); runCurrent()
        assertEquals(listOf("t9"), r.backend.agents.value.map { it.id })
    }

    @Test fun `heartbeats keep it alive and silence kills it`() = runTest {
        val r = Rig(this); r.server.seq = 1; r.start()
        repeat(8) { advanceTimeBy(15_000); r.server.heartbeat(); runCurrent() } // two minutes of heartbeats
        assertTrue("still running", r.result.isActive)
        advanceTimeBy(34_000); runCurrent()
        assertTrue("not yet", r.result.isActive)
        advanceTimeBy(2_000); runCurrent()
        val e = r.result.await()
        assertTrue("LinkLost, got $e", e is LinkLost)
    }

    @Test fun `a dropped connection ends run with LinkLost`() = runTest {
        val r = Rig(this); r.start()
        r.server.dropAll(); runCurrent()
        assertTrue(r.result.await() is LinkLost)
    }

    @Test fun `an unsupported protocol generation is refused`() = runTest {
        val r = Rig(this); r.server.generation = 2; r.start()
        assertTrue(r.result.await() is Unsupported)
    }

    @Test fun `latency is measured by the periodic status call`() = runTest {
        val r = Rig(this); r.start()
        assertTrue(r.backend.latencyMs.value != null)
    }

    @Test fun `send into a blocked agent is refused until forced`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.blocked("t2")); r.start()
        val first = async { r.backend.sendText("t2", "hello") }; runCurrent()
        assertTrue(first.await() is SendResult.Refused)
        val forced = async { r.backend.sendText("t2", "hello", force = true) }; runCurrent()
        assertEquals(SendResult.Sent, forced.await())
        val sends = r.server.calls.filter { it.first == "terminal.send" }
        assertEquals(null, sends[0].second["force"]); assertEquals(true, sends[1].second["force"]!!.jsonPrimitive.boolean)
    }

    @Test fun `keys interrupt kill and run go to the request connection`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        val d = async {
            r.backend.sendKeys("t1", listOf("1")); r.backend.interrupt("t1"); r.backend.readScreen("t1")
            r.backend.kill("t1")
        }
        runCurrent(); d.await()
        val keys = r.server.calls.first { it.first == "terminal.keys" }.second
        assertEquals(listOf("1"), keys["keys"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("terminal.read", r.server.calls.first { it.first == "terminal.read" }.first)
        assertTrue(r.server.calls.any { it.first == "terminal.interrupt" } && r.server.calls.any { it.first == "terminal.kill" })
        val ok = async { r.backend.readScreen("t1") }; runCurrent()
        assertEquals("screen text", ok.await().text)
    }

    @Test fun `ids of remote machines are passed through untouched`() = runTest {
        val r = Rig(this)
        r.server.add(CoreJson.parseToJsonElement("""{"address":"rohan/t7","name":"far","state":"live","reported":true,"status":{"state":"idle"}}""") as JsonObject)
        r.start()
        assertEquals("rohan/t7", r.backend.agents.value.single().id)
    }
}
