package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.terminal.TerminalCallbacks
import dev.dickey.herdroid.ui.terminal.TerminalContent
import dev.dickey.herdroid.ui.terminal.TerminalUi
import dev.dickey.herdroid.ui.terminal.TermState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The session headers (agent screen and live terminal): the machine · folder line, its tap and Copy, and a folder that changes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class SessionHeaderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun row(cwd: String) = AgentRow(Agent("m", "t1", "build", app = "claude-code", cwd = cwd, state = AgentState.Blocked, kind = BlockedKind.Permission, message = "Run: git push"), "Laptop")

    private var clipboard: ClipboardManager? = null

    @Test fun `the agent header shows the machine and the folder`() {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row("/home/u/work/billing"), "", connected = true, draft = ""), AgentCallbacks()) } }
        rule.onNodeWithText("Laptop \u00b7 ~/work/billing").assertExists()
    }

    @Test fun `the agent header shows the machine alone without a folder`() {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row(""), "", connected = true, draft = ""), AgentCallbacks()) } }
        rule.onNodeWithText("Laptop").assertExists()
        rule.onNodeWithText("Working folder").assertDoesNotExist()
        rule.onNodeWithText("Laptop").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Working folder").assertDoesNotExist()
    }

    @Test fun `tapping the agent header line shows the whole path and Copy puts it on the clipboard`() {
        rule.setContent {
            clipboard = LocalClipboardManager.current
            dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row("/srv/development/projects/api/src"), "", connected = true, draft = ""), AgentCallbacks()) }
        }
        rule.onNodeWithText("Laptop \u00b7 \u2026/api/src").performClick()
        rule.onNodeWithText("/srv/development/projects/api/src").assertExists()
        rule.onNodeWithText("Copy").performClick()
        rule.waitForIdle()
        assertEquals("/srv/development/projects/api/src", clipboard?.getText()?.text)
        rule.onNodeWithText("Copy").assertDoesNotExist()
    }

    @Test fun `the agent header line follows a folder that changes`() {
        // A server snapshot with a new cwd replaces the row; the line must follow it.
        var row by mutableStateOf(row("/home/u/work/billing"))
        rule.setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row, "", connected = true, draft = ""), AgentCallbacks()) }
        }
        rule.onNodeWithText("Laptop \u00b7 ~/work/billing").assertExists()
        rule.runOnIdle { row = row("/srv/development/projects/api/src") }
        rule.waitForIdle()
        rule.onNodeWithText("Laptop \u00b7 \u2026/api/src").assertExists()
        rule.onNodeWithText("Laptop \u00b7 ~/work/billing").assertDoesNotExist()
    }

    @Test fun `the terminal header shows the machine and the folder, and Copy works there too`() {
        rule.setContent {
            clipboard = LocalClipboardManager.current
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                TerminalContent(TerminalUi("build", Format.headerSub("Laptop", "/home/u/work/billing"), TermState.Live, agent = row("/home/u/work/billing").agent), TerminalCallbacks()) { }
            }
        }
        rule.onNodeWithText("Laptop \u00b7 ~/work/billing").performClick()
        rule.onNodeWithText("/home/u/work/billing").assertExists()
        rule.onNodeWithText("Copy").performClick()
        rule.waitForIdle()
        assertEquals("/home/u/work/billing", clipboard?.getText()?.text)
    }

    @Test fun `the terminal header has no folder line to tap without a folder`() {
        rule.setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { TerminalContent(TerminalUi("build", Format.headerSub("Laptop", ""), TermState.Live), TerminalCallbacks()) { } } }
        rule.onNodeWithText("Laptop").performClick()
        rule.waitForIdle()
        assertNull(clipboard)
        rule.onNodeWithText("Working folder").assertDoesNotExist()
    }
}