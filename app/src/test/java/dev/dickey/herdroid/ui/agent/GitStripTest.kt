package dev.dickey.herdroid.ui.agent

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.approval.ApprovalSamples
import dev.dickey.herdroid.ui.approval.answersShown
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.components.StripFit
import dev.dickey.herdroid.ui.components.stripFit
import dev.dickey.herdroid.ui.components.stripSpeech
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The git strip above the reply box: pictures in both themes, the tap, the hidden line and its spoken words. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class GitStripTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    // The demo stamps its agents with the real clock; the picture needs a fixed age.
    private fun ui(git: GitInfo?, latency: Long? = null) = AgentUi(
        AgentRow(DemoBackend("demo-a").agents.value.first().copy(sinceMs = 1_800_000_060_000L - 120_000), "Laptop"), "● Working\n", true, "",
        nowMs = 1_800_000_060_000L, canChanges = true, git = git, latency = latency,
    )

    /** How many nodes on screen carry a content description containing [desc]. */
    private fun linesSaying(desc: String) = rule
        .onAllNodes(SemanticsMatcher("says '$desc'") { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { d -> d.contains(desc) } })
        .fetchSemanticsNodes().size

    @Test fun clean() = with(rule) { shot("agent-git-clean") { AgentContent(ui(GitInfo("main")), AgentCallbacks()) } }

    @Test fun dirty() = with(rule) {
        shot("agent-git-dirty") { AgentContent(ui(GitInfo("feature/refunds", 3, 61, 9), 143), AgentCallbacks()) }
    }

    @Test @Config(qualifiers = "w393dp-h851dp-xxhdpi", fontScale = 2f) fun longBranchAtFontScaleTwo() = with(rule) {
        shot("agent-git-long-branch") { AgentContent(ui(GitInfo("feat/a-very-long-branch-name-that-goes-on-and-on", 12, 900, 40), 21), AgentCallbacks()) }
    }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f) fun smallScreenAndBigText() = with(rule) {
        shot("agent-git-narrow") { AgentContent(ui(GitInfo("main", 3, 61, 9), 14), AgentCallbacks()) }
    }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun hugeNumbersOnASmallScreen() = with(rule) {
        shot("agent-git-huge") { AgentContent(ui(GitInfo("feat/a-very-long-branch-name-that-goes-on-and-on", 1234, 56789, 12345), 143), AgentCallbacks()) }
    }

    @Test fun `the line says itself in plain words`() {
        assertEquals("On branch main. Opens the changes.", stripSpeech(GitInfo("main"), null))
        assertEquals("Detached head. Opens the changes.", stripSpeech(GitInfo("detached"), null))
        assertEquals("Detached head at 1a2b3c4. Opens the changes.", stripSpeech(GitInfo("detached at 1a2b3c4"), null))
        assertEquals("On branch main, 1 file changed. Opens the changes.", stripSpeech(GitInfo("main", 1), null))
        assertEquals(
            "On branch main, 3 files changed, 61 lines added, 9 lines removed, 14 milliseconds to the machine. Opens the changes.",
            stripSpeech(GitInfo("main", 3, 61, 9), 14),
        )
    }

    @Test fun `tapping the line opens the changes`() {
        val got = ArrayList<String>()
        rule.setContent { HerdroidTheme { AgentContent(ui(GitInfo("main", 3, 61, 9), 14), AgentCallbacks(onChanges = { got += "changes" })) } }
        rule.onNodeWithContentDescription(stripSpeech(GitInfo("main", 3, 61, 9), 14L)).assertIsDisplayed().performClick()
        assertEquals(listOf("changes"), got)
    }

    @Test fun `the machine time goes first, then the word changed may be cut`() {
        assertEquals(StripFit.All, stripFit(300.dp, 100.dp, 60.dp, 50.dp))
        assertEquals(StripFit.NoMs, stripFit(170.dp, 100.dp, 60.dp, 50.dp))
        assertEquals(StripFit.CutChanged, stripFit(150.dp, 100.dp, 60.dp, 50.dp))
        assertEquals(StripFit.All, stripFit(300.dp, 0.dp, 0.dp, 0.dp))
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallScreenWithAnswersLeavesTheLineOut() = with(rule) {
        val approval = ApprovalSamples.script()
        assertTrue(answersShown(approval))
        rule.setContent { HerdroidTheme { AgentContent(ui(GitInfo("main", 3, 61, 9), 14).copy(approval = approval), AgentCallbacks()) } }
        assertEquals(0, linesSaying(stripSpeech(GitInfo("main", 3, 61, 9), 14L)))
    }

    @Test fun `the line stays when the screen is roomy and an agent waits`() = with(rule) {
        val approval = ApprovalSamples.script()
        rule.setContent { HerdroidTheme { AgentContent(ui(GitInfo("main", 3, 61, 9), 14).copy(approval = approval), AgentCallbacks()) } }
        assertEquals(1, linesSaying(stripSpeech(GitInfo("main", 3, 61, 9), 14L)))
    }

    @Test fun `no data hides the whole line, with or without a latency`() {
        rule.setContent { HerdroidTheme { AgentContent(ui(null, 14), AgentCallbacks()) } }
        assertEquals(0, linesSaying(stripSpeech(GitInfo("main", 3, 61, 9), 14L)))
        assertEquals(0, linesSaying(stripSpeech(GitInfo("main"), null)))
    }

    @Test fun `the machine time stays off while the machine is offline`() {
        rule.setContent { HerdroidTheme { AgentContent(ui(GitInfo("main", 3, 61, 9), 14).copy(connected = false), AgentCallbacks()) } }
        rule.onNodeWithContentDescription(stripSpeech(GitInfo("main", 3, 61, 9), null)).assertIsDisplayed()
        assertEquals(0, linesSaying(stripSpeech(GitInfo("main", 3, 61, 9), 14L)))
    }
}