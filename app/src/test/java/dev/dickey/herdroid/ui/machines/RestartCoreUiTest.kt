package dev.dickey.herdroid.ui.machines

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "Restart core" entry and its question: when they show, what the tap does, and that it cannot be tapped twice. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class RestartCoreUiTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val m = Machine("m1", "Box", "h", username = "u")
    private fun st(state: LinkState, kind: BackendKind?) = MachineStatus(state, kind = kind)

    @Test fun `the entry is offered for a connected herdr-core machine, never the demo`() {
        assertTrue(restartAvailable(m, st(LinkState.Connected, BackendKind.Core)))
        assertTrue("also beside the TUI", restartAvailable(m, st(LinkState.Connected, BackendKind.Both)))
        assertFalse("TUI only", restartAvailable(m, st(LinkState.Connected, BackendKind.Tui)))
        assertFalse("demo", restartAvailable(m.copy(demo = true), st(LinkState.Connected, BackendKind.Core)))
        assertFalse(restartAvailable(null, null))
    }

    @Test fun `the frozen case shows it while reconnecting, the first connect and the hard stops do not`() {
        assertTrue("the link went down: it was a core", restartAvailable(m, st(LinkState.Reconnecting, BackendKind.Core)))
        assertTrue(restartAvailable(m, st(LinkState.Reconnecting, BackendKind.Both)))
        assertFalse("TUI only", restartAvailable(m, st(LinkState.Reconnecting, BackendKind.Tui)))
        assertFalse("never connected", restartAvailable(m, MachineStatus(LinkState.Connecting)))
        assertFalse(restartAvailable(m, st(LinkState.NeedsTrust, BackendKind.Core)))
        assertFalse(restartAvailable(m, st(LinkState.KeyChanged, BackendKind.Core)))
        assertFalse(restartAvailable(m, st(LinkState.AuthFailed, BackendKind.Core)))
        assertFalse(restartAvailable(m, st(LinkState.Failed, BackendKind.Core)))
    }

    @Test fun `the tap asks first, and the question's answer restarts`() {
        var restarted = 0
        var asking by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            HerdroidTheme {
                Column {
                    RestartAction(restarting = false) { asking = true }
                    if (asking) RestartConfirm("Box", onConfirm = { restarted++; asking = false }, onDismiss = { asking = false })
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Restart core").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Restart core on Box?").assertExists()
        rule.onNodeWithText("Programs keep running. Terminals reconnect by themselves.").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals("Cancel leaves it alone", 0, restarted)
        rule.onNodeWithText("Restart core").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Restart").performClick()
        rule.waitForIdle()
        assertEquals(1, restarted)
    }

    @Test fun `while it runs the entry says Restarting and cannot be tapped twice`() {
        var taps = 0
        rule.setContent { HerdroidTheme { RestartAction(restarting = true) { taps++ } } }
        rule.waitForIdle()
        rule.onNodeWithText("Restarting").assertExists()
        rule.onNodeWithText("Restart core").performClick()
        rule.waitForIdle()
        assertEquals(0, taps)
    }

    @Test fun `delete is always there, restart only where it can work`() {
        var status by androidx.compose.runtime.mutableStateOf<MachineStatus?>(null)
        var deleted = 0
        rule.setContent { HerdroidTheme { MachineActions(m, status, {}, { deleted++ }) } }
        for (s in listOf(null, st(LinkState.Connected, BackendKind.Tui), st(LinkState.Failed, BackendKind.Core), st(LinkState.AuthFailed, null))) {
            status = s
            rule.waitForIdle()
            rule.onNodeWithText("Restart core").assertDoesNotExist()
            rule.onNodeWithText("Delete machine").performClick()
        }
        assertEquals(4, deleted)
        status = st(LinkState.Connected, BackendKind.Core)
        rule.waitForIdle()
        rule.onNodeWithText("Restart core").assertExists()
        rule.onNodeWithText("Delete machine").assertExists()
    }

    @Test fun theRestartEntry() = with(rule) {
        shot("machine-restart-entry") {
            MachineActions(m, st(LinkState.Connected, BackendKind.Core), {}, {})
        }
    }

    @Test fun theRestartQuestion() = with(rule) {
        shot("restart-dialog") { RestartConfirm("Workstation", {}, {}) }
    }
}