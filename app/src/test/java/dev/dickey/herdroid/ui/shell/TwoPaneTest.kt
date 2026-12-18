package dev.dickey.herdroid.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.ui.ComposeRule
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.ui.spaces.SpaceBoard
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.spaces.SpaceContent
import dev.dickey.herdroid.ui.spaces.SpacesContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The width rules of the two-pane layout, without a screen. */
class TwoPaneLayoutTest {
    @Test fun `wide means at least 600 dp across`() {
        assertFalse(TwoPaneLayout.isWide(599.dp))
        assertTrue(TwoPaneLayout.isWide(600.dp))
        assertTrue(TwoPaneLayout.isWide(840.dp))
    }

    @Test fun `the list is 360 dp, or 40 percent of the window when that is less`() {
        assertEquals(240.0f, TwoPaneLayout.listWidth(600.dp).value, 0.01f)
        assertEquals(336.0f, TwoPaneLayout.listWidth(840.dp).value, 0.01f)
        assertEquals(360.0f, TwoPaneLayout.listWidth(900.dp).value, 0.01f)
        assertEquals(360.0f, TwoPaneLayout.listWidth(2000.dp).value, 0.01f)
    }

    @Test fun `only an agent, its terminal or a space sits beside the list`() {
        assertTrue(TwoPaneLayout.isPane("agent:m|t1"))
        assertTrue(TwoPaneLayout.isPane("terminal:m|t1"))
        assertTrue(TwoPaneLayout.isPane("space:m|s1"))
        assertFalse(TwoPaneLayout.isPane("machine:m"))
        assertFalse(TwoPaneLayout.isPane("machine:new"))
        assertFalse(TwoPaneLayout.isPane("changes:m|dir"))
        assertFalse(TwoPaneLayout.isPane("files:m|dir"))
        assertFalse(TwoPaneLayout.isPane("diagnostics"))
        assertFalse(TwoPaneLayout.isPane("key"))
        assertFalse(TwoPaneLayout.isPane(null))
    }

    @Test fun `two-pane needs a wide window, a list tab and nothing full-screen`() {
        assertTrue(TwoPaneLayout.mode(600.dp, true, null))
        assertTrue(TwoPaneLayout.mode(840.dp, true, "agent:m|t1"))
        assertTrue(TwoPaneLayout.mode(840.dp, true, "space:m|s1"))
        assertFalse(TwoPaneLayout.mode(393.dp, true, "agent:m|t1"))   // narrow: the list stays covered, the old way
        assertFalse(TwoPaneLayout.mode(840.dp, false, null))          // Machines or Settings: no list beside it
        assertFalse(TwoPaneLayout.mode(840.dp, true, "machine:m"))    // full-screen forms stay full-screen
        assertFalse(TwoPaneLayout.mode(840.dp, true, "changes:m|d"))
        assertFalse(TwoPaneLayout.mode(840.dp, true, "files:m|d"))
        assertFalse(TwoPaneLayout.mode(840.dp, true, "diagnostics"))
        assertFalse(TwoPaneLayout.mode(840.dp, true, "key"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w600dp-h960dp-xxhdpi")
class TwoPaneShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val now = t0 + 5 * 60_000
    private val machines = listOf(Machine("demo-a", "Laptop", "demo", username = "demo", demo = true), Machine("demo-b", "Server", "demo", username = "demo", demo = true))

    private fun demoRows(): List<AgentRow> =
        DemoBackend("demo-a") { t0 }.agents.value.map { AgentRow(it, "Laptop") } + DemoBackend("demo-b") { t0 }.agents.value.map { AgentRow(it, "Server") }

    private val screenText = "● Editing build config\n\n  Bash(rm -rf build/)\n\n  Do you want to proceed?\n  ❯ 1. Yes\n    2. Yes, and don't ask again\n    3. No, and tell Claude what to do differently (esc)\n"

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

    private fun openRow() = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }

    /** The right pane as the shell wires it: the agent screen beside the marked row. */
    private fun agentOpen(width: Dp) {
        val row = openRow()
        val rows = demoRows()
        with(rule) { shot("two-pane-agent-" + width.value.toInt()) {
            TwoPane(TwoPaneLayout.listWidth(width), left = {
                AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {}, open = row.ref.encode())
            }, right = {
                AgentContent(AgentUi(row, screenText, connected = true, draft = "", nowMs = now), AgentCallbacks())
            })
        } }
    }

    @Test @Config(qualifiers = "w600dp-h960dp-xxhdpi") fun agentOpenAt600() = agentOpen(600.dp)
    @Test @Config(qualifiers = "w840dp-h900dp-xxhdpi") fun agentOpenAt840() = agentOpen(840.dp)

    private fun empty(width: Dp) {
        val rows = demoRows()
        with(rule) { shot("two-pane-empty-" + width.value.toInt()) {
            TwoPane(TwoPaneLayout.listWidth(width), left = {
                AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {})
            }, right = { PickAgentPane() })
        } }
    }

    @Test @Config(qualifiers = "w600dp-h960dp-xxhdpi") fun emptyAt600() = empty(600.dp)
    @Test @Config(qualifiers = "w840dp-h900dp-xxhdpi") fun emptyAt840() = empty(840.dp)

