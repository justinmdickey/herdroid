package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.testing.FakePane
import dev.dickey.herdroid.testing.FakeTuiServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TuiBackendTest {
    private class Rig(val scope: TestScope, val timing: TuiTiming = TuiTiming(callTimeoutMs = 5_000, pingEveryMs = 30_000)) {
        val server = FakeTuiServer(scope.backgroundScope)
        val backend = TuiBackend("m1", server.opener, timing, nowMs = { scope.testScheduler.currentTime })
        val job = scope.backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        fun pane(p: FakePane) { server.panes[p.id] = p }
    }

    private class Opened { var cmd = ""; val opener = dev.dickey.herdroid.backend.PtyOpener { c, _, _ -> cmd = c; dev.dickey.herdroid.testing.MemoryByteLink().client } }

    @Test fun `control attach uses agent attach for an agent and terminal attach by id for a plain shell`() = runTest {
        val o = Opened()
        val server = FakeTuiServer(backgroundScope)
        server.panes["w1:p1"] = FakePane("w1:p1", agent = "claude")
        server.panes["w2:p1"] = FakePane("w2:p1", agent = null, status = "unknown", workspace = "w2")
        val backend = TuiBackend("m1", server.opener, TuiTiming(callTimeoutMs = 5_000, pingEveryMs = 30_000), ptyOpener = o.opener)
        backend.attach("w1:p1", 80, 24, control = true).close()
        assertTrue(o.cmd, o.cmd.contains("herdr agent attach w1:p1 --takeover"))
        backend.attach("w2:p1", 80, 24, control = true).close()
        assertTrue(o.cmd, o.cmd.contains("herdr terminal attach term_w2_p1 --takeover"))
    }

    private fun Rig.settle(ms: Long = 1_000) { scope.advanceTimeBy(ms); scope.runCurrent() }

    @Test fun `snapshot becomes agents with mapped state, names and no early empty list`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "working", title = "Refactor auth"))
        r.pane(FakePane("w1:p2", "done", name = "docs"))
        r.pane(FakePane("w1:p3", "unknown", agent = null))
        // Before the first reply nothing is published: no empty list, no server info.
        runCurrent()
        assertNull(r.backend.serverInfo.value); assertTrue(r.backend.agents.value.isEmpty())
        r.settle()
        val a = r.backend.agents.value.associateBy { it.id }
        assertEquals(AgentState.Working, a["w1:p1"]!!.state); assertEquals("Refactor auth", a["w1:p1"]!!.task)
        assertEquals("herdroid", a["w1:p1"]!!.name) // workspace label when the pane has no name
        assertEquals("docs", a["w1:p2"]!!.name); assertEquals(AgentState.Done, a["w1:p2"]!!.state)
        assertEquals(AgentState.None, a["w1:p3"]!!.state)
        assertEquals("0.9.5", r.backend.serverInfo.value!!.version)
    }

    @Test fun `a status event re-reads the snapshot`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working")); r.settle()
        r.server.panes["w1:p1"]!!.apply { status = "idle"; seq = 2 }
        r.server.emit("pane_agent_status_changed", buildJsonObject { put("pane_id", "w1:p1"); put("agent_status", "idle") })
        r.settle()
        assertEquals(AgentState.Idle, r.backend.agents.value.single().state)
        assertNotNull(r.backend.agents.value.single().sinceMs) // seen change: stamped
    }

    @Test fun `events_lost resubscribes and resyncs from the snapshot`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working")); r.settle()
        assertEquals(1, r.server.subscribes)
        // An event was missed: the state changed with nothing pushed, then the server reports events_lost.
        r.server.panes["w1:p1"]!!.apply { status = "done"; seq = 2 }
        r.server.loseEvents()
        r.settle()
        assertEquals(2, r.server.subscribes)
        assertEquals(AgentState.Done, r.backend.agents.value.single().state)
        assertTrue(r.job.isActive) // not a link failure
    }

    @Test fun `a subscribe refused because a pane just closed resubscribes, it does not end the backend`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working")); r.settle()
        r.server.subscribeRefused("pane_not_found", "pane w1:p9 not found") // seen on a real Herdr right after a workspace was created and closed
        r.settle()
        assertEquals(2, r.server.subscribes)
        assertTrue(r.job.isActive)
    }

    @Test fun `a new pane resubscribes so its status changes are heard`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "idle")); r.settle()
        r.pane(FakePane("w1:p2", "working"))
        r.server.emit("pane_created")
        r.settle()
        assertEquals(2, r.server.subscribes)
        val last = r.server.sent("events.subscribe").last()["subscriptions"]!!.jsonArray.map { it.toString() }
        assertTrue(last.any { it.contains("w1:p2") && it.contains("pane.agent_status_changed") })
        assertEquals(2, r.backend.agents.value.size)
    }

    @Test fun `yes-no prompt is a permission and approve sends y`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = "Edit file?\nOverwrite config.toml (y/n)", afterKeys = "done"))
        r.settle()
        val a = r.backend.agents.value.single()
        assertEquals(AgentState.Blocked, a.state); assertEquals(BlockedKind.Permission, a.kind); assertTrue(a.message.contains("Overwrite"))
        r.backend.approve("w1:p1"); r.server.panes["w1:p1"]!!.screen = "Edit file?\nOverwrite config.toml (y/n)"; r.backend.deny("w1:p1")
        val keys = r.server.sent("pane.send_keys").map { it["keys"]!!.jsonArray.single().jsonPrimitive.content }
        assertEquals(listOf("y", "n"), keys)
    }

    @Test fun `numbered prompt approves with 1 and denies with esc`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = "Do you want to proceed?\n  1. Yes\n  2. Yes, and don't ask again\n  3. No\n", afterKeys = "done"))
        r.settle()
        assertEquals(BlockedKind.Permission, r.backend.agents.value.single().kind)
        r.backend.approve("w1:p1"); r.server.panes["w1:p1"]!!.screen = "Do you want to proceed?\n  1. Yes\n  2. Yes, and don't ask again\n  3. No\n"; r.backend.deny("w1:p1")
        assertEquals(listOf("1", "esc"), r.server.sent("pane.send_keys").map { it["keys"]!!.jsonArray.single().jsonPrimitive.content })
    }

    private fun fixture(n: String) = javaClass.classLoader!!.getResource("screens/$n.txt")!!.readText()
    private fun sentKeys(r: Rig) = r.server.sent("pane.send_keys").map { it["keys"]!!.jsonArray.map { k -> k.jsonPrimitive.content } }

    @Test fun `a quick key goes to pane send keys spelled as it is saved`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "working"))
        r.settle()
        r.backend.sendKeys("w1:p1", listOf(QuickKeys.wire(QuickKey.Key("tab", QuickKeys.MOD_SHIFT))!!))
        assertEquals(listOf(listOf("shift+tab")), sentKeys(r))
    }

    @Test fun `Claude's folder-trust screen is a permission and is answered by walking the menu`() = runTest {
        val r = Rig(this)
        val trust = fixture("claude-trust")
        r.pane(FakePane("w1:p1", "blocked", screen = trust, afterKeys = "done"))
        r.settle()
        assertEquals(BlockedKind.Permission, r.backend.agents.value.single().kind)
        r.backend.approve("w1:p1")                       // cursor is on "No, exit": one down, Enter
        r.server.panes["w1:p1"]!!.screen = trust
        r.backend.deny("w1:p1")                          // already on "No, exit": Enter alone
        assertEquals(listOf(listOf("down", "enter"), listOf("enter")), sentKeys(r))
    }

    @Test fun `a menu with a cursor is walked from where the cursor is`() = runTest {
        val r = Rig(this)
        val menu = fixture("claude-permission-menu")      // cursor on option 2 of 3
        r.pane(FakePane("w1:p1", "blocked", screen = menu, afterKeys = "done"))
        r.settle()
        r.backend.approve("w1:p1")
        r.server.panes["w1:p1"]!!.screen = menu
        r.backend.deny("w1:p1")
        assertEquals(listOf(listOf("up", "enter"), listOf("down", "enter")), sentKeys(r))
    }

    @Test fun `a prompt that ignores the answer is an error, not a silent nothing`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = fixture("claude-trust")))   // the screen never changes
        r.settle()
        try { r.backend.approve("w1:p1"); fail("expected PromptChanged") } catch (e: dev.dickey.herdroid.backend.PromptChanged) { }
    }

    @Test fun `approve and deny send nothing when the screen no longer shows a prompt`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = "Edit file?\nOverwrite config.toml (y/n)"))
        r.settle()
        // the prompt was answered at the keyboard and the pane now shows free-form text, though the cached shape still says yes/no
        r.server.panes["w1:p1"]!!.screen = "What should the migration be called"
        for (act in listOf<suspend () -> Unit>({ r.backend.approve("w1:p1") }, { r.backend.deny("w1:p1") })) {
            try { act(); fail("expected PromptChanged") } catch (e: dev.dickey.herdroid.backend.PromptChanged) { }
        }
        assertTrue(r.server.sent("pane.send_keys").isEmpty())
    }

    @Test fun `a numbered menu that is not a permission question is a question, not an approve`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = "Which branch should I use?\n  1. main\n  2. develop\n  3. release\n"))
        r.settle()
        assertEquals(BlockedKind.Question, r.backend.agents.value.single().kind)
        try { r.backend.approve("w1:p1"); fail("expected PromptChanged") } catch (e: dev.dickey.herdroid.backend.PromptChanged) { }
        assertTrue(r.server.sent("pane.send_keys").isEmpty())
    }

    @Test fun `an unrecognised blocked screen is a generic needs-you with no approve`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "blocked", screen = "What should the migration be called"))
        r.settle()
        val a = r.backend.agents.value.single()
        assertEquals(BlockedKind.Other, a.kind); assertEquals("", a.message)
    }

    @Test fun `the detection rule refines what a blocked agent asks, the screen decides when no rule matches`() = runTest {
        val r = Rig(this)
        // Empty screens read as Free; the server's matched rule (agent.explain) says what each pane really asks.
        r.pane(FakePane("w1:p1", "blocked", screen = "", rule = "bash_permission_prompt"))
        r.pane(FakePane("w1:p2", "blocked", screen = "", rule = "question_dialog"))
        r.pane(FakePane("w1:p3", "blocked", screen = "", rule = "credential_prompt"))
        r.pane(FakePane("w1:p4", "blocked", screen = "", rule = "osc_title_blocked"))   // a rule that says nothing about the ask
        r.pane(FakePane("w1:p5", "blocked", screen = "Overwrite config.toml (y/n)"))   // no rule: the screen decides
        r.settle()
        val a = r.backend.agents.value.associateBy { it.id }
        assertEquals(BlockedKind.Permission, a["w1:p1"]!!.kind)
        assertEquals(BlockedKind.Question, a["w1:p2"]!!.kind)
        assertEquals(BlockedKind.Auth, a["w1:p3"]!!.kind)
        assertEquals(BlockedKind.Other, a["w1:p4"]!!.kind)
        assertEquals(BlockedKind.Permission, a["w1:p5"]!!.kind)
    }

    @Test fun `the rule ids of the bundled manifests map to what they ask`() {
        assertEquals(BlockedKind.Permission, TuiAgents.ruleKind("permission_prompt"))
        assertEquals(BlockedKind.Permission, TuiAgents.ruleKind("bash_permission_prompt"))
        assertEquals(BlockedKind.Permission, TuiAgents.ruleKind("folder_trust_dialog"))
        assertEquals(BlockedKind.Permission, TuiAgents.ruleKind("write_file_approval"))
        assertEquals(BlockedKind.Question, TuiAgents.ruleKind("mcp_elicitation_prompt"))
        assertEquals(BlockedKind.Question, TuiAgents.ruleKind("model_picker_menu"))
        assertEquals(BlockedKind.Auth, TuiAgents.ruleKind("credential_prompt"))
        assertNull(TuiAgents.ruleKind("osc_title_blocked"))
        assertNull(TuiAgents.ruleKind("live_prompt_box"))
        assertNull(TuiAgents.ruleKind(null))
    }

    @Test fun `send types the text then Enter, the blocked-agent guard is the callers`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "blocked", screen = "name?")); r.pane(FakePane("w1:p2", "idle")); r.settle()
        assertEquals(SendResult.Sent, r.backend.sendText("w1:p1", "hello", force = true))
        assertEquals(SendResult.Sent, r.backend.sendText("w1:p2", "go"))
        val sent = r.server.sent("pane.send_input")
        assertEquals("hello", sent[0]["text"]!!.jsonPrimitive.content)
        assertEquals("enter", sent[0]["keys"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(2, sent.size)
    }

    @Test fun `ready flips only after the first snapshot, so a reconnect never blanks the inbox`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working"))
        assertFalse(r.backend.ready.value)
        r.settle()
        assertTrue(r.backend.ready.value)
    }

    @Test fun `read, interrupt, kill and start use the pane calls`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "idle", screen = "hello screen")); r.settle()
        assertEquals("hello screen", r.backend.readScreen("w1:p1").text)
        r.backend.interrupt("w1:p1")
        assertEquals("a pane that reports a status is stopped with Esc, like herdr-core's terminal.interrupt", "esc", r.server.sent("pane.send_keys").single()["keys"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("w2:p1", r.backend.startAgent(StartSpec(StartWhat.Line("claude"), cwd = "/work")))
        r.backend.kill("w1:p1")
        assertEquals("w1:p1", r.server.sent("pane.close").single()["pane_id"]!!.jsonPrimitive.content)
    }

    @Test fun `a plain shell pane is interrupted with ctrl+c`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "unknown", agent = null)); r.settle()
        r.backend.interrupt("w1:p1")
        assertEquals("ctrl+c", r.server.sent("pane.send_keys").single()["keys"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test fun `cancelling the backend closes every channel it opened`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "idle")); r.settle()
        assertTrue(r.server.opened.any { !it.closed }) // the event stream is held open, blocked in a read
        r.job.cancelAndJoin()
        runCurrent()
        assertTrue("open channels: ${r.server.opened.count { !it.closed }}", r.server.opened.all { it.closed })
    }

    @Test fun `one slow call is a timeout, not a lost link`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "idle", screen = "x")); r.settle()
        r.server.methodDelay["pane.read"] = 60_000
        val read = async { runCatching { r.backend.readScreen("w1:p1") }.exceptionOrNull() }
        advanceTimeBy(6_000); runCurrent()
        val e = read.await()
        assertTrue("got $e", e is CallTimeout)
        assertTrue(r.job.isActive)
        r.server.methodDelay.clear()
        assertEquals("x", r.backend.readScreen("w1:p1").text) // the link still works
    }

    @Test fun `two missed pings in a row end the connection`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "idle")); r.settle()
        r.server.methodDelay["ping"] = 120_000
        advanceTimeBy(200_000); runCurrent()
        assertTrue(r.job.await() is LinkLost)
    }

    @Test fun `unreadable payloads keep the last list instead of throwing`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "working"))
        r.pane(FakePane("w1:p2", "idle", raw = buildJsonObject { put("pane_id", 5); put("agent_status", JsonPrimitive(true)) }))
        r.settle()
        assertEquals(listOf("w1:p1"), r.backend.agents.value.map { it.id }) // the odd entry is skipped
        r.server.snapshotOverride = JsonPrimitive("garbage")
        r.server.emit("pane_updated")
        r.settle()
        assertEquals(listOf("w1:p1"), r.backend.agents.value.map { it.id }) // kept
        assertTrue(r.job.isActive)
    }

    @Test fun `a server that refuses the handshake is unsupported, not retried`() = runTest {
        val r = Rig(this); r.server.failing["session.snapshot"] = "unknown_method"
        r.settle()
        val e = r.job.await()
        assertTrue("got $e", e is Unsupported)
    }

    @Test fun `a plain shell pane shows up as a terminal with no status, named by its label then its workspace`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "working", name = "docs"))
        r.pane(FakePane("w1:p2", "unknown", agent = null, terminalTitle = "user@box: ~/src"))
        r.pane(FakePane("w1:p3", "unknown", agent = null, label = "build box", terminalTitle = "make"))
        r.settle()
        val a = r.backend.agents.value.associateBy { it.id }
        assertEquals(3, a.size) // the agent pane is not listed twice
        assertEquals(AgentState.None, a["w1:p2"]!!.state)
        assertEquals("herdroid", a["w1:p2"]!!.name); assertEquals("user@box: ~/src", a["w1:p2"]!!.task)
        assertEquals("build box", a["w1:p3"]!!.name)
        assertEquals("/work/w1:p3", a["w1:p3"]!!.cwd)
        assertTrue(a["w1:p3"]!!.live)
    }

    @Test fun `start a shell makes a workspace and types nothing`() = runTest {
        val r = Rig(this); r.settle()
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Shell, cwd = "/home/me")) }; r.settle(); val id = d.await()
        assertEquals("w2:p1", id)
        val ws = r.server.sent("workspace.create").single()
        assertEquals("/home/me", ws["cwd"]!!.jsonPrimitive.content); assertEquals("false", ws["focus"]!!.jsonPrimitive.content)
        assertTrue(r.server.sent("pane.send_input").isEmpty() && r.server.sent("agent.start").isEmpty())
    }

    @Test fun `a typed command is typed into the new pane exactly as written`() = runTest {
        val r = Rig(this); r.settle()
        val hostile = "echo 'a'; rm -rf / # \$(id) \"q\""
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Line(hostile))) }; r.settle(); d.await()
        val input = r.server.sent("pane.send_input").single()
        assertEquals(hostile, input["text"]!!.jsonPrimitive.content)
        assertEquals("w2:p1", input["pane_id"]!!.jsonPrimitive.content)
        assertEquals("enter", input["keys"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test fun `a supported agent starts through agent start with args as a list`() = runTest {
        val r = Rig(this); r.settle()
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("claude", "--model", "a b; c")), cwd = "/work")) }; r.settle(); d.await()
        val a = r.server.sent("agent.start").single()
        assertEquals("claude", a["kind"]!!.jsonPrimitive.content)
        assertEquals("w2:p1", a["pane_id"]!!.jsonPrimitive.content)
        assertEquals(listOf("--model", "a b; c"), a["args"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue("name fits the TUI's rule: ${a["name"]}", Regex("[a-z][a-z0-9_-]{0,31}").matches(a["name"]!!.jsonPrimitive.content))
        assertTrue(r.server.sent("pane.send_input").isEmpty())
    }

    @Test fun `an agent started through agent start gets the login PATH exported into its pane first`() = runTest {
        val r = Rig(this); r.settle()
        val path = "/home/me/.npm-global/bin:/usr/bin"
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("pi")), cwd = "/work", path = path)) }; r.settle(); d.await()
        val typed = r.server.sent("pane.send_input").single()
        assertEquals("export PATH='$path'", typed["text"]!!.jsonPrimitive.content)
        assertEquals("the same pane the agent is then started in", r.server.sent("agent.start").single()["pane_id"]!!.jsonPrimitive.content, typed["pane_id"]!!.jsonPrimitive.content)
        val order = r.server.calls.map { it.first }.filter { it == "pane.send_input" || it == "agent.start" }
        assertEquals(listOf("pane.send_input", "agent.start"), order)
    }

    @Test fun `a program the TUI does not know is typed with each word quoted`() = runTest {
        val r = Rig(this); r.settle()
        val d = async { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("htop", "--user", "it's; me")))) }; r.settle(); d.await()
        assertEquals("htop --user 'it'\"'\"'s; me'", r.server.sent("pane.send_input").single()["text"]!!.jsonPrimitive.content)
        assertTrue(r.server.sent("agent.start").isEmpty())
    }

    @Test fun `a failed start closes the workspace it made`() = runTest {
        val r = Rig(this); r.settle(); r.server.failing["agent.start"] = "agent_not_ready"
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Program(listOf("claude")))) }.exceptionOrNull() }; r.settle()
        assertTrue(d.await() is RpcFailure)
        assertEquals("w2:p1", r.server.sent("pane.close").single()["pane_id"]!!.jsonPrimitive.content)
    }

    @Test fun `templates are a herdr-core thing`() = runTest {
        val r = Rig(this); r.settle()
        val d = async { runCatching { r.backend.startAgent(StartSpec(StartWhat.Template("reviewer", "x"))) }.exceptionOrNull() }; r.settle()
        assertTrue(d.await() is Unsupported)
        assertTrue(r.server.sent("workspace.create").isEmpty()) // refused before anything was made
        val t = async { r.backend.templates() }; r.settle()
        assertTrue(t.await().isEmpty())
    }

    @Test fun `generated agent names always satisfy the TUI rule`() {
        val rule = Regex("[a-z][a-z0-9_-]{0,31}")
        for (kind in listOf("claude", "pi", "opencode", "qodercli", "a-very-long-agent-kind-name-over-the-limit")) assertTrue(rule.matches(TuiNames.forKind(kind, 123456789L)))
    }

    @Test fun `renaming keeps the typed name as the pane label, and names an agent in the TUI's strict form on the side`() = runTest {
        val r = Rig(this)
        r.pane(FakePane("w1:p1", "working")); r.pane(FakePane("w1:p2", "unknown", agent = null)); r.settle()
        val a = async { r.backend.rename("w1:p1", "My Agent: Fix #3") }; r.settle(); a.await()
        val l = r.server.sent("pane.rename").single()
        assertEquals("w1:p1", l["pane_id"]!!.jsonPrimitive.content); assertEquals("My Agent: Fix #3", l["label"]!!.jsonPrimitive.content)
        val p = r.server.sent("agent.rename").single()
        assertEquals("w1:p1", p["target"]!!.jsonPrimitive.content); assertEquals("my-agent-fix-3", p["name"]!!.jsonPrimitive.content)
        val b = async { r.backend.rename("w1:p2", "Build box") }; r.settle(); b.await()
        val q = r.server.sent("pane.rename").last()
        assertEquals("w1:p2", q["pane_id"]!!.jsonPrimitive.content); assertEquals("Build box", q["label"]!!.jsonPrimitive.content)
        assertEquals(1, r.server.sent("agent.rename").size)
    }

    @Test fun `ending closes the pane, and removing one that is already gone is fine`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working")); r.settle()
        val k = async { r.backend.kill("w1:p1") }; r.settle(); k.await()
        assertEquals("w1:p1", r.server.sent("pane.close").single()["pane_id"]!!.jsonPrimitive.content)
        val rm = async { r.backend.remove("w1:p1") }; r.settle(); rm.await() // not_found is swallowed
    }

    @Test fun `the styled read asks for ansi and keeps the escapes, the plain read still strips them`() = runTest {
        val r = Rig(this); r.pane(FakePane("w1:p1", "working", screen = "\u001b[31mred\u001b[0m")); r.settle()
        val a = async { r.backend.readScreenStyled("w1:p1") }; r.settle(); a.await()
        val styled = r.server.sent("pane.read").last()
        assertEquals("ansi", styled["format"]!!.jsonPrimitive.content); assertEquals("false", styled["strip_ansi"]!!.jsonPrimitive.content)
        val b = async { r.backend.readScreen("w1:p1") }; r.settle(); b.await()
        val plain = r.server.sent("pane.read").last()
        assertEquals("text", plain["format"]!!.jsonPrimitive.content); assertEquals("true", plain["strip_ansi"]!!.jsonPrimitive.content)
    }
}
