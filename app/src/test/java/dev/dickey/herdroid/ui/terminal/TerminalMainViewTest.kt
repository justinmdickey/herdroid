package dev.dickey.herdroid.ui.terminal

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The live terminal as the main view: status and approve/deny on top, the notice about resizing once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TerminalMainViewTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun blocked() = Agent(machineId = "m1", id = "t1", name = "build", state = AgentState.Blocked, kind = BlockedKind.Permission, message = "Run rm -rf build?", task = "clean", live = true)
    private fun ui(agent: Agent?, viewOnly: Boolean = false, notice: Boolean = false) =
        TerminalUi("build", "box", TermState.Live, agent = agent, viewOnly = viewOnly, canSwitch = true, showResizeNotice = notice)

    @Test fun `a blocked permission shows its question with Approve and Deny that work`() {
        var approved = 0; var denied = 0
        rule.setContent { TerminalContent(ui(blocked()), TerminalCallbacks(onApprove = { approved++ }, onDeny = { denied++ })) {} }
        rule.onNodeWithText("Run rm -rf build?").assertExists()
        rule.onNodeWithText("Approve").performClick(); rule.onNodeWithText("Deny").performClick()
        assertEquals(1, approved); assertEquals(1, denied)
    }

    @Test fun `an agent that is not blocked has no Approve button but shows its state`() {
        rule.setContent { TerminalContent(ui(blocked().copy(state = AgentState.Working, kind = null)), TerminalCallbacks()) {} }
        assertTrue(runCatching { rule.onNodeWithText("Approve").assertExists() }.isFailure)
        rule.onNodeWithText("clean").assertExists()
    }

    @Test fun `the resize note is a brief message that dismisses on tap`() {
        var dismissed = 0
        rule.setContent { TerminalContent(ui(blocked(), notice = true), TerminalCallbacks(onDismissNotice = { dismissed++ })) {} }
        rule.onNodeWithText("Sized to your phone", substring = true).performClick()
        assertEquals(1, dismissed)
    }

    @Test fun `Jump to bottom shows only while scrolled up and snaps back when tapped`() {
        var jumped = 0
        rule.setContent { TerminalContent(ui(blocked()).copy(scrolledUp = true), TerminalCallbacks(onJumpToBottom = { jumped++ })) {} }
        rule.onNodeWithText("Jump to bottom").performClick()
        assertEquals(1, jumped)
    }

    @Test fun `no Jump to bottom chip while the view is live`() {
        rule.setContent { TerminalContent(ui(blocked()), TerminalCallbacks()) {} }
        assertTrue(runCatching { rule.onNodeWithText("Jump to bottom").assertExists() }.isFailure)
    }

    @Test fun `the agent screen is one tap away`() {
        var opened = 0
        rule.setContent { TerminalContent(ui(blocked()), TerminalCallbacks(onAgentScreen = { opened++ })) {} }
        rule.onNodeWithContentDescriptionCompat("Agent screen").performClick()
        assertEquals(1, opened)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithContentDescriptionCompat(d: String) =
    onNode(androidx.compose.ui.test.hasContentDescription(d))
