package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.ApprovalSamples
import dev.dickey.herdroid.backend.approval.Approvals
import dev.dickey.herdroid.backend.chat.AgentMsg
import dev.dickey.herdroid.backend.chat.ChatItem
import dev.dickey.herdroid.backend.chat.ToolCall
import dev.dickey.herdroid.backend.chat.ToolStatus
import dev.dickey.herdroid.backend.chat.UserMsg
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.agent.PeekCallbacks
import dev.dickey.herdroid.ui.agent.PeekContent
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.agents.RowActions
import dev.dickey.herdroid.ui.approval.ApprovalCard
import dev.dickey.herdroid.ui.approval.NOT_SURE
import dev.dickey.herdroid.ui.approval.ApprovalDetails
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class ApprovalShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val last = "The rounding is fixed. Next I'll add the test."
    private fun chat(step: String): List<ChatItem> = listOf(
        UserMsg("u1", "The billing tests fail on the rounding of tax. Can you fix it?", t0),
        AgentMsg("a1", last, t0 + 4_000),
        ToolCall("t1", "c1", "Bash", step, step, null, ToolStatus.Running, t0 + 5_000),
    )
    private fun ui(a: Approval?, step: String = ApprovalSamples.SCRIPT_ABOUT, agent: Agent = ApprovalSamples.agent(), draft: String = "") =
        AgentUi(AgentRow(agent, "Laptop"), a?.screen.orEmpty(), connected = true, draft = draft, nowMs = t0 + 60_000, chat = chat(step), showChat = true, zone = ZoneOffset.UTC, approval = a)

    @Test fun longScript() = with(rule) { shot("approval-script", loads = true) { AgentContent(ui(ApprovalSamples.script()), AgentCallbacks()) } }

    @Test fun longChain() = with(rule) { shot("approval-chain", loads = true) { AgentContent(ui(ApprovalSamples.chain(), ApprovalSamples.CHAIN_ABOUT), AgentCallbacks()) } }

    @Test fun shortCommand() = with(rule) { shot("approval-short", loads = true) { AgentContent(ui(ApprovalSamples.shortCommand(), "Run the tax tests"), AgentCallbacks()) } }

    @Test fun fileEdit() = with(rule) { shot("approval-edit", loads = true) { AgentContent(ui(ApprovalSamples.edit(), "Tax.kt"), AgentCallbacks()) } }

    @Test fun planWithThreeAnswers() = with(rule) { shot("approval-plan", loads = true) { AgentContent(ui(ApprovalSamples.plan(), "Plan"), AgentCallbacks()) } }

    @Test fun questionWithAnswers() { with(rule) {
        shot("approval-question", loads = true) { AgentContent(ui(ApprovalSamples.question(), "Ask", ApprovalSamples.agent("Claude needs your input", dev.dickey.herdroid.backend.BlockedKind.Question)), AgentCallbacks()) }
        onNodeWithText("In the database").assertIsDisplayed()
    } }

    @Test fun notCheckedOnTheScreen() = with(rule) {
        shot("approval-unsure", loads = true) { AgentContent(ui(Approvals.of(ApprovalSamples.agent(), "● Working on it", ApprovalSamples.scriptCalls())), AgentCallbacks()) }
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallPhone() { with(rule) {
        shot("approval-small", loads = true) { AgentContent(ui(ApprovalSamples.script()), AgentCallbacks()) }
        onNodeWithText(last).assertIsDisplayed()
        onNodeWithContentDescription("Approve").assertIsDisplayed()
    } }

    @Test @Config(qualifiers = "w393dp-h851dp-xxhdpi", fontScale = 1.5f) fun largeText() { with(rule) {
        shot("approval-large-text", loads = true) { AgentContent(ui(ApprovalSamples.script()), AgentCallbacks()) }
        onNodeWithText(last).assertIsDisplayed()
        onNodeWithContentDescription("Approve").assertIsDisplayed()
    } }

    @Test fun allOfIt() = with(rule) { shot("approval-all") { ApprovalDetails(ApprovalSamples.script(), true, {}, {}, {}) } }

    @Test fun peek() = with(rule) {
        val a = ApprovalSamples.script()
        shot("approval-peek") { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier) { PeekContent(AgentRow(ApprovalSamples.agent(), "Laptop"), a.screen.lines(), true, PeekCallbacks(), t0 + 60_000, a) } }
    }

    @Test fun list() = with(rule) {
        val rows = listOf(AgentRow(ApprovalSamples.agent(), "Laptop"), AgentRow(ApprovalSamples.agent().copy(id = "t2", name = "planner"), "Laptop"), AgentRow(ApprovalSamples.agent().copy(id = "t3", name = "tests"), "Laptop"), AgentRow(ApprovalSamples.agent().copy(id = "t4", name = "make"), "Laptop"))
        val asks = mapOf(rows[0].ref to ApprovalSamples.script(), rows[1].ref to ApprovalSamples.plan(), rows[2].ref to ApprovalSamples.shortCommand(), rows[3].ref to ApprovalSamples.plainQuestion())
        shot("approval-list") { AgentsContent(InboxView.of(rows, true, false), 4, t0 + 60_000, onOpen = {}, onAddMachine = {}, onDemo = {}, actions = RowActions({}, {}, {}), approvals = asks) }
        assertEquals(1, onAllNodesWithText("Approve").fetchSemanticsNodes().size)   // a plan has no plain yes, and nobody can be sure of the plain question: those open instead
        assertEquals(1, onAllNodesWithText("Review").fetchSemanticsNodes().size)   // the script is cut and has a risky line
        onNodeWithText("Program says: Run: make test").assertExists()
        Unit
    }

    @Test fun theAnswersAreButtonsWithTheirWords() { with(rule) {
        val got = mutableListOf<String>()
        setContent { HerdroidTheme { AgentContent(ui(ApprovalSamples.shortCommand()), AgentCallbacks(onApprove = { got += "yes" }, onDeny = { got += "no" }, onChoose = { got += it.text })) } }
        onNodeWithText("Yes, and don't ask again", substring = true).performClick()
        onNodeWithContentDescription("Approve").performClick(); onNodeWithContentDescription("Deny").performClick()
        assertEquals(listOf("Yes, and don't ask again for ./gradlew test commands in /home/user/work/billing", "yes", "no"), got)
    } }

    @Test fun reviewOpensTheAgentAndNothingApprovesIt() { with(rule) {
        val rows = listOf(AgentRow(ApprovalSamples.agent(), "Laptop"))
        val got = mutableListOf<String>()
        setContent { HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 1, t0 + 60_000, onOpen = { got += "open" }, onAddMachine = {}, onDemo = {}, onSwipeEnd = {},
            actions = RowActions({ got += "approve" }, { got += "deny" }, {}), approvals = mapOf(rows[0].ref to ApprovalSamples.script())) } }
        onNodeWithText("Approve").assertDoesNotExist()
        onNodeWithText("Review").performClick(); onNodeWithText("Deny").performClick()
        onNodeWithText("billing").performTouchInput { swipeRight() }
        waitForIdle()
        assertEquals(listOf("open", "deny"), got)
    } }

    @Test fun plainQuestion() = with(rule) {
        shot("approval-plain", loads = true) { AgentContent(ui(ApprovalSamples.plainQuestion(), "Run"), AgentCallbacks()) }
        onNodeWithText("Program says: Run: make test").assertDoesNotExist()   // behind More
        onNodeWithText("More").performClick(); waitForIdle()
        onNodeWithText("Program says: Run: make test").assertIsDisplayed()
        Unit
    }

    @Test fun notCertainHasNoApproveInTheList() { with(rule) {
        val rows = listOf(AgentRow(ApprovalSamples.agent(), "Laptop"))
        setContent { HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 1, t0 + 60_000, onOpen = {}, onAddMachine = {}, onDemo = {}, actions = RowActions({}, {}, {}), approvals = mapOf(rows[0].ref to ApprovalSamples.script().copy(certain = false))) } }
        onNodeWithText("May not be the current request").assertExists()
        onNodeWithText("Approve").assertDoesNotExist()
    } }

    @Test fun aTapJustAfterAChangeDoesNothing() { with(rule) {
        val now = androidx.compose.runtime.mutableStateOf(ApprovalSamples.shortCommand())
        var yes = 0
        setContent { HerdroidTheme { AgentContent(ui(now.value), AgentCallbacks(onApprove = { yes++ })) } }
        mainClock.autoAdvance = false
        now.value = ApprovalSamples.script()
        mainClock.advanceTimeBy(100)
        onNodeWithContentDescription("Approve").performClick()
        assertEquals(0, yes)
        mainClock.advanceTimeBy(1_000)
        onNodeWithContentDescription("Approve").performClick()
        assertEquals(1, yes)
    } }

    @Test fun aTapOpensAllOfIt() { with(rule) {
        setContent { HerdroidTheme { AgentContent(ui(ApprovalSamples.script()), AgentCallbacks()) } }
        onNodeWithText("More").performClick()
        waitForIdle()
        onNodeWithText("S=/tmp/work/0380/scratchpad").assertExists()   // the skipped setup is there too
    } }

    @Test fun theCardIsCompactAndMoreHoldsTheRest() { with(rule) {
        setContent { HerdroidTheme { AgentContent(ui(ApprovalSamples.script(), ApprovalSamples.SCRIPT_ABOUT), AgentCallbacks()) } }
        onNodeWithText("R=/home/user/work/billing").assertDoesNotExist()   // the code lines live in the sheet, not the card
        onNodeWithText("More").performClick()
        waitForIdle()
        onNodeWithText("R=/home/user/work/billing").assertExists()
    } }

    @Test fun compactCard() = with(rule) {
        shot("approval-compact", loads = true) { ApprovalCard(ApprovalSamples.script(), true, {}, {}, {}, keyboardOpen = false) }
        onNodeWithText(ApprovalSamples.SCRIPT_ABOUT).assertIsDisplayed()   // the agent's own description is the headline
        onNodeWithText("Hook: Destructive git command. User must confirm.").assertIsDisplayed()
        onNodeWithText("cat > \"\$S/TaxTest.kt\" <<'EOF'").assertIsDisplayed()   // the start of the command, small and muted
        onNodeWithText("git branch -D sample/tax").assertDoesNotExist()   // no code lines on the card
        onNodeWithContentDescription("Approve").assertIsDisplayed()
        onNodeWithText("More").assertExists()
        Unit
    }

    @Test fun foldedWithTheKeyboard() = with(rule) {
        shot("approval-folded", loads = true) { ApprovalCard(ApprovalSamples.script(), true, {}, {}, {}, keyboardOpen = true) }
        onNodeWithText(ApprovalSamples.SCRIPT_ABOUT).assertExists()
        onNodeWithText("Hook: Destructive git command. User must confirm.").assertDoesNotExist()
        onNodeWithContentDescription("Approve").assertIsDisplayed()
        onNodeWithContentDescription("Deny").assertIsDisplayed()
        Unit
    }

    @Test fun theCardSaysTheRiskWhenNoHookAsks() { with(rule) {
        val a = Approvals.of(ApprovalSamples.agent(), ApprovalSamples.dialog("Bash command", listOf("git push --force origin main", "Push it")), ApprovalSamples.calls("Bash", "command" to "git push --force origin main", "description" to "Push it"))
        setContent { HerdroidTheme { ApprovalCard(a, true, {}, {}, {}, keyboardOpen = false) } }
        onNodeWithText("Push it").assertIsDisplayed()   // the agent's words, not "Force push"
        onNodeWithText("Force push").assertIsDisplayed()
        onNodeWithText("git push --force origin main").assertIsDisplayed()
        Unit
    } }

    @Test fun tappingMoreOnTheCardOpensAllOfIt() { with(rule) {
        setContent { HerdroidTheme { ApprovalCard(ApprovalSamples.script(), true, {}, {}, {}, keyboardOpen = false) } }
        onNodeWithText("More").performClick()
        waitForIdle()
        onNodeWithText(ApprovalSamples.HOOK, substring = true).assertExists()   // the hook's own words
        onNodeWithText("git branch -D sample/tax").assertExists()
        Unit
    } }

    @Test fun foldedStillSaysWhenItMayBeStale() = with(rule) {
        setContent { HerdroidTheme { ApprovalCard(ApprovalSamples.script().copy(certain = false), true, {}, {}, {}, keyboardOpen = true) } }
        onNodeWithText(NOT_SURE).assertIsDisplayed()
        Unit
    }

    @Test fun theBoxTakesTextWhileACardShows() = with(rule) {
        val draft = androidx.compose.runtime.mutableStateOf("")
        setContent { HerdroidTheme { AgentContent(ui(ApprovalSamples.script(), draft = draft.value), AgentCallbacks(reply = dev.dickey.herdroid.ui.reply.ComposerCallbacks(onDraft = { draft.value = it }))) } }
        onNodeWithContentDescription("Message agent").performTextInput("keep going")
        onNodeWithText("keep going").assertIsDisplayed()
        onNodeWithContentDescription("Approve").assertIsDisplayed()   // and the card is still there to answer
        Unit
    }

    @Test fun terminal() = with(rule) {
        shot("approval-terminal") {
            dev.dickey.herdroid.ui.terminal.TerminalContent(
                dev.dickey.herdroid.ui.terminal.TerminalUi("billing", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = ApprovalSamples.agent(), canSwitch = true, approval = ApprovalSamples.script()),
                dev.dickey.herdroid.ui.terminal.TerminalCallbacks(),
            ) {}
        }
    }
}
