package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.machines.MachinesContent
import dev.dickey.herdroid.ui.settings.KeyContent
import dev.dickey.herdroid.ui.settings.SettingsCallbacks
import dev.dickey.herdroid.ui.settings.SettingsContent
import dev.dickey.herdroid.ui.settings.SettingsUi
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.update.UpdateState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class ScreensShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val now = t0 + 5 * 60_000
    private fun demoRows(): List<AgentRow> =
        DemoBackend("demo-a") { t0 }.agents.value.map { AgentRow(it, "Laptop") } + DemoBackend("demo-b") { t0 }.agents.value.map { AgentRow(it, "Server") }

    private val screenText = "● Editing build config\n\n  Bash(rm -rf build/)\n\n  Do you want to proceed?\n  ❯ 1. Yes\n    2. Yes, and don't ask again\n    3. No, and tell Claude what to do differently (esc)\n"

    @Test fun agents() = with(rule) {
        val rows = AgentSort.inbox(demoRows(), false)
        shot("agents") { AgentsContent(rows, AgentSort.needsYou(rows), now, hasMachines = true, onOpen = {}, onAddMachine = {}, onDemo = {}) }
    }

    @Test fun agentsEmpty() = with(rule) {
        shot("agents-empty") { AgentsContent(emptyList(), 0, now, hasMachines = false, onOpen = {}, onAddMachine = {}, onDemo = {}) }
    }

    @Test fun agentBlocked() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        shot("agent") { AgentContent(AgentUi(row, screenText, connected = true, draft = "", nowMs = now), AgentCallbacks()) }
    }

    @Test fun agentGuard() = with(rule) {
        val row = demoRows().first { it.agent.kind == BlockedKind.Question }
        shot("agent-guard") {
            AgentContent(AgentUi(row, "Which region should the bucket use?\n  eu-west-1 or us-east-1?\n", true, "use eu-west-1", "Waiting on an answer. Send anyway?", needsForce = true, nowMs = now), AgentCallbacks())
        }
    }

    @Test fun agentOffline() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Working }
        shot("agent-offline") { AgentContent(AgentUi(row, "● Reading docs/install.md\n", connected = false, draft = "", nowMs = now), AgentCallbacks()) }
    }

    @Test fun machines() = with(rule) {
        val ms = listOf(
            Machine("a", "Laptop", "laptop.example", username = "me"),
            Machine("b", "Server", "server.example", 2222, "root"),
            Machine("c", "Build box", "build.example", username = "ci"),
            Machine("d", "Old NAS", "nas.example", username = "admin"),
        )
        val st = mapOf(
            "a" to MachineStatus(LinkState.Connected, latencyMs = 14),
            "b" to MachineStatus(LinkState.Reconnecting, detail = "connection closed"),
            "c" to MachineStatus(LinkState.NeedsTrust),
            "d" to MachineStatus(LinkState.AuthFailed),
        )
        shot("machines") { MachinesContent(ms, st, onOpen = {}, onAdd = {}, onExitDemo = null) }
    }

    @Test fun machinesEmpty() = with(rule) {
        shot("machines-empty") { MachinesContent(emptyList(), emptyMap(), onOpen = {}, onAdd = {}, onExitDemo = null) }
    }

    @Test fun settings() = with(rule) {
        shot("settings") { SettingsContent(SettingsUi(showAll = false, theme = ThemeMode.Dark, version = "0.1.0", update = UpdateState.Idle), SettingsCallbacks()) }
    }

    @Test fun key() = with(rule) {
        shot("key") { KeyContent("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPL herdroid", {}, {}, {}, {}, {}) }
    }
}
