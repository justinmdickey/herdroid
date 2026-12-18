package dev.dickey.herdroid.backend

import dev.dickey.herdroid.backend.core.SpacesDoc
import dev.dickey.herdroid.backend.tui.TuiAgentInfo
import dev.dickey.herdroid.backend.tui.TuiSpaces
import dev.dickey.herdroid.backend.tui.capturedSnapshot
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The same fixture space shown through both backends: a herdr-core `herdr-app` document on one side, the captured Herdr TUI
 * `session.snapshot` on the other (see [capturedSnapshot], with the web panes derived as agents, [webAgentsSnapshot]). Both
 * parsers are fed their captured shape; what the screens get
 * must be the same space, with the same tabs and the same terminals in the same order. The document fixture uses the workspace's
 * own ids, which a document is free to carry: ids are opaque strings on both sides.
 */
class SpacesParityTest {

    /**
     * The capture with the six "web" panes also listed under `agents`: derived, not captured (the real capture lists them as
     * shells, and a TUI layout keeps only agent panes; the document on the other side lists them all).
     */
    private val webAgentsSnapshot = capturedSnapshot.copy(
        agents = capturedSnapshot.agents + capturedSnapshot.panes
            .filter { it.workspaceId == "w2" }
            .map { pane -> TuiAgentInfo(agent = "claude", agentStatus = pane.agentStatus, workspaceId = pane.workspaceId, tabId = pane.tabId, paneId = pane.paneId) },
    )

    /** The fixture space as the TUI shows it: the "web" workspace, its "work" tab of three panes (w2:p2, w2:p6, w2:p5). */
    private val tuiSpace = TuiSpaces.layout(webAgentsSnapshot).spaces.last()

    /** The same space as a core document: same name, ids, both tabs and pane order, in the document's own shape. */
    private val coreDoc = """
        {"spaces":[{"id":"w2","name":"web","folder":"","tabs":[
          {"id":"w2:t1","name":"1","root":{"id":"r1","type":"row","children":[
            {"id":"q1","type":"block","content":{"terminal":"w2:p1"}},
            {"id":"q2","type":"block","content":{"terminal":"w2:p4"}},
            {"id":"q3","type":"block","content":{"terminal":"w2:p3"}}
          ]}},
          {"id":"w2:t2","name":"work","root":{"id":"r","type":"row","children":[
            {"id":"p1","type":"block","content":{"terminal":"w2:p2"}},
            {"id":"p2","type":"block","content":{"terminal":"w2:p6"}},
            {"id":"p3","type":"block","content":{"terminal":"w2:p5"}}
          ]}}]}]}
    """

    private val docLayout get() = SpacesDoc.parse(Json.parseToJsonElement(coreDoc), 0)

    @Test fun `the same space through both backends gives the same SpaceLayout`() {
        assertEquals(tuiSpace, docLayout.spaces.single())
        assertEquals(listOf("w2:p2", "w2:p6", "w2:p5"), tuiSpace.tabs.last().terminals)
        assertEquals(TabInfo("w2:t2", "work", listOf("w2:p2", "w2:p6", "w2:p5")), tuiSpace.tabs.last())
    }

    @Test fun `placing agents through both layouts puts them in the same space and tab`() {
        val agents = listOf(Agent("m1", "w2:p2", "w2:p2", cwd = "/work/web", state = AgentState.Working), Agent("m1", "w2:p6", "w2:p6", cwd = "/work/web"), Agent("m1", "w2:p5", "w2:p5", cwd = "/work/web"))
        val fromDoc = Spaces.places(docLayout, agents)
        val fromSnap = Spaces.places(TuiSpaces.layout(webAgentsSnapshot), agents)
        for (a in agents) {
            assertEquals(fromSnap[a.id], fromDoc[a.id])
            assertEquals("web", fromDoc[a.id]!!.name)
            assertEquals("work", fromDoc[a.id]!!.tabName)
        }
        assertEquals(setOf("w2:p2", "w2:p6", "w2:p5"), fromDoc.keys)
    }

    @Test fun `the spaces tab card is the same through both backends`() {
        fun card(layout: SpaceLayout): SpaceGroup {
            val agents = listOf(Agent("m1", "w2:p2", "w2:p2", cwd = "/work/web"), Agent("m1", "w2:p6", "w2:p6", cwd = "/work/web"))
            val places = Spaces.places(layout, agents)
            val rows = agents.map { AgentRow(it, "box", places[it.id]) }
            return Spaces.groups(rows, emptyMap(), mapOf("m1" to layout), listOf("m1" to "box")).single()
        }
        val fromDoc = card(docLayout)
        val fromSnap = card(TuiSpaces.layout(capturedSnapshot).copy(spaces = listOf(tuiSpace)))
        assertEquals("web", fromDoc.name); assertEquals("web", fromSnap.name)
        assertEquals(fromSnap.rows.map { it.agent.id }, fromDoc.rows.map { it.agent.id })
        assertEquals(fromSnap.folder, fromDoc.folder)
        assertEquals(fromSnap.ref, fromDoc.ref)
        // Both tabs of the workspace are in the card's space, in the same order.
        assertEquals(tuiSpace.tabs.map { it.id }, docLayout.spaces.single().tabs.map { it.id })
    }
}