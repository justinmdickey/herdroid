package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TuiWireTest {
    @Test fun `request line has id, method and params`() {
        val o = TuiJson.parseToJsonElement(TuiWire.request("req_1", "ping")).jsonObject
        assertEquals("req_1", o["id"]!!.jsonPrimitive.content); assertEquals("ping", o["method"]!!.jsonPrimitive.content)
        assertTrue(o.containsKey("params"))
    }

    @Test fun `subscribe lists global kinds and one status entry per pane`() {
        val subs = TuiJson.parseToJsonElement(TuiWire.subscribe("s", listOf("w1:p1", "w1:p2"))).jsonObject["params"]!!.jsonObject["subscriptions"]!!.jsonArray.map { it.jsonObject }
        assertTrue(subs.any { it["type"]!!.jsonPrimitive.content == "pane.created" })
        val status = subs.filter { it["type"]!!.jsonPrimitive.content == "pane.agent_status_changed" }
        assertEquals(listOf("w1:p1", "w1:p2"), status.map { it["pane_id"]!!.jsonPrimitive.content })
    }

    @Test fun `parses success, error and event lines from the docs`() {
        val ok = TuiWire.parse("""{"id":"req_1","result":{"type":"pong","version":"0.9.5","protocol":19}}""") as TuiIncoming.Response
        assertEquals("req_1", ok.id); assertEquals("0.9.5", ok.result!!.get("version")!!.jsonPrimitive.content)
        val err = TuiWire.parse("""{"id":"req_1","error":{"code":"not_found","message":"pane not found"}}""") as TuiIncoming.Response
        assertEquals("not_found", err.error!!.code)
        val ev = TuiWire.parse("""{"event":"pane_agent_status_changed","data":{"pane_id":"w1:p1","agent_status":"blocked"}}""") as TuiIncoming.Event
        assertEquals("pane_agent_status_changed", ev.name)
        assertEquals(TuiIncoming.Ignored, TuiWire.parse("not json"))
    }

    @Test fun `agent info decodes with unknown fields and missing optionals`() {
        val json = """{"terminal_id":"term_1","agent":"claude","agent_status":"blocked","screen_detection_skipped":false,"tokens":{"a":"b"},
            "workspace_id":"w1","tab_id":"w1:t1","pane_id":"w1:p1","focused":true,"state_change_seq":7,"revision":3,"future_field":[1]}"""
        val a = TuiJson.decodeFromString(TuiAgentInfo.serializer(), json)
        assertEquals("w1:p1", a.paneId); assertEquals(7, a.stateChangeSeq); assertEquals(TuiStatus.BLOCKED, a.agentStatus)
    }

    @Test fun `mapped agents sort blocked first through the shared inbox order`() {
        val snap = TuiSnapshot(agents = listOf("idle", "working", "blocked", "done", "unknown").mapIndexed { i, s ->
            TuiAgentInfo(paneId = "w1:p$i", agentStatus = s, workspaceId = "w1")
        })
        val rows = TuiAgents("m", { 0 }).map(snap, emptyMap()).map { AgentRow(it, "box") }
        val g = AgentSort.groups(rows, showFinished = false)
        assertEquals(listOf(AgentState.Blocked, AgentState.Done, AgentState.Working, AgentState.Idle), g.reporting.map { it.agent.state })
        assertEquals(listOf(AgentState.None), g.other.map { it.agent.state })
    }

    @Test fun `prompt shapes`() {
        assertTrue(PromptShape.classify("Run tests? [Y/n]") is PromptShape.YesNo)
        assertTrue(PromptShape.classify("a\nb\nProceed?\n ❯ 1. Yes\n   2. No\n") is PromptShape.Numbered)
        assertEquals(PromptShape.Free, PromptShape.classify("1. first step\n2. second step\nnow I will write code\nmore\nmore\nmore"))
        assertEquals(PromptShape.Free, PromptShape.classify(""))
        assertTrue(PromptShape.classify("Which branch?\n 1. main\n 2. develop\n") is PromptShape.Menu)
        assertTrue(PromptShape.classify("Delete it?\n ❯ 1. Yes\n   2. Yes, and don't ask again\n   3. No, and tell Claude what to do differently (esc)\n") is PromptShape.Numbered)
        assertTrue("yes with no no-option is not a permission", PromptShape.classify("Choose\n 1. Yes\n 2. Maybe\n") is PromptShape.Menu)
    }
}
