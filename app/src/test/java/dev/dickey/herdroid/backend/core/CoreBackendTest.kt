package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.backend.NotRunnable
import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.backend.RpcFailure
import kotlinx.serialization.json.jsonObject
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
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
import dev.dickey.herdroid.backend.ServerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoreBackendTest {
    private class Rig(val scope: TestScope, timing: CoreTiming = CoreTiming(startGraceMs = 0)) {
        val server = FakeCoreServer(scope.backgroundScope)
        val backend = CoreBackend("m1", server.opener, timing)
        val result = scope.backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        suspend fun start() { scope.runCurrent() }
    }

    @Test fun `connects over three connections and shows the snapshot`() = runTest {
        val r = Rig(this)
        r.server.add(Fixtures.blocked()); r.server.add(Fixtures.working()); r.server.seq = 10
        r.start()
        assertEquals(3, r.server.opens) // quick requests, events and the slow send are separate connections
        assertEquals(setOf("t1", "t2"), r.backend.agents.value.map { it.id }.toSet())
        assertEquals("0.4.0", r.backend.serverInfo.value!!.version)
        assertEquals(3, r.server.calls.count { it.first == "hello" })
        val hello = r.server.calls.first { it.first == "hello" }.second
        assertEquals(1, hello["generation"]!!.jsonPrimitive.content.toInt())
        assertEquals(false, hello["framed"]!!.jsonPrimitive.boolean)
    }

    @Test fun `a core that stops at logout gives the linger command`() = runTest {
        val r = Rig(this); r.server.keepsRunning = false; r.server.lingerUser = "tester"; r.start()
        val i = r.backend.serverInfo.value!!
        assertEquals(false, i.keepsRunningAfterLogout)
        assertEquals("sudo loginctl enable-linger -- tester", i.logoutFix)
    }

    @Test fun `no warning when lingering is on or unknown`() = runTest {
        val on = Rig(this); on.server.keepsRunning = true; on.server.lingerUser = "tester"; on.start()
        assertEquals(null, on.backend.serverInfo.value!!.logoutFix)
        val unknown = Rig(this); unknown.start()
        assertEquals(null, unknown.backend.serverInfo.value!!.keepsRunningAfterLogout)
        assertEquals(null, unknown.backend.serverInfo.value!!.logoutFix)
    }

    @Test fun `the linger user is quoted and a missing one falls back to the shell variable`() {
        assertEquals("sudo loginctl enable-linger -- 'a b'", ServerInfo("1", keepsRunningAfterLogout = false, lingerUser = "a b").logoutFix)
        assertEquals("sudo loginctl enable-linger -- \"\$USER\"", ServerInfo("1", keepsRunningAfterLogout = false).logoutFix)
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
        val r = Rig(this); r.server.refuseHello = "unsupported_generation"; r.start()
        assertTrue(r.result.await() is Unsupported)
    }

    @Test fun `a core that denies the handshake is unsupported, not retried`() = runTest {
        val r = Rig(this); r.server.refuseHello = "denied"; r.start()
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

    private fun keysSent(r: Rig) = r.server.calls.filter { it.first == "terminal.keys" }.map { c -> c.second["keys"]!!.jsonArray.map { it.jsonPrimitive.content } }

    @Test fun `a quick key goes to terminal keys spelled as it is saved`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        val d = async {
            r.backend.sendKeys("t1", listOf(QuickKeys.wire(QuickKey.Key("tab", QuickKeys.MOD_SHIFT))!!))
        }; runCurrent(); d.await()
        assertEquals(listOf(listOf("shift+tab")), keysSent(r))
    }

    @Test fun `approve on Claude's folder-trust screen walks the menu, deny presses Enter on No`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.blocked("t2")); r.start()
        val trust = javaClass.classLoader!!.getResource("screens/claude-trust.txt")!!.readText()
        r.server.screen = trust; r.server.afterKeys = "ready"
        val a = async { r.backend.approve("t2") }; runCurrent(); a.await()
        r.server.screen = trust
        val d = async { r.backend.deny("t2") }; runCurrent(); d.await()
        assertEquals(listOf(listOf("down", "enter"), listOf("enter")), keysSent(r))
    }

    @Test fun `a prompt that does not change after the keys is an error`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.blocked("t2")); r.start()
        r.server.screen = javaClass.classLoader!!.getResource("screens/claude-trust.txt")!!.readText()
        val a = async { runCatching { r.backend.approve("t2") } }; runCurrent()
        assertTrue(a.await().exceptionOrNull() is dev.dickey.herdroid.backend.PromptChanged)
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

    @Test fun `terminals of machines this core added are not listed as its own`() = runTest {
        val r = Rig(this)
        r.server.add(CoreJson.parseToJsonElement("""{"address":"rohan/t7","name":"far","state":"live","reported":true,"status":{"state":"idle"}}""") as JsonObject)
        r.server.add(Fixtures.working("t1"))
        r.start()
        assertEquals(listOf("t1"), r.backend.agents.value.map { it.id })
    }

    @Test fun `a send the core holds does not block polling, pings or the screen`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 1; r.start()
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>(); r.server.holdSend = hold
        val send = async { r.backend.sendText("t1", "hello") }; runCurrent()
        // 50 s pass: a ping is due (30 s) and the screen is read meanwhile
        repeat(3) { advanceTimeBy(15_000); r.server.heartbeat(); runCurrent() }
        advanceTimeBy(1_000); runCurrent()
        assertEquals("screen text", r.backend.readScreen("t1").text)
        assertTrue("run survived the slow send", r.result.isActive)
        assertTrue("the send is still waiting", send.isActive)
        hold.complete(Unit); runCurrent()
        assertEquals(SendResult.Sent, send.await())
        assertEquals(1, r.server.calls.count { it.first == "terminal.send" })
    }

    @Test fun `a send nobody answers times out as CallTimeout and leaves the link alone`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 1; r.start()
        r.server.holdSend = kotlinx.coroutines.CompletableDeferred()
        val send = async { runCatching { r.backend.sendText("t1", "hello") }.exceptionOrNull() }; runCurrent()
        repeat(4) { advanceTimeBy(15_000); r.server.heartbeat(); runCurrent() }
        assertTrue("still waiting at 60 s", send.isActive)
        advanceTimeBy(11_000); r.server.heartbeat(); runCurrent()
        val e = send.await()
        assertTrue("CallTimeout, got $e", e is dev.dickey.herdroid.backend.CallTimeout)
        assertTrue("the link is not torn down", r.result.isActive)
    }

    @Test fun `cancelling run closes every channel even though reads cannot be interrupted`() = runTest {
        val r = Rig(this); r.start()
        assertEquals(3, r.server.pipes.size)
        r.result.cancel(); runCurrent()
        assertTrue("all channels closed", r.server.pipes.all { it.closed })
    }

    @Test fun `silence closes the channels too`() = runTest {
        val r = Rig(this); r.server.seq = 1; r.start()
        advanceTimeBy(36_000); runCurrent()
        assertTrue(r.result.await() is LinkLost)
        assertTrue(r.server.pipes.all { it.closed })
    }

    @Test fun `not ready until the first snapshot is in, then ready`() = runTest {
        val r = Rig(this)
        assertEquals(false, r.backend.ready.value)
        r.start()
        assertEquals(true, r.backend.ready.value)
    }

    @Test fun `an event this client cannot read is skipped and the list is refetched`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 10; r.start()
        r.server.event("status", "t1", CoreJson.parseToJsonElement("""{"status":{"state":{"nested":1}}}""") as JsonObject)
        runCurrent()
        assertTrue("run survived", r.result.isActive)
        assertTrue("refetched", r.server.calls.any { it.first == "terminal.list" })
        assertEquals(listOf("t1"), r.backend.agents.value.map { it.id })
    }

    @Test fun `a skipped seq refetches the list`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.seq = 10; r.start()
        r.server.seq = 14 // events 11-13 were lost
        r.server.event("created", "t5", Fixtures.working("t5", "new"))
        runCurrent()
        assertTrue(r.server.calls.any { it.first == "terminal.list" })
    }

    @Test fun `one unreadable terminal in the snapshot does not cost the inbox`() = runTest {
        val r = Rig(this)
        r.server.add(Fixtures.working("t1"))
        r.server.add(CoreJson.parseToJsonElement("""{"address":7}""") as JsonObject)
        r.server.seq = 3; r.start()
        assertTrue(r.result.isActive)
        assertEquals(listOf("t1"), r.backend.agents.value.map { it.id })
    }

    @Test fun `the machines the core knows are published for the add screen`() = runTest {
        val r = Rig(this)
        r.server.machines += CoreJson.parseToJsonElement(
            """{"name":"localhost","id":"2d7dfe0721b29f21fbcf837a9d9ad80b","target":"tester@localhost","via":false,"temporary":false}""",
        ).jsonObject
        r.start()
        assertTrue("machine.list was asked", r.server.calls.any { it.first == "machine.list" })
        assertEquals(listOf(dev.dickey.herdroid.backend.CoreMachine("localhost", "tester@localhost")), r.backend.knownMachines.value)
    }

    @Test fun `a core without a machine list keeps no suggestions and stays up`() = runTest {
        val r = Rig(this)
        r.server.machineListError = "method_not_found"
        r.server.add(Fixtures.working("t1")); r.server.seq = 1; r.start()
        assertTrue("run survived", r.result.isActive)
        assertEquals(emptyList<dev.dickey.herdroid.backend.CoreMachine>(), r.backend.knownMachines.value)
    }

    private suspend fun TestScope.run(r: Rig, spec: StartSpec): Pair<String, JsonObject> {
        val d = async { r.backend.startAgent(spec) }; runCurrent()
        val id = d.await()
        return id to r.server.calls.last { it.first == "terminal.run" }.second
    }

    @Test fun `start a shell sends neither argv nor line, only the folder`() = runTest {
        val r = Rig(this); r.start()
        val (id, p) = run(r, StartSpec(StartWhat.Shell, cwd = "/home/me"))
        assertTrue(id.startsWith("t"))
        assertEquals(setOf("cwd", "labels"), p.keys) // labels: herdr.seen=0, the shared seen state
        assertEquals("/home/me", p["cwd"]!!.jsonPrimitive.content)
    }

    @Test fun `start a program sends argv as separate words, never a line`() = runTest {
        val r = Rig(this); r.start()
        val (_, p) = run(r, StartSpec(StartWhat.Program(listOf("claude", "--model", "a b; c")), name = "work"))
        assertEquals(listOf("claude", "--model", "a b; c"), p["argv"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(null, p["line"]); assertEquals("work", p["name"]!!.jsonPrimitive.content); assertEquals(null, p["cwd"])
    }

    @Test fun `a typed command goes as one line parameter and is not altered`() = runTest {
        val r = Rig(this); r.start()
        val hostile = "echo 'a'; rm -rf / # \$(id) \"q\"\nnext"
        val (_, p) = run(r, StartSpec(StartWhat.Line(hostile)))
        assertEquals(hostile, p["line"]!!.jsonPrimitive.content)
        assertEquals(null, p["argv"])
    }

    @Test fun `start a template sends its name and the task as argv`() = runTest {
        val r = Rig(this); r.start()
        val (_, p) = run(r, StartSpec(StartWhat.Template("reviewer", "Review src/x.rs")))
        assertEquals(listOf("reviewer", "Review src/x.rs"), p["argv"]!!.jsonArray.map { it.jsonPrimitive.content })
        val (_, p2) = run(r, StartSpec(StartWhat.Template("reviewer", "")))
        assertEquals(listOf("reviewer"), p2["argv"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `the new terminal appears in the agents once the core announces it`() = runTest {
        val r = Rig(this); r.server.seq = 5; r.start()
        val (id, _) = run(r, StartSpec(StartWhat.Shell))
        r.server.event("created", id, r.server.terminals[id]!!); runCurrent()
        assertEquals(AgentState.None, r.backend.agents.value.single { it.id == id }.state)
    }

    @Test fun `a refused start surfaces the core's kind`() = runTest {
        val r = Rig(this); r.server.runFailure = "name_taken"; r.start()
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Shell, name = "x")) }.exceptionOrNull() }; runCurrent()
        val e = d.await() as RpcFailure
        assertEquals("name_taken", e.kind)
    }

    @Test fun `templates come from templates list, broken ones left out`() = runTest {
        val r = Rig(this)
        r.server.templates += CoreJson.parseToJsonElement("""{"name":"reviewer","description":"Read-only review","command":"pi"}""") as JsonObject
        r.server.templates += CoreJson.parseToJsonElement("""{"name":"broken","description":"","command":"","error":"no command"}""") as JsonObject
        r.start()
        val d = async { r.backend.templates() }; runCurrent()
        assertEquals(listOf(dev.dickey.herdroid.backend.StartTemplate("reviewer", "Read-only review")), d.await())
    }

    @Test fun `rename stores the name as a label and the list shows it at once`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.plainShell("t3")); r.start()
        val d = async { r.backend.rename("t3", "Build box") }; runCurrent(); d.await()
        val p = r.server.calls.last { it.first == "terminal.label" }.second
        assertEquals("t3", p["terminal"]!!.jsonPrimitive.content)
        assertEquals("Build box", p["labels"]!!.jsonObject["herdroid.name"]!!.jsonPrimitive.content)
        assertEquals("Build box", r.backend.agents.value.single().name)
    }

    @Test fun `an empty name takes the label off again`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.plainShell("t3")); r.start()
        val a = async { r.backend.rename("t3", "Build box") }; runCurrent(); a.await()
        val b = async { r.backend.rename("t3", "") }; runCurrent(); b.await()
        assertEquals("zsh", r.backend.agents.value.single().name)
    }

    @Test fun `a labels event from another client changes the name`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.plainShell("t3")); r.server.seq = 5; r.start()
        r.server.event("labels", "t3", CoreJson.parseToJsonElement("""{"labels":{"herdroid.name":"Remote name"}}""") as JsonObject); runCurrent()
        assertEquals("Remote name", r.backend.agents.value.single().name)
    }

    @Test fun `remove sends terminal rm, and a live terminal refuses it`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.add(Fixtures.plainShell("t3")); r.start()
        val k = async { r.backend.kill("t3") }; runCurrent(); k.await()
        val rm = async { r.backend.remove("t3") }; runCurrent(); rm.await()
        assertEquals("t3", r.server.calls.last { it.first == "terminal.rm" }.second["terminal"]!!.jsonPrimitive.content)
        val live = async { runCatching { r.backend.remove("t1") }.exceptionOrNull() }; runCurrent()
        assertEquals("live", (live.await() as RpcFailure).kind)
    }

    @Test fun `setSeen writes the herdr seen label, and the list follows`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        val d = async { r.backend.setSeen("t1", 2) }; runCurrent(); d.await()
        val p = r.server.calls.last { it.first == "terminal.label" }.second
        assertEquals("t1", p["terminal"]!!.jsonPrimitive.content)
        assertEquals("2", p["labels"]!!.jsonObject["herdr.seen"]!!.jsonPrimitive.content)
        assertEquals(2L, r.backend.agents.value.single().seen)
    }

    @Test fun `setPinned writes herdr pinned 1, and an empty value to unpin`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        val a = async { r.backend.setPinned("t1", true) }; runCurrent(); a.await()
        assertEquals("1", r.server.calls.last { it.first == "terminal.label" }.second["labels"]!!.jsonObject["herdr.pinned"]!!.jsonPrimitive.content)
        assertTrue(r.backend.agents.value.single().pinned)
        val b = async { r.backend.setPinned("t1", false) }; runCurrent(); b.await()
        assertEquals("", r.server.calls.last { it.first == "terminal.label" }.second["labels"]!!.jsonObject["herdr.pinned"]!!.jsonPrimitive.content)
        assertTrue(!r.backend.agents.value.single().pinned)
    }

    @Test fun `setKeep sends terminal keep with the value, and the list follows the answer`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        assertTrue(r.backend.agents.value.single().keepSync); assertFalse(r.backend.agents.value.single().keep)
        val d = async { r.backend.setKeep("t1", true) }; runCurrent(); d.await()
        val p = r.server.calls.last { it.first == "terminal.keep" }.second
        assertEquals("t1", p["terminal"]!!.jsonPrimitive.content)
        assertTrue(p["keep"]!!.jsonPrimitive.boolean)
        assertTrue(r.backend.agents.value.single().keep)
        val e = async { r.backend.setKeep("t1", false) }; runCurrent(); e.await()
        assertFalse(r.backend.agents.value.single().keep)
    }

    @Test fun `a keep event from another client changes the value`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.start()
        r.server.event("keep", "t1", CoreJson.parseToJsonElement("""{"keep":true}""") as JsonObject); runCurrent()
        assertTrue(r.backend.agents.value.single().keep)
    }

    @Test fun `a keep refusal reaches the caller`() = runTest {
        val r = Rig(this); r.server.add(Fixtures.working("t1")); r.server.keepError = "unavailable"; r.start()
        val d = async { runCatching { r.backend.setKeep("t1", true) }.exceptionOrNull() }; runCurrent()
        assertEquals("unavailable", (d.await() as RpcFailure).kind)
        assertFalse(r.backend.agents.value.single().keep)
    }

    @Test fun `a terminal the app starts joins the shared seen state at turn 0`() = runTest {
        val r = Rig(this); r.start()
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Shell)) }; runCurrent(); d.await()
        val run = r.server.calls.last { it.first == "terminal.run" }.second
        assertEquals("0", run["labels"]!!.jsonObject["herdr.seen"]!!.jsonPrimitive.content)
    }

    @Test fun `a program on the login path starts through env with that path and its absolute executable`() = runTest {
        val r = Rig(this); r.start()
        val (_, p) = run(r, StartSpec(StartWhat.Program(listOf("pi")), path = "/home/me/.npm-global/bin:/usr/bin", exe = "/home/me/.npm-global/bin/pi"))
        assertEquals(listOf("env", "PATH=/home/me/.npm-global/bin:/usr/bin", "/home/me/.npm-global/bin/pi"), p["argv"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `a started program is titled after itself, not after the shell a shebang shim runs as`() = runTest {
        val r = Rig(this); r.start()
        val (_, p) = run(r, StartSpec(StartWhat.Program(listOf("pi")), exe = "/home/me/.local/bin/pi"))
        assertEquals("pi", p["labels"]!!.jsonObject["herdroid.name"]!!.jsonPrimitive.content)
        val (_, q) = run(r, StartSpec(StartWhat.Program(listOf("pi")), name = "work"))
        assertEquals(null, q["labels"]!!.jsonObject["herdroid.name"])
    }

    @Test fun `without a probed path the argv is sent as before`() = runTest {
        val r = Rig(this); r.start()
        val (_, p) = run(r, StartSpec(StartWhat.Program(listOf("pi", "--x"))))
        assertEquals(listOf("pi", "--x"), p["argv"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `a program that dies at once is reported with its exit code and first output lines`() = runTest {
        val r = Rig(this, CoreTiming()); r.server.runExitCode = 127; r.server.screen = "\n  env: node: No such file or directory\nsecond\nthird\nfourth"; r.start()
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("pi")))) }.exceptionOrNull() }; runCurrent()
        val e = d.await() as NotRunnable
        assertEquals(127, e.code); assertEquals("pi", e.program)
        assertEquals("env: node: No such file or directory", e.output.lines().first())
        assertTrue(e.output, !e.output.contains("fourth"))
    }

    @Test fun `exit 127 names the program and the absolute path that was tried`() = runTest {
        val r = Rig(this, CoreTiming()); r.server.runExitCode = 127; r.server.screen = "env: 'hermes': No such file or directory"; r.start()
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("hermes")), path = "/a:/b", exe = "/home/me/bin/hermes")) }.exceptionOrNull() }; runCurrent()
        val e = d.await() as NotRunnable
        assertEquals("/home/me/bin/hermes", e.tried)
        assertTrue(NewSessionForm.describe(e, "Laptop").startsWith("Couldn't start hermes on Laptop: it, or the program it runs with, wasn't found (tried /home/me/bin/hermes)."))
    }

    @Test fun `exit 1 stays a plain start failure`() = runTest {
        val r = Rig(this, CoreTiming()); r.server.runExitCode = 1; r.server.screen = "boom"; r.start()
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("pi")))) }.exceptionOrNull() }; runCurrent()
        assertEquals("start_failed", (d.await() as RpcFailure).kind)
    }

    @Test fun `a quick clean exit is not an error`() = runTest {
        val r = Rig(this, CoreTiming()); r.server.runExitCode = 0; r.start()
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("true")))) }; runCurrent()
        assertTrue(d.await().startsWith("t"))
    }

    @Test fun `coreIdentity reads the pid and the uptime from the status`() = runTest {
        val r = Rig(this); r.start()
        r.server.pid = 4242; r.server.uptimeMs = 77_000
        assertEquals(dev.dickey.herdroid.backend.CoreIdentity(4242L, 77_000L), r.backend.coreIdentity())
    }

    @Test fun `a restart the core answers is Accepted`() = runTest {
        val r = Rig(this); r.start()
        assertEquals(dev.dickey.herdroid.backend.CoreRestart.Accepted, r.backend.restartCore())
        assertEquals(1, r.server.calls.count { it.first == "server.restart" })
        assertEquals("the fake's new core has a new pid and no uptime", 1001L, r.server.pid)
        assertEquals(0L, r.server.uptimeMs)
    }

    @Test fun `a restart whose answer is lost with the core going away is still Accepted`() = runTest {
        val r = Rig(this); r.server.restartEnds = true; r.start()
        assertEquals(dev.dickey.herdroid.backend.CoreRestart.Accepted, r.backend.restartCore())
        assertTrue("the run ends with the core", r.result.await() is LinkLost)
    }

    @Test fun `a refused restart carries the core's message`() = runTest {
        val r = Rig(this); r.server.restartRefused = "busy"; r.start()
        assertEquals("restart refused: busy", (r.backend.restartCore() as dev.dickey.herdroid.backend.CoreRestart.Refused).message)
    }

    @Test fun `a restart with no answer is NoAnswer, not a failure`() = runTest {
        val r = Rig(this); r.server.holdRestart = kotlinx.coroutines.CompletableDeferred(); r.start()
        val d = async { r.backend.restartCore(timeoutMs = 1_000) }
        advanceTimeBy(1_001); runCurrent()
        assertEquals(dev.dickey.herdroid.backend.CoreRestart.NoAnswer, d.await())
    }
}
