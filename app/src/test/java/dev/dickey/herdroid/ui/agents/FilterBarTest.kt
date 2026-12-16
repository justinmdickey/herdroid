package dev.dickey.herdroid.ui.agents

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.InboxView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FilterBarTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val rows = listOf(
        AgentRow(Agent(machineId = "m1", id = "1", name = "api", state = AgentState.Working, cwd = "/src/payments"), "box"),
        AgentRow(Agent(machineId = "m2", id = "2", name = "web", state = AgentState.Working, cwd = "/src/site"), "laptop"),
    )

    @Test fun `typing narrows the list, no match says so, Clear filters restores it`() {
        var filter by mutableStateOf(AgentFilter())
        rule.setContent {
            AgentsContent(
                InboxView.of(filter.apply(rows), true, false), 0, 0L, onOpen = {}, onAddMachine = {}, onDemo = {},
                filter = filter, canFilter = true, machines = listOf(MachineChip("m1", "box"), MachineChip("m2", "laptop")), onFilter = { filter = it },
            )
        }
        rule.onNodeWithText("api").assertExistsCompat(); rule.onNodeWithText("web").assertExistsCompat()
        rule.onNode(hasContentDescription("Search agents")).performClick()   // the icon opens the field in the header
        rule.onNode(hasContentDescription("Search agents")).performTextInput("payments")
        assertEquals(listOf("1"), filter.apply(rows).map { it.agent.id })
        rule.onNodeWithText("web").assertMissing()
        rule.onNode(hasContentDescription("Search agents")).performTextInput(" zzz")
        rule.onNodeWithText("No matches").assertExistsCompat()
        rule.onNodeWithText("Clear filters").performClick()
        rule.onNodeWithText("web").assertExistsCompat()
        rule.onNodeWithText("Needs you").performClick()
        assertEquals(true, filter.needsYouOnly)
        rule.onNodeWithText("No matches").assertExistsCompat()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() = assertExists()
private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertMissing() = assertDoesNotExist()
