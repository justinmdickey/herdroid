package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.notify.MuteFor
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.PeekCallbacks
import dev.dickey.herdroid.ui.agent.PeekContent
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.components.LocalMuted
import dev.dickey.herdroid.ui.settings.AlertSections
import dev.dickey.herdroid.ui.settings.MachineAlerts
import dev.dickey.herdroid.ui.settings.SettingsCallbacks
import dev.dickey.herdroid.ui.settings.SettingsUi
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class MutedTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()
    private val t0 = 1_800_000_000_000L
    private fun row(id: String, name: String, state: AgentState, pinned: Boolean = false) =
        AgentRow(Agent("m", id, name, "Checking the build", state = state, sinceMs = t0, turn = 2, seen = 2, seenSync = true, pinned = pinned, pinSync = true), "Laptop")
    private val rows = listOf(row("t1", "build", AgentState.Blocked), row("t2", "docs", AgentState.Working, pinned = true), row("t3", "infra", AgentState.Idle))

    @Test fun `a muted agent has the mark in the list and still counts`() = with(rule) {
        shot("agents-muted") {
            CompositionLocalProvider(LocalMuted provides setOf(rows[0].ref, rows[1].ref)) {
                AgentsContent(InboxView.of(rows, true, false), 1, t0 + 60_000, onOpen = {}, onAddMachine = {}, onDemo = {})
            }
        }
        onAllNodesWithContentDescription("Muted").assertCountEquals(2)
        onNodeWithText("Agents · 1 waiting").assertExists(); Unit
    }

    @Test fun `Mute asks how long, a muted one is unmuted with one tap`() { with(rule) {
        var muted by mutableStateOf(false)
        val got = ArrayList<MuteFor?>()
        setContent { HerdroidTheme { CompositionLocalProvider(LocalMuted provides if (muted) setOf(rows[2].ref) else emptySet()) {
            PeekContent(rows[2], listOf("done"), connected = false, PeekCallbacks(onMute = { got += it }), t0)
        } } }
        onNodeWithContentDescription("Mute").performClick()
        onNodeWithText("8 hours").performClick()
        muted = true; waitForIdle()
        onNodeWithContentDescription("Unmute").performClick()
        assertEquals(listOf(MuteFor.EightHours, null), got)
    } }

    @Test fun `five actions fit a narrow phone`() = with(rule) {
        shot("peek-muted") {
            Box(Modifier.width(360.dp).fillMaxSize()) {
                CompositionLocalProvider(LocalMuted provides setOf(rows[2].ref)) { PeekContent(rows[2], listOf("● All tests pass"), true, PeekCallbacks(), t0) }
            }
        }
        onNodeWithText("Unread").assertExists()
        val ends = listOf("Mark unread", "Pin", "Unmute", "Rename", "End").map { onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
        assertTrue(ends.zipWithNext().all { (l, r) -> l.right <= r.left + 0.5.dp }); assertTrue(ends.last().right <= 360.dp)
        assertTrue(ends.all { it.right - it.left >= 48.dp })
    }

    @Test fun `each machine has its own alert switch`() = with(rule) {
        val got = ArrayList<String>()
        val ui = SettingsUi(showAll = false, theme = ThemeMode.Dark, version = "0.1.0", update = UpdateState.Idle, alertMachines = listOf(MachineAlerts("a", "Laptop", true), MachineAlerts("b", "Server", false)))
        shot("settings-alerts") { androidx.compose.foundation.layout.Column { AlertSections(ui, SettingsCallbacks(onMachineAlerts = { id, on -> got += "$id $on" }, onTestAlert = { got += "test" }, onAlertSound = { got += "sound" })) } }
        onNodeWithText("Server").performClick(); onNodeWithText("Laptop").performClick()
        onNodeWithText("Send test alert").performClick(); onNodeWithText("Sound and vibration").performClick()
        assertEquals(listOf("b true", "a false", "test", "sound"), got)
    }

    @Test fun `one machine needs no switch of its own unless it is off`() { with(rule) {
        var on by mutableStateOf(true)
        setContent { HerdroidTheme { androidx.compose.foundation.layout.Column { AlertSections(SettingsUi(showAll = false, theme = ThemeMode.Dark, version = "1", update = UpdateState.Idle, alertMachines = listOf(MachineAlerts("a", "Laptop", on))), SettingsCallbacks()) } } }
        onNodeWithText("Laptop").assertDoesNotExist()
        on = false; waitForIdle(); onNodeWithText("Laptop").assertExists()
    } }
}
