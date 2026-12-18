package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.TabInfo
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.testing.FakePane
import dev.dickey.herdroid.testing.FakeTuiServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The captured `session.snapshot` of a throwaway Herdr TUI (0.9.5): two workspaces, one with a tab of three panes ("three-panes"),
 * the other a workspace named "web" whose "work" tab also holds three panes. Truncated to the fields the app reads (the real one
 * also carries rects and scroll offsets), titles scrubbed, verbatim otherwise.
 */
private val CAPTURED_SNAPSHOT = """
{
 "workspaces": [
  {"workspace_id": "w1", "label": "~", "number": 1, "pane_count": 6, "tab_count": 2, "active_tab_id": "w1:t1", "focused": true, "agent_status": "blocked"},
  {"workspace_id": "w2", "label": "web", "number": 2, "pane_count": 6, "tab_count": 2, "active_tab_id": "w2:t1", "focused": false, "agent_status": "unknown"}
 ],
 "tabs": [
  {"tab_id": "w1:t1", "workspace_id": "w1", "number": 1, "label": "1", "focused": true, "pane_count": 3, "agent_status": "blocked"},
  {"tab_id": "w1:t2", "workspace_id": "w1", "number": 2, "label": "three-panes", "focused": false, "pane_count": 3, "agent_status": "unknown"},
  {"tab_id": "w2:t1", "workspace_id": "w2", "number": 1, "label": "1", "focused": false, "pane_count": 3, "agent_status": "unknown"},
  {"tab_id": "w2:t2", "workspace_id": "w2", "number": 2, "label": "work", "focused": false, "pane_count": 3, "agent_status": "unknown"}
 ],
 "panes": [
  {"pane_id": "w1:p1", "workspace_id": "w1", "tab_id": "w1:t1", "terminal_id": "term_662e2e3c2e9d81", "agent_status": "blocked", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w1:p6", "workspace_id": "w1", "tab_id": "w1:t1", "terminal_id": "term_662e2ea62433f8", "agent_status": "blocked", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w1:p3", "workspace_id": "w1", "tab_id": "w1:t1", "terminal_id": "term_662e2e48707b85", "agent_status": "blocked", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w1:p2", "workspace_id": "w1", "tab_id": "w1:t2", "terminal_id": "term_662e2e45553df4", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w1:p5", "workspace_id": "w1", "tab_id": "w1:t2", "terminal_id": "term_662e2e49e67d17", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w1:p4", "workspace_id": "w1", "tab_id": "w1:t2", "terminal_id": "term_662e2e49e5d6d6", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p1", "workspace_id": "w2", "tab_id": "w2:t1", "terminal_id": "term_662e2e45543652", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p4", "workspace_id": "w2", "tab_id": "w2:t1", "terminal_id": "term_662e2f58f6eabc", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p3", "workspace_id": "w2", "tab_id": "w2:t1", "terminal_id": "term_662e2f58f660eb", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p2", "workspace_id": "w2", "tab_id": "w2:t2", "terminal_id": "term_662e2f58f2d46a", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p6", "workspace_id": "w2", "tab_id": "w2:t2", "terminal_id": "term_662e2f5ab8deae", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"pane_id": "w2:p5", "workspace_id": "w2", "tab_id": "w2:t2", "terminal_id": "term_662e2f5ab7e93d", "agent_status": "unknown", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"}
 ],
 "agents": [
  {"terminal_id": "term_662e2e3c2e9d81", "agent": "claude", "agent_status": "blocked", "state_change_seq": 1, "workspace_id": "w1", "tab_id": "w1:t1", "pane_id": "w1:p1", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"terminal_id": "term_662e2ea62433f8", "agent": "claude", "agent_status": "blocked", "state_change_seq": 3, "workspace_id": "w1", "tab_id": "w1:t1", "pane_id": "w1:p6", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"},
  {"terminal_id": "term_662e2e48707b85", "agent": "claude", "agent_status": "blocked", "state_change_seq": 2, "workspace_id": "w1", "tab_id": "w1:t1", "pane_id": "w1:p3", "terminal_title": "tester@box: ~", "terminal_title_stripped": "tester@box: ~", "cwd": "/work", "foreground_cwd": "/work"}
 ],
 "version": "0.9.5",
 "protocol": 22
}
"""

/** The captured snapshot as the app decodes it. Internal so the parity test can feed the same capture through the other parser. */
internal val capturedSnapshot get() = decodeSnapshot(Json.parseToJsonElement(CAPTURED_SNAPSHOT))!!

@OptIn(ExperimentalCoroutinesApi::class)
class TuiSpacesTest {

