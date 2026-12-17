package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentProgram
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agents.AgentCard
import dev.dickey.herdroid.ui.agents.OtherCard
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.theme.TextMuted
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class LogoShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L

    @OptIn(ExperimentalLayoutApi::class)
    @Test fun everyLogo() = with(rule) {
        shot("logos") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Every logo, by program name", color = TextMuted, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgentProgram.entries.forEach { p -> AgentLogo(Agent("m", "t", "x", app = p.name.lowercase().let { n -> if (p == AgentProgram.Shell) "bash" else if (p == AgentProgram.Omp) "omp" else if (p == AgentProgram.DeepSeekHarness) "dsh-tui" else n }), size = 44.dp) }
                    AgentLogo(Agent("m", "t", "x", app = "unknown-tool"), size = 44.dp)
                }
                Text("Working with a ring, blocked and failed with a dot", color = TextMuted, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgentLogo(Agent("m", "t", "x", app = "claude-code", state = AgentState.Working), size = 40.dp)
                    AgentLogo(Agent("m", "t", "x", app = "claude-code", state = AgentState.Working, progress = 65), size = 40.dp)
                    AgentLogo(Agent("m", "t", "x", app = "codex", state = AgentState.Blocked), size = 44.dp)
                    AgentLogo(Agent("m", "t", "x", app = "gemini", state = AgentState.Error), size = 44.dp)
                    AgentLogo(Agent("m", "t", "x", app = "pi", state = AgentState.Done, seenSync = true, turn = 2, seen = 1), size = 44.dp)
                    AgentLogo(Agent("m", "t", "x", app = "opencode", state = AgentState.Idle), size = 44.dp)
                }
            }
        }
    }

    @Test fun cards() = with(rule) {
        fun row(id: String, app: String, state: AgentState, task: String, progress: Int? = null, program: String = "") =
            AgentRow(Agent("m", id, "$app-$id", task, app, state = state, sinceMs = now - 120_000, progress = progress, program = program, message = if (state == AgentState.Blocked) "Run: rm -rf build/" else ""), "Laptop")
        shot("agent-cards") {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AgentCard(row("1", "claude-code", AgentState.Blocked, "Migrate billing"), now) {}
                AgentCard(row("2", "codex", AgentState.Working, "Fix the flaky login test", progress = 60), now) {}
                AgentCard(row("3", "pi", AgentState.Working, "Write the install guide"), now) {}
                AgentCard(row("4", "gemini", AgentState.Idle, "Waiting for a task"), now) {}
                OtherCard(AgentRow(Agent("m", "5", "bash", "user@laptop: ~/src", state = AgentState.None, program = "bash"), "Laptop"), "$ git status") {}
                OtherCard(AgentRow(Agent("m", "6", "editor", "notes.md", state = AgentState.None, program = "vim"), "Server"), null) {}
                OtherCard(AgentRow(Agent("m", "7", "build", "make", state = AgentState.None, program = "make"), "Server"), "Compiling") {}
            }
        }
    }
}
