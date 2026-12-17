package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assert
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.agents.MARKED_ROW_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class AgentsMarkTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private fun row(id: String, name: String) = AgentRow(Agent("m", id, name, "Working on $name", app = "claude-code", state = AgentState.Working, sinceMs = t0), "Laptop")
    private val rows = (1..8).map { row("a$it", "task-$it") }

    private fun view() = InboxView.of(rows, hasMachines = true, showFinished = false)

    @Test fun `the marker is on the row last left and moves when another is left`() { with(rule) {
        var marked by mutableStateOf<AgentRef?>(AgentRef("m", "a2"))
        var nonce by mutableStateOf(1)
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(view(), 0, t0, onOpen = {}, onAddMachine = {}, onDemo = {}, marked = marked, markNonce = nonce) } }
        waitForIdle()
        onAllNodesWithTag(MARKED_ROW_TAG).assertCountEquals(1)
        onNodeWithTag(MARKED_ROW_TAG).assert(hasAnyDescendant(hasText("task-2", substring = true)))
        marked = AgentRef("m", "a3"); nonce++
        waitForIdle()
        onAllNodesWithTag(MARKED_ROW_TAG).assertCountEquals(1)
        onNodeWithTag(MARKED_ROW_TAG).assert(hasAnyDescendant(hasText("task-3", substring = true)))
        marked = null
        waitForIdle()
        onAllNodesWithTag(MARKED_ROW_TAG).assertCountEquals(0)
    } }

    @Test fun `a marked row below the fold is scrolled into view`() { with(rule) {
        val many = (1..40).map { row("b$it", "job-$it") }
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(many, true, false), 0, t0, onOpen = {}, onAddMachine = {}, onDemo = {}, marked = AgentRef("m", "b35"), markNonce = 1) } }
        repeat(5) { Thread.sleep(50); waitForIdle() }
        onNodeWithTag(MARKED_ROW_TAG).assertExists()
    } }

    @Test fun markedRowShot() { with(rule) {
        shot("agents-marked") { AgentsContent(view(), AgentSort.needsYou(rows), t0, onOpen = {}, onAddMachine = {}, onDemo = {}, marked = AgentRef("m", "a2"), markNonce = 0) }
    } }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class HelpersOpenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private fun row(id: String, name: String, parent: String? = null) =
        AgentRow(Agent("m", id, name, "Working on $name", app = "claude-code", state = AgentState.Working, sinceMs = t0, parentId = parent), "Laptop")
    private val rows = listOf(row("p", "parent-task"), row("h1", "helper-one", "p"), row("h2", "helper-two", "h1"))
    private fun view() = InboxView.of(rows, hasMachines = true, showFinished = false)

    @Test fun `helpers show open at every depth, the chevron folds them, and a given set decides`() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(view(), 0, t0, onOpen = {}, onAddMachine = {}, onDemo = {}) } }
        waitForIdle()
        onNodeWithText("helper-one", substring = true).assertExists()
        onNodeWithText("helper-two", substring = true).assertExists()
        onAllNodesWithText("1 helper").assertCountEquals(2)
        onAllNodesWithText("1 helper")[0].performClick(); waitForIdle()
        onNodeWithText("helper-one", substring = true).assertDoesNotExist()
        onNodeWithText("helper-two", substring = true).assertDoesNotExist()
        onAllNodesWithText("1 helper")[0].performClick(); waitForIdle()
        onNodeWithText("helper-two", substring = true).assertExists()
    } }

    @Test fun `a folded set from outside keeps the parent folded and leaves the others open`() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(view(), 0, t0, onOpen = {}, onAddMachine = {}, onDemo = {}, helperFolds = setOf(AgentRef("m", "h1").encode()), onHelperFold = {}) } }
        waitForIdle()
        onNodeWithText("helper-one", substring = true).assertExists()
        onNodeWithText("helper-two", substring = true).assertDoesNotExist()
    } }
}