    private fun spaceOpen(width: Dp) {
        val b = board()
        val group = b.groups.first()
        with(rule) { shot("two-pane-space-" + width.value.toInt()) {
            TwoPane(TwoPaneLayout.listWidth(width), left = {
                SpacesContent(b.groups, true, emptyMap(), {}, {}, {}, {}, {}, open = group.ref)
            }, right = {
                SpaceContent(group, b.view, GitInfo("main", 3), now, {}, {}, {}, onDeleteSpace = {})
            })
        } }
    }

    @Test @Config(qualifiers = "w600dp-h960dp-xxhdpi") fun spaceOpenAt600() = spaceOpen(600.dp)
    @Test @Config(qualifiers = "w840dp-h900dp-xxhdpi") fun spaceOpenAt840() = spaceOpen(840.dp)
}

/**
 * The navigation the shell wires into the two-pane layout: tapping another row replaces the right side, Back clears it, a narrow screen
 * still covers the list, and a configuration change keeps what is open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w600dp-h960dp-xxhdpi")
class TwoPaneNavTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private fun row(id: String, name: String) = AgentRow(Agent("m", id, name, "Working on $name", app = "claude-code", state = AgentState.Working, sinceMs = t0), "Laptop")
    private val rows = (1..8).map { row("a$it", "task-$it") }

    @Composable
    private fun Harness() {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            var pushed by rememberSaveable(key = "pushed") { mutableStateOf<String?>(null) }
            val view = InboxView.of(rows, hasMachines = true, showFinished = false)
            BackHandler(enabled = pushed != null) { pushed = null }
            val list: @Composable () -> Unit = {
                AgentsContent(view, 0, t0, onOpen = { pushed = "agent:" + it.encode() }, onAddMachine = {}, onDemo = {}, open = pushed?.let { if (it.startsWith("agent:")) it.substringAfter(':') else null })
            }
            val pane: @Composable () -> Unit = {
                val ref = AgentRef.decode(pushed!!.substringAfter(':'))
                Box(Modifier.fillMaxSize().testTag("pane")) { Text(ref?.agentId ?: "?") }
            }
            when {
                TwoPaneLayout.mode(maxWidth, true, pushed) -> TwoPane(TwoPaneLayout.listWidth(maxWidth), left = list, right = { if (pushed != null) pane() else PickAgentPane() })
                pushed != null -> pane()
                else -> list()
            }
        }
    }

    @Test fun `tapping a second row replaces the right side`() { with(rule) {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { Harness() } }
        rule.onNodeWithText("task-1", substring = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("pane").assert(hasAnyDescendant(hasText("a1")))
        rule.onNodeWithText("task-2", substring = true).performClick(); rule.waitForIdle()
        rule.onAllNodesWithTag("pane").assertCountEquals(1)   // replaced, not stacked
        rule.onNodeWithTag("pane").assert(hasAnyDescendant(hasText("a2")))
        rule.onNodeWithTag("open-row").assert(hasAnyDescendant(hasText("task-2", substring = true)))
    } }

    @Test fun `back on a wide screen clears the right side`() { with(rule) {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { Harness() } }
        rule.onNodeWithText("task-1", substring = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("pane").assertExists()
        rule.activity.onBackPressedDispatcher.onBackPressed(); rule.waitForIdle()
        rule.onNodeWithTag("pane").assertDoesNotExist()
        rule.onNodeWithText("Pick an agent").assertExists()
    } }

    @Test @Config(qualifiers = "w393dp-h851dp-xxhdpi") fun `a narrow screen still covers the list`() { with(rule) {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { Harness() } }
        rule.onNodeWithText("task-1", substring = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("pane").assertExists()
        rule.onNodeWithText("Agents").assertDoesNotExist()   // the list is covered, the old way
    } }

    @Test fun `a configuration change keeps the open agent`() { with(rule) {
        // Save the composition's saved state and restore it into a fresh composition: what a rotation or a fold does.
        val first = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        var saved: Map<String, List<Any?>>? = null
        var generation by mutableStateOf(0)
        rule.setContent { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides (if (generation == 0) first else androidx.compose.runtime.saveable.SaveableStateRegistry(saved) { true })) {
            androidx.compose.runtime.key(generation) { dev.dickey.herdroid.ui.theme.HerdroidTheme { Harness() } }
        } }
        rule.onNodeWithText("task-1", substring = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("pane").assertExists()
        saved = first.performSave()
        generation = 1; rule.waitForIdle()
        rule.onNodeWithTag("pane").assertExists()
        rule.onNodeWithTag("pane").assert(hasAnyDescendant(hasText("a1")))
    } }

    @Test fun `on a wide window an open agent never covers the Machines or Settings tab`() {
        assertFalse(TwoPaneLayout.covers(840.dp, "agent:x"))
        assertFalse(TwoPaneLayout.covers(840.dp, "space:x"))
        assertTrue("full-screen pages still cover", TwoPaneLayout.covers(840.dp, "diagnostics"))
        assertTrue("narrow covers as before", TwoPaneLayout.covers(411.dp, "agent:x"))
        assertFalse(TwoPaneLayout.covers(840.dp, null))
    }
}