    @Test fun `a captured snapshot becomes spaces, tabs and panes in the order Herdr lists them`() {
        val l = TuiSpaces.layout(capturedSnapshot)
        assertEquals(listOf("~", "web"), l.spaces.map { it.name })
        val w1 = l.spaces.first { it.name == "~" }
        // Only the capture's three agents (all in w1:t1) get a row; the other panes are shells and drop out.
        assertEquals(listOf(TabInfo("w1:t1", "1", listOf("w1:p1", "w1:p6", "w1:p3")), TabInfo("w1:t2", "three-panes", emptyList())), w1.tabs)
        val web = l.spaces.last()
        assertEquals(listOf(TabInfo("w2:t1", "1", emptyList()), TabInfo("w2:t2", "work", emptyList())), web.tabs)
        // A tab of plain shells comes out with no terminals: the app has no row for a shell pane on a TUI machine.
        assertTrue(w1.tabs.last().terminals.isEmpty())
    }

    @Test fun `a pane whose tab is not listed is dropped, an empty tab stays`() {
        val snap = capturedSnapshot
        val withStray = snap.copy(
            panes = snap.panes + TuiPaneInfo("orphan", "w1", "w9:t9"),
            tabs = snap.tabs + TuiTabInfo("w1:t9", "w1", "later", 9, 0),
        )
        val l = TuiSpaces.layout(withStray)
        val w1 = l.spaces.first { it.id == "w1" }
        assertEquals(listOf("w1:t1", "w1:t2", "w1:t9"), w1.tabs.map { it.id })
        assertTrue(w1.tabs.last().terminals.isEmpty())   // the empty tab is still shown
        assertTrue(w1.tabs.none { "orphan" in it.terminals })   // an orphan pane goes nowhere
    }

    @Test fun `a workspace in a git checkout takes its folder from it`() {
        val snap = capturedSnapshot.copy(
            workspaces = listOf(TuiWorkspaceInfo("w2", "web", TuiWorkspaceWorktree("/work/web", false))),
        )
        assertEquals("/work/web", TuiSpaces.layout(snap).spaces.last().folder)
        assertEquals("", TuiSpaces.layout(capturedSnapshot).spaces.last().folder)   // a plain folder has none
    }

    @Test fun `the backend publishes the layout with the agents, and writes nothing`() = runTest {
        val server = FakeTuiServer(backgroundScope)
        server.workspaces["w2"] = "web"
        server.panes["w1:p1"] = FakePane("w1:p1", "working")
        // An agent pane in w2: the fake lists only agent panes under `agents`, as the real snapshot does, and only those get a row.
        server.panes["w1:p2"] = FakePane("w1:p2", workspace = "w2")
        val backend = TuiBackend("m1", server.opener, TuiTiming(callTimeoutMs = 5_000, pingEveryMs = 30_000), nowMs = { 0L })
        val job = backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        testScheduler.advanceTimeBy(1_000); runCurrent()
        val l = backend.layout.value!!
        assertEquals(listOf("herdroid", "web"), l.spaces.map { it.name })
        assertEquals(listOf("w1:p1"), l.spaces.first().terminals)
        assertEquals(listOf("w1:p2"), l.spaces.last().terminals)
        assertFalse(backend.keepsSpaces("w1:p1")); assertFalse(backend.writesSpaces)
        runCatching { backend.moveToSpace("w1:p1", emptyList(), dev.dickey.herdroid.backend.SpaceTarget()) }.let {
            assertTrue(it.exceptionOrNull() is Unsupported)
        }
        job.cancel()
    }

    @Test fun `a new pane shows up in the layout of its tab`() = runTest {
        val server = FakeTuiServer(backgroundScope)
        server.panes["w1:p1"] = FakePane("w1:p1", "working")
        val backend = TuiBackend("m1", server.opener, TuiTiming(callTimeoutMs = 5_000, pingEveryMs = 30_000), nowMs = { 0L })
        val job = backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        testScheduler.advanceTimeBy(1_000); runCurrent()
        assertEquals(listOf("w1:p1"), backend.layout.value!!.spaces.first().terminals)
        // An agent pane: a TUI layout lists only agent panes, so the new pane must be an agent to show up.
        server.panes["w1:p2"] = FakePane("w1:p2")
        server.emit("pane_created")
        testScheduler.advanceTimeBy(1_000); runCurrent()
        assertEquals(listOf("w1:p1", "w1:p2"), backend.layout.value!!.spaces.first().terminals)
        job.cancel()
    }

    @Test fun `an unreadable snapshot leaves the last layout alone`() = runTest {
        val server = FakeTuiServer(backgroundScope)
        server.panes["w1:p1"] = FakePane("w1:p1", "working")
        val backend = TuiBackend("m1", server.opener, TuiTiming(callTimeoutMs = 5_000, pingEveryMs = 30_000), nowMs = { 0L })
        val job = backgroundScope.async { runCatching { backend.run() }.exceptionOrNull() }
        testScheduler.advanceTimeBy(1_000); runCurrent()
        val before = backend.layout.value
        assertEquals(1, before!!.spaces.size)
        server.snapshotOverride = buildJsonObject { put("nonsense", kotlinx.serialization.json.JsonPrimitive(1)) }
        server.emit("pane_created")
        testScheduler.advanceTimeBy(1_000); runCurrent()
        assertEquals(before, backend.layout.value)
        job.cancel()
    }
}