package dev.dickey.herdroid.ui.spaces

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.dickey.herdroid.ui.agents.AgentFilter
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.approval.ApprovalSamples
import dev.dickey.herdroid.ui.agents.RowActions
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.SpacePlace
import dev.dickey.herdroid.ui.theme.Raised
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitStatusCache
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class SpacesScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val machines = listOf(Machine("demo-a", "Laptop", "demo", username = "demo", demo = true), Machine("demo-b", "Server", "demo", username = "demo", demo = true))

    private fun board(): SpaceBoard {
        val a = DemoBackend("demo-a") { t0 }; val b = DemoBackend("demo-b") { t0 }
        val layouts: Map<String, SpaceLayout?> = mapOf("demo-a" to a.layout.value, "demo-b" to b.layout.value)
        val agents = mapOf("demo-a" to a.agents.value, "demo-b" to b.agents.value)
        val rows = machines.flatMap { m ->
            val places = Spaces.places(layouts[m.id], agents[m.id]!!)
            agents[m.id]!!.map { AgentRow(it, m.name, places[it.id]) }
        }
        return SpaceBoard.of(rows, layouts, machines, showFinished = false)
    }

    @Test fun `the tab shows a card per space with its agents and a No space card last`() { with(rule) {
        val groups = board().groups
        assertEquals(listOf("billing-api", "side-idea", "web-app", "docs-site", "storefront", "infra", "No space"), groups.map { it.name })
        // The empty one is listed, with nothing in it, and opens like any other space.
        val empty = groups.first { it.name == "side-idea" }
        assertEquals(emptyList<AgentRow>(), empty.rows)
        assertEquals("sp-idle", empty.ref?.spaceId)
        var opened: SpaceRef? = null; var agent: AgentRef? = null
        shot("spaces") { SpacesContent(groups, true, emptyMap(), { opened = it }, { agent = it }, {}, {}, {}) }
        onNodeWithText("LAPTOP").assertIsDisplayed()
        // The empty space card says so and stays on the list.
        onNode(hasScrollAction()).performScrollToNode(hasText("side-idea"))
        onNodeWithText("side-idea").assertIsDisplayed()
        onNodeWithText("No agents").assertIsDisplayed()
        // The extra card pushed the other machine's label below the fold.
        onNode(hasScrollAction()).performScrollToNode(hasText("SERVER"))
        onNodeWithText("SERVER").assertIsDisplayed()
        onNode(hasScrollAction()).performScrollToNode(hasText("web-app"))
        onNodeWithText("web-app").performClick()
        assertEquals("demo-a", opened!!.machineId)
        // The new storefront space pushed "No space" below the fold on a phone: scroll to it.
        onNode(hasScrollAction()).performScrollToNode(hasText("No space"))
        onNodeWithText("No space").assertIsDisplayed()
        onAllNodesWithText("No space").assertCountEquals(1)
    } }

    private val ask = ApprovalSamples.shortCommand()

    @Test fun `searching the Spaces tab narrows the cards, and clearing restores them`() { with(rule) {
        val b = board()
        var query by mutableStateOf("")
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme {
            val f = AgentFilter(query)
            val r = SpacesFilter.apply(b.groups, b.view!!.helpers, f)
            SpacesContent(r.groups, true, emptyMap(), {}, {}, {}, {}, {}, helpers = r.helpers,
                filter = f, canFilter = true, onFilter = { query = it.query })
        } }
        onNodeWithText("billing-api").assertIsDisplayed()
        onNodeWithContentDescription("Search spaces").performClick()
        onNodeWithContentDescription("Search spaces").performTextInput("billing")
        onNodeWithText("billing-api").assertIsDisplayed()
        onNodeWithText("api-refactor").assertIsDisplayed()
        onNodeWithText("web-app").assertDoesNotExist()
        onNodeWithText("docs-site").assertDoesNotExist()
        onNodeWithContentDescription("Clear search").performClick()
        onNodeWithText("web-app").assertIsDisplayed()
        onNodeWithText("docs-site").assertIsDisplayed()
    } }

    @Test fun `a search with no matches says so and clears`() { with(rule) {
        val b = board()
        var query by mutableStateOf("zzz")
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme {
            val f = AgentFilter(query)
            val r = SpacesFilter.apply(b.groups, b.view!!.helpers, f)
            SpacesContent(r.groups, true, emptyMap(), {}, {}, {}, {}, {}, helpers = r.helpers,
                filter = f, canFilter = true, onFilter = { query = it.query })
        } }
        onNodeWithText("No matches").assertIsDisplayed()
        onNodeWithText("Clear filters").performClick()
        onNodeWithText("billing-api").assertIsDisplayed()
    } }

    @Test fun `the Spaces tab with a search is drawn`() = with(rule) {
        val b = board()
        val f = AgentFilter("billing")
        val r = SpacesFilter.apply(b.groups, b.view!!.helpers, f)
        shot("spaces-search") {
            SpacesContent(r.groups, true, emptyMap(), {}, {}, {}, {}, {}, helpers = r.helpers,
                filter = f, canFilter = true, onFilter = {})
        }
    }

    @Test fun `a waiting agent is answered from the Spaces tab, a helper too`() { with(rule) {
        val b = board(); val got = mutableListOf<String>()
        fun ref(id: String) = AgentRef("demo-a", id)
        val asks = mapOf(ref("t1") to ask, ref("t6") to ApprovalSamples.script())
        shot("spaces-waiting") {
            SpacesContent(b.groups, true, emptyMap(), {}, { got += "open:" + it.agentId }, {}, {}, {}, helpers = b.view!!.helpers, approvals = asks,
                actions = RowActions({ got += "approve:" + it.agent.id }, { got += "deny:" + it.agent.id }, { got += "reply:" + it.agent.id }), onMore = { got += "more:" + it.agent.id })
        }
        onAllNodesWithText("Approve").assertCountEquals(1)
        onNodeWithText("Approve").performClick()
        onNodeWithText("Review").performClick()   // the helper's script is cut and has a risky line
        onNodeWithText("api-refactor").performTouchInput { longClick() }
        onNodeWithText("publish").performClick()
        assertEquals(listOf("approve:t1", "open:t6", "more:t1", "open:t6"), got)
        onNodeWithText("Rewrite the install guide").assertDoesNotExist()   // an agent that does not wait is one line
    } }

    @Test fun `not certain has no Approve on the Spaces tab or in a space`() { with(rule) {
        val b = board(); val asks = mapOf(AgentRef("demo-a", "t1") to ask.copy(certain = false))
        val acts = RowActions({}, {}, {})
        var inside by mutableStateOf(false)
        setContent { HerdroidTheme {
            if (inside) SpaceContent(b.groups.first(), b.view, null, t0, {}, {}, {}, actions = acts, approvals = asks)
            else SpacesContent(b.groups.take(1), true, emptyMap(), {}, {}, {}, {}, {}, approvals = asks, actions = acts)
        } }
        for (i in listOf(false, true)) {
            inside = i; waitForIdle()
            onNodeWithText("May not be the current request").assertExists()
            onNodeWithText("Approve").assertDoesNotExist()
        }
    } }

    @Test fun `inside a space a waiting agent is answered, and a long press asks for its sheet`() { with(rule) {
        val b = board(); val got = mutableListOf<String>()
        shot("space-waiting") {
            SpaceContent(b.groups.first(), b.view, GitInfo("main", 3), t0, {}, { got += "open" }, {}, onMore = { got += "more" },
                actions = RowActions({ got += "approve" }, { got += "deny" }, {}), approvals = mapOf(AgentRef("demo-a", "t1") to ask))
        }
        onNodeWithText("Approve").performClick(); onNodeWithText("Deny").performClick()
        onNodeWithText("api-refactor").performTouchInput { longClick() }
        assertEquals(listOf("approve", "deny", "more"), got)
    } }

    @Test fun `a card lists five agents, and every one that waits`() {
        fun row(id: String, state: AgentState = AgentState.Working) = AgentRow(Agent("m", id, id, state = state), "Laptop")
        val rows = (1..8).map { row("a$it", if (it == 7) AgentState.Blocked else AgentState.Working) }
        val helpers = mapOf(rows[7].ref to listOf(row("h1"), row("h2", AgentState.Blocked)), AgentRef("m", "h1") to listOf(row("h3", AgentState.Blocked), rows[7]))
        val folded = setOf(rows[7].ref.encode(), AgentRef("m", "h1").encode())
        assertEquals(listOf("a1", "a2", "a3", "a4", "a5", "a7", "a8", "h3", "h2"), SpaceLines.of(rows, helpers, folded).map { it.row.agent.id })
        assertEquals(listOf("h3", "h2"), SpaceLines.of(rows, helpers, folded).filter { it.helper }.map { it.row.agent.id })
    }

    @Test fun `a card shows every helper unless its parent was folded`() {
        fun row(id: String, state: AgentState = AgentState.Working) = AgentRow(Agent("m", id, id, state = state), "Laptop")
        val rows = listOf(row("a1"), row("a2"))
        val helpers = mapOf(rows[0].ref to listOf(row("h1"), row("h2")), AgentRef("m", "h1") to listOf(row("h3")))
        fun ids(folded: Set<String>) = SpaceLines.of(rows, helpers, folded).map { it.row.agent.id }
        assertEquals(listOf("a1", "h1", "h3", "h2", "a2"), ids(emptySet()))
        assertEquals(listOf("a1", "h3", "a2"), ids(setOf(rows[0].ref.encode())))
        assertEquals(listOf("a1", "h1", "h2", "a2"), ids(setOf(AgentRef("m", "h1").encode())))
    }

    @Test fun `one machine shows no machine label and git sits under the space name`() { with(rule) {
        val g = board().groups.filter { it.machineId == "demo-a" || it.id == null }
        val one = g.filter { it.machineId != "demo-b" }
        val dir = one.first().dir
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { SpacesContent(one.filter { it.machineId == "demo-a" }, true, mapOf(GitStatusCache.key("demo-a", dir) to GitInfo("main", 3, 61, 9)), {}, {}, {}, {}, {}) } }
        waitForIdle()
        onAllNodesWithText("LAPTOP").assertCountEquals(0)
        onNodeWithText("main · 3 changed").assertIsDisplayed()
    } }

    @Test fun `a tab with two or more panes gets a way to open its map`() { with(rule) {
        val b = board(); val g = b.groups.first { it.name == "storefront" }
        var opened: String? = null
        val maps = listOf(dev.dickey.herdroid.ui.tabmap.TabWayIn("tab-store-main", "Tab 1", 4))
        shot("space-tabmap-entry") { SpaceContent(g, b.view, null, t0, {}, {}, {}, tabMaps = maps, onOpenTabMap = { opened = it }) }
        onNodeWithText("4 panes").assertIsDisplayed()
        onNodeWithText("Tab 1").performClick()
        assertEquals("tab-store-main", opened)
    } }

    @Test fun `no machines offers the demo, no spaces offers a new one`() { with(rule) {
        var demo = 0; var added = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { SpacesContent(emptyList(), false, emptyMap(), {}, {}, {}, { added++ }, { demo++ }) } }
        onNodeWithText("Try the demo").performClick(); onNodeWithText("Add a machine").performClick()
        assertEquals(1, demo); assertEquals(1, added)
    } }

    @Test fun `a space screen has its name, machine and branch, and a plus that starts a session there`() { with(rule) {
        val b = board(); val g = b.groups.first { it.name == "web-app" }
        var started = 0
        val git = GitInfo("feature", 2)
        shot("space") { SpaceContent(g, b.view, git, t0, {}, {}, { started++ }) }
        onNodeWithText("web-app").assertIsDisplayed()
        onNodeWithText("Laptop · feature · 2 changed").assertIsDisplayed()
        onNodeWithContentDescription("New session in web-app").performClick()
        assertEquals(1, started)
    } }

    @Test fun `a space opens its files and its changes`() { with(rule) {
        val b = board(); val g = b.groups.first { it.name == "web-app" }; val got = mutableListOf<String>()
        shot("space-files") { SpaceContent(g, b.view, GitInfo("feature", 2), t0, {}, {}, {}, onChanges = { got += "changes" }, onFiles = { got += "files" }) }
        onNodeWithContentDescription("Files").performClick(); onNodeWithContentDescription("Changes").performClick()
        assertEquals(listOf("files", "changes"), got)
    } }

    @Test fun `the move sheet offers a new space first, then the machine's other spaces`() { with(rule) {
        var fresh = 0; var picked = ""
        shot("move-sheet") {
            Column(Modifier.fillMaxWidth().background(Raised).padding(top = 16.dp)) {
                MoveSheetContent("tests", listOf(SpacePlace("a", "billing-api"), SpacePlace("b", "docs-site")), { picked = it.spaceId }, { fresh++ })
            }
        }
        onNodeWithText("New space").performClick(); onNodeWithText("docs-site").performClick()
        assertEquals(1, fresh); assertEquals("b", picked)
    } }

    @Test fun `the subtitle drops what it does not know`() {
        assertEquals("Laptop", spaceSubtitle("Laptop", null))
        assertEquals("Laptop · main", spaceSubtitle("Laptop", GitInfo("main")))
        assertEquals("main", spaceSubtitle("", GitInfo("main")))
    }
}
