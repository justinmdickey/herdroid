package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import dev.dickey.herdroid.ui.theme.Background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import org.junit.Assert.assertEquals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.InboxView
import dev.dickey.herdroid.backend.NewSessionForm
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.ui.newsession.MachineChoice
import dev.dickey.herdroid.ui.newsession.NewSessionCallbacks
import dev.dickey.herdroid.ui.newsession.NewSessionContent
import dev.dickey.herdroid.ui.newsession.NewSessionUi
import dev.dickey.herdroid.backend.AgentSort
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.agents.AgentsContent
import dev.dickey.herdroid.ui.machines.MachinesContent
import dev.dickey.herdroid.ui.settings.AddKeyDialog
import dev.dickey.herdroid.ui.settings.KeyContent
import dev.dickey.herdroid.ui.settings.QuickKeyList
import dev.dickey.herdroid.ui.settings.QuickKeysCallbacks
import dev.dickey.herdroid.ui.settings.QuickKeysContent
import dev.dickey.herdroid.ui.settings.QuickKeysUi
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.settings.SettingsCallbacks
import dev.dickey.herdroid.ui.settings.SettingsContent
import dev.dickey.herdroid.ui.settings.SettingsUi
import dev.dickey.herdroid.ui.theme.TerminalLook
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

    private fun quiet(id: String, name: String, machine: String, task: String = "", live: Boolean = true) =
        AgentRow(Agent("m", id, name, task, state = AgentState.None, live = live), machine)

    @Test fun agents() = with(rule) {
        val rows = demoRows()
        shot("agents") { AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {}) }
    }

    @Test fun agentsWithErrorLine() = with(rule) {
        val rows = listOf(
            AgentRow(Agent("m", "e1", "migrate", "Running migration", app = "claude-code", state = AgentState.Error, message = "Error: connect ECONNREFUSED 127.0.0.1:5432", sinceMs = t0), "Laptop"),
            AgentRow(Agent("m", "e2", "build", "Compiling", app = "codex", state = AgentState.Error, sinceMs = t0), "Server"),
        ) + demoRows().take(1)
        shot("agents-error-line") { AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {}) }
    }

    @Test fun agentsWithQuietTerminals() = with(rule) {
        val rows = demoRows() + quiet("t8", "bash", "Laptop", "user@laptop: ~/src") + quiet("t9", "build", "Server")
        val previews = mapOf(AgentRef("m", "t8").encode() to "$ git status", AgentRef("m", "t9").encode() to "Compiling herdroid v0.1.0")
        shot("agents-quiet") { AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = false), AgentSort.needsYou(rows), now, previews = previews, onOpen = {}, onAddMachine = {}, onDemo = {}, onNewSession = {}) }
    }

    @Test fun agentsByFolder() = with(rule) {
        val rows = demoRows()
        val git = mapOf(
            "demo-a|~/work/app" to dev.dickey.herdroid.backend.GitInfo("release-2.1", 5, 142, 38),
            "demo-a|~/work/billing" to dev.dickey.herdroid.backend.GitInfo("main", 3, 61, 9),
            "demo-b|~/infra" to dev.dickey.herdroid.backend.GitInfo("main"),
        )
        shot("agents-by-folder") {
            AgentsContent(InboxView.of(rows, true, false, dev.dickey.herdroid.backend.SortMode.Folder), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {},
                sort = dev.dickey.herdroid.backend.SortMode.Folder, onSort = {}, git = git, folded = setOf("demo-a|~/work/docs"), onFold = {})
        }
    }

    @Test fun agentsActFromTheList() = with(rule) {
        val rows = demoRows()
        shot("agents-actions") {
            AgentsContent(InboxView.of(rows, true, false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {},
                actions = dev.dickey.herdroid.ui.agents.RowActions({}, {}, {}))
        }
    }

    @Test fun listButtonsAndSwipeAnswer() { with(rule) {
        val rows = demoRows()
        val got = mutableListOf<String>()
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 0, now, onOpen = { got += "open" }, onAddMachine = {}, onDemo = {},
            onSwipeEnd = {}, actions = dev.dickey.herdroid.ui.agents.RowActions({ got += "approve:" + it.agent.name }, { got += "deny:" + it.agent.name }, { got += "reply:" + it.agent.name })) } }
        onAllNodesWithText("Approve")[0].performClick()
        onAllNodesWithText("Deny")[0].performClick()
        onAllNodesWithText("Reply")[0].performClick()
        // The first buttons on screen are the open helper's ("publish", under "release" at the top); buttons never open the card.
        assertEquals(listOf("approve:publish", "deny:publish", "reply:infra"), got)
        // The second waiting card ("api-refactor") sits below the fold on a phone: its buttons need scrolling into view first.
        waitForIdle()
        got.clear()
        onNodeWithText("api-refactor").performScrollTo()
        waitForIdle()
        onAllNodesWithText("Approve")[1].performClick()
        onAllNodesWithText("Deny")[1].performClick()
        assertEquals(listOf("approve:api-refactor", "deny:api-refactor"), got)
        got.clear()
        onNodeWithText("api-refactor").performTouchInput { swipeRight() }
        waitForIdle()
        assertEquals(listOf("approve:api-refactor"), got)
        onNodeWithText("infra").performTouchInput { swipeRight() }   // a question cannot be approved by swiping
        waitForIdle()
        assertEquals(listOf("approve:api-refactor"), got)
    } }

    @Test fun nextWaitingPill() = with(rule) {
        val rows = demoRows()
        val s = dev.dickey.herdroid.ui.agent.NextWaitingState(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { rows }, showMs = 600_000)
        s.after(AgentRef("demo-a", "t1"))
        shot("next-pill") { androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom) { dev.dickey.herdroid.ui.agent.NextPill(s, onHop = {}) } }
        s.after(AgentRef("demo-a", "t1")); s.dismiss()
    }

    /** The row stops asking for approval the moment it is approved: its swipe anchor must not vanish under the finger (it crashed on the emulator). */
    @Test fun swipeApproveSurvivesTheRowChangingState() { with(rule) {
        var rows by androidx.compose.runtime.mutableStateOf(demoRows())
        var approved = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onSwipeEnd = {},
            actions = dev.dickey.herdroid.ui.agents.RowActions({ r -> approved++; rows = rows.map { if (it.ref == r.ref) it.copy(agent = it.agent.copy(state = AgentState.Working, kind = null)) else it } }, {}, {})) } }
        onNodeWithText("api-refactor").performTouchInput { swipeRight() }
        waitForIdle()
        assertEquals(1, approved)
    } }

    @Test fun agentsWithChips() = with(rule) {
        val rows = demoRows()
        shot("agents-chips") {
            AgentsContent(InboxView.of(rows, true, false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {}, onNewSession = {},
                canFilter = true, onFilter = {}, machines = listOf(dev.dickey.herdroid.ui.agents.MachineChip("demo-a", "Laptop"), dev.dickey.herdroid.ui.agents.MachineChip("demo-b", "Server")),
                filter = dev.dickey.herdroid.ui.agents.AgentFilter(needsYouOnly = true), sort = dev.dickey.herdroid.backend.SortMode.Priority, onSort = {})
        }
    }

    @Test fun agentsSearching() = with(rule) {
        val rows = demoRows().filter { it.agent.name.contains("api") }
        shot("agents-search") {
            AgentsContent(InboxView.of(rows, true, false), 1, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onNewSession = {},
                canFilter = true, onFilter = {}, filter = dev.dickey.herdroid.ui.agents.AgentFilter(query = "api"))
        }
    }

    @Test fun agentsEmpty() = with(rule) {
        shot("agents-empty") { AgentsContent(InboxView.NoMachines, 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}) }
    }

    @Test fun agentsNoSessions() = with(rule) {
        shot("agents-no-sessions") { AgentsContent(InboxView.Empty, 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onNewSession = {}) }
    }

    @Test fun emptyStateExplainsAndOffersNewSession() = with(rule) {
        var started = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.Empty, 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onNewSession = { started++ }) } }
        onNodeWithText("No sessions yet").assertExists()
        onNodeWithText("Start a shell or an agent", substring = true).assertExists()
        onNodeWithText("New session").performClick()
        assertEquals(1, started)
    }

    @Test fun quietTerminalOpensAndShowsItsLastLine() = with(rule) {
        var opened: AgentRef? = null
        val rows = listOf(quiet("t8", "bash", "Laptop"))
        val previews = mapOf(AgentRef("m", "t8").encode() to "$ make test")
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 0, now, previews = previews, onOpen = { opened = it }, onAddMachine = {}, onDemo = {}) } }
        onNodeWithText("Other terminals").assertExists()
        onNodeWithText("$ make test").assertExists()
        onNodeWithText("bash").performClick()
        assertEquals(AgentRef("m", "t8"), opened)
    }

    private val probe = HostProbe("/home/me", listOf("claude", "pi"))
    private val two = listOf(MachineChoice("a", "Laptop"), MachineChoice("b", "Server"))

    @Test fun newSession() = with(rule) {
        shot("new-session") {
            NewSessionContent(
                NewSessionUi(two, "a", probe, listOf(StartTemplate("reviewer", "Read-only review")), form = NewSessionForm("claude", "/home/me/work/billing"), recents = listOf("/home/me/work/billing", "/home/me/work/app", "/home/me/infra")),
                NewSessionCallbacks(),
            )
        }
    }

    @Test fun composeSheetHasAMic() = with(rule) {
        val draft = androidx.compose.runtime.mutableStateOf("Review the diff and tell me what worries you.")
        shot("compose-mic") {
            val editor = androidx.compose.runtime.remember(draft) {
                dev.dickey.herdroid.ui.reply.ComposeEditor({ draft.value }, { draft.value = it })
            }
            val mic = androidx.compose.runtime.remember {
                dev.dickey.herdroid.voice.VoiceInput(dev.dickey.herdroid.voice.MicUi(), null, {}, {})
            }
            dev.dickey.herdroid.ui.reply.ComposeSheetContent(
                "Reply", editor, true, false, null, false, mic = mic,
                onPaste = { null }, onSend = {}, onSendAnyway = {}, onDismissNotice = {}, onClose = {},
            )
        }
    }

    private fun agents(n: Int) = HostProbe("/home/me", HostProbe.KNOWN.take(n))

    @Test fun newSessionThreeAgentsFewFolders() = with(rule) {
        shot("new-session-3-agents") {
            NewSessionContent(NewSessionUi(two, "a", agents(3), form = NewSessionForm("claude", "/home/me/work/billing"), recents = listOf("/home/me/work/billing")), NewSessionCallbacks())
        }
    }

    @Test fun newSessionFifteenAgentsManyFolders() = with(rule) {
        val dirs = (1..20).map { "/home/me/work/project-$it" }
        shot("new-session-15-agents") {
            NewSessionContent(
                NewSessionUi(two, "a", agents(15), form = NewSessionForm("pi", dirs[2]), recents = dirs, pinned = setOf(dirs[0]), uses = mapOf("pi" to 4, "hermes" to 2)),
                NewSessionCallbacks(),
            )
        }
    }

    @Test fun newSessionIsAsTallWithThreeAgentsAsWithFifteenAndEmptyStates() = with(rule) {
        var ui by androidx.compose.runtime.mutableStateOf(NewSessionUi(two, "a", agents(3), form = NewSessionForm("claude", "/home/me/a"), recents = listOf("/home/me/a")))
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { Box(Modifier.fillMaxSize().background(Background)) { NewSessionContent(ui, NewSessionCallbacks()) } } }
        fun height() = onNodeWithTag("newSession").fetchSemanticsNode().size.height
        val h3 = height()
        ui = ui.copy(probe = agents(15), recents = (1..20).map { "/home/me/p$it" })
        waitForIdle(); assertEquals(h3, height())
        ui = ui.copy(probe = agents(0), recents = emptyList(), form = NewSessionForm())
        waitForIdle(); assertEquals(h3, height())
        ui = ui.copy(probe = null, error = "Could not start: no such folder")
        waitForIdle(); assertEquals(h3, height())
        // two machines (the picker row) and three, one with a long name: the same height
        ui = ui.copy(machines = two + MachineChoice("c", "A machine with a rather long name"), probe = agents(15))
        waitForIdle(); onNodeWithText("Server").assertExists(); assertEquals(h3, height())
        ui = ui.copy(probe = agents(15), form = NewSessionForm("pi", "/nowhere/typed"), error = null)   // the typed-folder field opens inside the list
        waitForIdle(); assertEquals(h3, height())
    }

    @Test fun newSessionContinueIsGreyNotHiddenAndStartsTheLastConversation() = with(rule) {
        var form = NewSessionForm("claude", "/home/me/work/billing"); var continued = 0
        setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                NewSessionContent(NewSessionUi(two, "a", probe, form = form, recents = listOf("/home/me/work/billing")), NewSessionCallbacks(onContinue = { continued++ }))
            }
        }
        onNodeWithText("Continue").assertIsEnabled().performClick(); assertEquals(1, continued)
        onNodeWithText("Start claude in ~/work/billing").assertExists(); Unit
    }

    @Test fun newSessionContinueIsGreyForAShell() = with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { NewSessionContent(NewSessionUi(two, "a", probe, form = NewSessionForm("", "")), NewSessionCallbacks()) } }
        onNodeWithText("Continue").assertExists().assertIsNotEnabled(); Unit
    }

    @Test fun newSessionLongPressContinueListsEarlierConversationsAndPicksOne() = with(rule) {
        val past = (1..10).map { dev.dickey.herdroid.backend.PastSession("id$it", "Conversation number $it", now - it * 60_000L) }
        var picked = ""; var continued = 0
        setContent {
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                NewSessionContent(
                    NewSessionUi(two, "a", probe, form = NewSessionForm("claude", "/home/me/a"), recents = listOf("/home/me/a"), past = past, nowMs = now),
                    NewSessionCallbacks(onContinue = { continued++ }, onContinueSession = { picked = it.id }),
                )
            }
        }
        onNodeWithText("Continue").performTouchInput { longClick() }
        onNodeWithText("Earlier conversations").assertExists()
        onNodeWithText("Search").assertExists()   // more than eight
        onNodeWithText("Conversation number 4").performClick()
        assertEquals("id4", picked); assertEquals(0, continued); Unit
    }

    @Test fun newSessionPinTogglesAFolder() = with(rule) {
        val pinned = mutableListOf<String>()
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { NewSessionContent(NewSessionUi(two, "a", probe, recents = listOf("/home/me/a")), NewSessionCallbacks(onPin = { pinned += it })) } }
        onNodeWithContentDescription("Pin").performClick()
        assertEquals(listOf("/home/me/a"), pinned); Unit
    }

    @Test fun newSessionQuickPicksFillTheCommandAndStartFires() = with(rule) {
        var form = NewSessionForm(); var started = 0; var machine = ""
        setContent {
            var f by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(form) }
            dev.dickey.herdroid.ui.theme.HerdroidTheme {
                NewSessionContent(NewSessionUi(two, "a", probe, form = f), NewSessionCallbacks(onMachine = { machine = it }, onForm = { f = it; form = it }, onStart = { started++ }))
            }
        }
        onNodeWithText("claude").performClick()
        assertEquals("claude", form.text)
        onNodeWithText("Server").performClick(); assertEquals("b", machine)
        onNodeWithText("Start claude in ~", substring = true).performClick(); assertEquals(1, started)
    }

    @Test fun newSessionWithOneMachineSkipsThePickerAndNoneSaysSo() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { NewSessionContent(NewSessionUi(listOf(MachineChoice("a", "Laptop")), "a", probe), NewSessionCallbacks()) } }
        onNodeWithText("Laptop").assertDoesNotExist()   // one machine: no machine chips
        onNodeWithText("Folder").assertExists()
    } }

    @Test fun newSessionKnownAgentAndFolderIsTwoTaps() = with(rule) {
        var started = 0; var form = NewSessionForm("pi", "/home/me/work/billing")
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { NewSessionContent(NewSessionUi(two, "a", probe, form = form, recents = listOf("/home/me/work/billing")), NewSessionCallbacks(onStart = { started++ })) } }
        onNodeWithText("Start pi in ~/work/billing").performClick()   // the sheet opened preselected: this is the second tap
        assertEquals(1, started)
    }

    @Test fun newSessionNoMachineConnected() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { NewSessionContent(NewSessionUi(emptyList(), null, null), NewSessionCallbacks()) } }
        onNodeWithText("No machine is connected", substring = true).assertExists()
    } }

    @Test fun agentMenuOffersRenameAndEnd() { with(rule) {
        val row = demoRows().first()
        var renamed = 0; var ended = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row, "x", connected = true, draft = "", nowMs = now), AgentCallbacks(onRename = { renamed++ }, onEnd = { ended++ })) } }
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Rename").performClick(); assertEquals(1, renamed)
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("End session").performClick(); assertEquals(1, ended)
    } }

    /** A core terminal of the kind "Keep after restart" is about: [keep] the server's current value, [keepSync] the server can do it. */
    private fun keepRow(keep: Boolean, live: Boolean = true, keepSync: Boolean = true) =
        AgentRow(Agent("m", "t9", "build", "Watch the build", "claude-code", "~/w", AgentState.Working, sinceMs = now - 60_000, keep = keep, keepSync = keepSync, live = live), "Laptop")

    /** Like [Shots.shot], but [clicks] runs once on the composed screen before the captures: for an open menu. */
    private fun ComposeRule.shotOpened(name: String, clicks: ComposeRule.() -> Unit, content: @Composable (() -> Unit)) {
        dev.dickey.herdroid.ui.theme.ThemeState.set(ThemeMode.Dark)
        dev.dickey.herdroid.ui.theme.AccentState.set(dev.dickey.herdroid.ui.theme.AccentColor.DEFAULT)
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { dev.dickey.herdroid.ui.logo.WithoutLogoMotion { Box(Modifier.fillMaxSize().background(Background)) { content() } } } }
        waitForIdle()
        clicks()
        waitForIdle(); mainClock.advanceTimeBy(500); waitForIdle()   // let the tap's ripple finish: a mid-ripple capture is not reproducible
        for (dark in listOf(true, false)) {
            dev.dickey.herdroid.ui.theme.ThemeState.set(if (dark) ThemeMode.Dark else ThemeMode.Light)
            waitForIdle(); mainClock.advanceTimeBy(1000); waitForIdle()
            // An open popup makes the icon behind it land a pixel off between runs; a small shift is allowed here and only here.
            onRoot().captureRoboImage(
                "${Shots.DIR}/$name-${if (dark) "dark" else "light"}.png",
                roborazziOptions = com.github.takahirom.roborazzi.RoborazziOptions(
                    compareOptions = com.github.takahirom.roborazzi.RoborazziOptions.CompareOptions(imageComparator = com.dropbox.differ.SimpleImageComparator(32f, 2, 2)),
                ),
            )
        }
        dev.dickey.herdroid.ui.theme.ThemeState.set(ThemeMode.Dark)
    }

    @Test fun agentMenuKeepAfterRestartShowsTheValueAndTogglesIt() = with(rule) {
        var asked: Boolean? = null
        shotOpened("agent-menu-keep", { onNodeWithContentDescription("More").performClick() }) {
            AgentContent(AgentUi(keepRow(keep = true), "x", connected = true, draft = "", nowMs = now), AgentCallbacks(onSetKeep = { asked = it }))
        }
        onNodeWithText("Keep after restart").performClick()
        assertEquals(false, asked)   // the entry sends the other value of what the server has
        Unit
    }

    @Test fun agentMenuKeepAfterRestartSendsTheOtherValue() = with(rule) {
        var asked: Boolean? = null
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(keepRow(keep = false), "x", connected = true, draft = "", nowMs = now), AgentCallbacks(onSetKeep = { asked = it })) } }
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Keep after restart").performClick()
        assertEquals(true, asked)
        Unit
    }

    @Test fun agentMenuHidesKeepForTheTui() = with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(keepRow(true, keepSync = false), "x", connected = true, draft = "", nowMs = now), AgentCallbacks(onSetKeep = {})) } }
        onNodeWithContentDescription("More").performClick()
        onAllNodesWithText("Keep after restart").assertCountEquals(0)
        Unit
    }

    @Test fun agentMenuHidesKeepForAFinishedTerminal() = with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(keepRow(true, live = false), "x", connected = true, draft = "", nowMs = now), AgentCallbacks(onSetKeep = {})) } }
        onNodeWithContentDescription("More").performClick()
        onAllNodesWithText("Keep after restart").assertCountEquals(0)
        Unit
    }

    @Test fun terminalMenuKeepAfterRestartShowsTheValueAndTogglesIt() = with(rule) {
        var asked: Boolean? = null
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi("build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = keepRow(keep = true).agent)
        shotOpened("terminal-menu-keep", { onNodeWithContentDescription("More").performClick() }) {
            dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks(onSetKeep = { asked = it })) { }
        }
        onNodeWithText("Keep after restart").performClick()
        assertEquals(false, asked)
    }

    @Test fun otherTerminalsOfferToClearTheFinishedOnes() = with(rule) {
        var asked: List<AgentRef>? = null
        val rows = listOf(quiet("t8", "bash", "Laptop"), quiet("t9", "make", "Laptop", live = false), quiet("t10", "vim", "Laptop", live = false))
        shot("agents-clear-finished") { AgentsContent(InboxView.of(rows, hasMachines = true, showFinished = true), 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onClearFinished = { asked = it }) }
        onNodeWithText("Clear finished").performClick()
        assertEquals(listOf(rows[1].ref, rows[2].ref), asked)
    }

    @Test fun clearFinishedHidesWhenNoTerminalIsFinished() = with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(listOf(quiet("t8", "bash", "Laptop")), true, true), 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onClearFinished = {}) } }
        onAllNodesWithText("Clear finished").assertCountEquals(0)
        Unit
    }

    @Test fun clearFinishedAsksWithTheNumberAndRemovesThose() = with(rule) {
        val refs = listOf(AgentRef("m", "t9"), AgentRef("m", "t10"))
        var ask by androidx.compose.runtime.mutableStateOf(refs)
        var cleared: List<AgentRef>? = null
        shot("clear-finished-ask") { if (ask.isNotEmpty()) dev.dickey.herdroid.ui.agents.ClearFinishedDialog(ask, onClear = { cleared = it }, onDismiss = { ask = emptyList() }) }
        onNodeWithText("Remove").performClick()
        assertEquals(refs, cleared)
        onAllNodesWithText("Remove").assertCountEquals(0)
        Unit
    }

    @Test fun listLongPressAsksForTheMenu() { with(rule) {
        var asked: AgentRef? = null
        val rows = listOf(quiet("t8", "bash", "Laptop"))
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(rows, true, false), 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, onMore = { asked = it.ref }) } }
        onNodeWithText("bash").performTouchInput { longClick() }
        assertEquals(AgentRef("m", "t8"), asked)
    } }

    private val peekLines = listOf("● Editing build config", "", "  Bash(rm -rf build/)", "", "  Do you want to proceed?", "  ❯ 1. Yes", "    2. Yes, and don't ask again", "    3. No, and tell Claude what to do differently (esc)")

    @Test fun peekSheetAsksPermission() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        var yes = 0; var no = 0; var pinned = 0
        shot("peek-permission") {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().androidBg()) {
                dev.dickey.herdroid.ui.agent.PeekContent(row, peekLines, true, dev.dickey.herdroid.ui.agent.PeekCallbacks(onApprove = { yes++ }, onDeny = { no++ }, onPin = { pinned++ }))
            }
        }
        onNodeWithContentDescription("Approve").performClick(); assertEquals(1, yes)
        onNodeWithContentDescription("Deny").performClick(); assertEquals(1, no)
        onNodeWithContentDescription("Rename").assertExists(); onNodeWithContentDescription("End").assertExists()
        Unit
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun peekSheetWithEveryAction() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Done }.let { it.copy(agent = it.agent.copy(state = AgentState.Idle, seen = it.agent.turn, pinSync = true)) }
        var moved = 0
        shot("peek-move") {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().androidBg()) {
                dev.dickey.herdroid.ui.agent.PeekContent(row, peekLines.take(1), true, dev.dickey.herdroid.ui.agent.PeekCallbacks(onMove = { moved++ }))
            }
        }
        onNodeWithContentDescription("Move to space").performClick(); assertEquals(1, moved)
        for (l in listOf("Mark unread", "Pin", "Rename", "End")) onNodeWithContentDescription(l).assertIsDisplayed()
        Unit
    }

    @Test fun aCardNamesSpaceAndMachine() { with(rule) {
        val rows = demoRows().map { if (it.agent.name == "docs") it.copy(space = dev.dickey.herdroid.backend.SpacePlace("s", "docs-site")) else it }
        var machines by androidx.compose.runtime.mutableStateOf(listOf(dev.dickey.herdroid.ui.agents.MachineChip("demo-a", "Laptop")))
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentsContent(InboxView.of(rows.filter { it.agent.name == "docs" }, true, false), 0, now, onOpen = {}, onAddMachine = {}, onDemo = {}, machines = machines) } }
        onNodeWithText("docs-site", substring = true).assertExists()
        onNodeWithText("Laptop", substring = true).assertDoesNotExist()
        machines = machines + dev.dickey.herdroid.ui.agents.MachineChip("demo-b", "Server")
        waitForIdle()
        onNodeWithText(" · Laptop", substring = true).assertExists()
    } }

    @Test fun agentsOnTwoMachines() = with(rule) {
        val rows = demoRows().map { it.copy(space = dev.dickey.herdroid.backend.SpacePlace("s", if (it.agent.name == "docs") "a-space-with-quite-a-long-name-to-cut" else "web-app")) }
        shot("agents-two-machines") {
            AgentsContent(InboxView.of(rows, true, false), AgentSort.needsYou(rows), now, onOpen = {}, onAddMachine = {}, onDemo = {},
                machines = listOf(dev.dickey.herdroid.ui.agents.MachineChip("demo-a", "Laptop"), dev.dickey.herdroid.ui.agents.MachineChip("demo-b", "Server")))
        }
    }

    @Test fun peekSheetAsksQuestion() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind != BlockedKind.Permission }
        var replied = 0
        shot("peek-question") {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().androidBg()) {
                dev.dickey.herdroid.ui.agent.PeekContent(row, peekLines.take(4), true, dev.dickey.herdroid.ui.agent.PeekCallbacks(onReply = { replied++ }))
            }
        }
        onNodeWithContentDescription("Reply").performClick(); assertEquals(1, replied)
        Unit
    }

    @Test fun agentBlocked() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        shot("agent") { AgentContent(AgentUi(row, screenText, connected = true, draft = "", nowMs = now), withReplyButtons()) }
    }

    /** A Claude Code screen read from a 120-column laptop terminal: padded rows, empty top, Powerline status line, 16/256/truecolour. */
    private val wideScreen: String = run {
        val e = "\u001b"
        val pad = { t: String -> t }
        "\n\n\n\n" +
            "$e[1m$e[38;5;214m● Update(app/src/main/java/Config.kt)$e[0m\n" +
            "  $e[2m⎿ Updated app/src/main/java/Config.kt with 3 additions and 1 removal$e[0m\n" +
            "    $e[32m+ val retries = 3$e[0m   $e[31m- val retries = 1$e[0m\n\n" +
            pad("  Do you want to make this edit to Config.kt, which changes how every long running request is retried?") + "\n" +
            "  $e[38;5;75m❯ 1. Yes$e[0m\n    2. Yes, allow all edits during this session (shift+tab)\n    3. No, and tell Claude what to do differently (esc)\n\n" +
            "$e[38;2;30;30;30;48;2;97;175;239m \uF015 ~/code/herdroid $e[38;2;97;175;239;48;2;152;195;121m\uE0B0$e[38;2;30;30;30m \uE0A0 main $e[0m$e[38;2;152;195;121m\uE0B0$e[0m  $e[2m\uDB80\uDC01 opus$e[0m" + " ".repeat(40) + "\n\n\n"
    }

    @Test fun agentWideColourScreen() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        shot("agent-wide-colour") { AgentContent(AgentUi(row, wideScreen, connected = true, draft = "", nowMs = now), withReplyButtons()) }
        Unit
    }

    @Test fun keyPanelShowsDigitsOnlyForANumberedPrompt() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Working }
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row, "just working\n", connected = true, draft = "", nowMs = now), AgentCallbacks()) } }
        onNodeWithText("1").assertDoesNotExist()
        onNodeWithText("Enter").assertExists()
        onNodeWithText("Esc").assertDoesNotExist()
        onNodeWithText("Keys").performClick()
        onNodeWithText("Esc").assertExists(); onNodeWithText("Ctrl+C").assertExists()
        Unit
    }

    @Test fun keyPanelWithANumberedPromptOffersTheDigits() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        val sent = mutableListOf<String>()
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(AgentUi(row, screenText, connected = true, draft = "", nowMs = now), AgentCallbacks(onKey = { sent += it })) } }
        onNodeWithText("2").performClick(); onNodeWithContentDescription("Arrow up").performClick()
        assertEquals(listOf("2", "up"), sent)
        Unit
    }

    @Test fun agentGuard() = with(rule) {
        val row = demoRows().first { it.agent.kind == BlockedKind.Question }
        shot("agent-guard") {
            AgentContent(AgentUi(row, "Which region should the bucket use?\n  eu-west-1 or us-east-1?\n", true, "use eu-west-1", "Waiting on an answer. Send anyway?", needsForce = true, nowMs = now), withReplyButtons())
        }
    }

    @Test fun agentOffline() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Working }
        shot("agent-offline") { AgentContent(AgentUi(row, "● Reading docs/install.md\n", connected = false, draft = "", nowMs = now), withReplyButtons(connected = false)) }
    }

    @Test fun machines() = with(rule) {
        val ms = listOf(
            Machine("a", "Laptop", "laptop.example", username = "me"),
            Machine("b", "Server", "server.example", 2222, "root"),
            Machine("c", "Build box", "build.example", username = "ci"),
            Machine("d", "Old NAS", "nas.example", username = "admin"),
        )
        val st = mapOf(
            "a" to MachineStatus(LinkState.Connected, latencyMs = 14, logoutFix = "sudo loginctl enable-linger -- tester"),
            "b" to MachineStatus(LinkState.Reconnecting, detail = "connection closed"),
            "c" to MachineStatus(LinkState.NeedsTrust),
            "d" to MachineStatus(LinkState.AuthFailed),
        )
        shot("machines") { MachinesContent(ms, st, onOpen = {}, onAdd = {}, onExitDemo = null) }
    }

    @Test fun terminalComposer() = with(rule) {
        val rows = demoRows().take(3)
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(draft = "Fix the failing test\nthen run the suite", working = false, chips = rows, current = rows[0].ref),
        )
        shot("terminal-composer") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks()) { } }
        onNodeWithContentDescription("Send").assertExists(); Unit
    }

    @Test fun terminalSlashPicker() = with(rule) {
        val rows = demoRows().take(3)
        val all = dev.dickey.herdroid.backend.SlashCommands.merge(dev.dickey.herdroid.backend.AgentProgram.Claude, listOf(dev.dickey.herdroid.backend.SlashCommand("review-pr", "Review the open pull request", dev.dickey.herdroid.backend.SlashSource.Project)))
        val picked = mutableListOf<String>()
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(draft = "/re", chips = rows, current = rows[0].ref, keysShown = false, slash = dev.dickey.herdroid.backend.SlashCommands.filter(all, "re")),
        )
        val cbs = dev.dickey.herdroid.ui.terminal.TerminalCallbacks(composer = dev.dickey.herdroid.ui.reply.ComposerCallbacks(onPickSlash = { picked += it.name }))
        shot("terminal-slash-picker") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, cbs) { } }
        onNodeWithText("/review-pr").performClick()
        org.junit.Assert.assertEquals(listOf("review-pr"), picked); Unit
    }

    @Test fun terminalComposerStop() = with(rule) {
        val rows = demoRows().take(3)
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(working = true, keysShown = false, chips = rows, current = rows[1].ref),
        )
        shot("terminal-composer-stop") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks()) { } }
        onNodeWithContentDescription("Stop the agent").assertExists(); Unit
    }

    @Test fun terminalTyping() = with(rule) {
        val rows = demoRows().take(3)
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(typeInTerminal = true, keysShown = false, chips = rows, current = rows[0].ref),
        )
        shot("terminal-typing") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks()) { } }
        onNodeWithText("Typing in terminal · tap to write a message").assertExists(); Unit
    }

    @Test fun terminalWatching() = with(rule) {
        val rows = demoRows().take(2)
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent, viewOnly = true, canSwitch = true,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(draft = "", chips = rows, current = rows[0].ref, keysShown = false),
        )
        shot("terminal-watching") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks()) { } }
        onNodeWithText("Watching").assertExists(); Unit
    }

    /** The live terminal header with its machine · folder line. */
    @Test fun terminalHeaderFolder() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi("build", Format.headerSub("Laptop", row.agent.cwd), dev.dickey.herdroid.ui.terminal.TermState.Live, agent = row.agent)
        shot("terminal-folder") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, dev.dickey.herdroid.ui.terminal.TerminalCallbacks()) { } }
    }

    /** Tapping the agent header's machine · folder line opens the folder dialog with its one Copy action. */
    @Test fun agentFolderDialog() = with(rule) {
        val row = demoRows().first { it.agent.state == AgentState.Blocked && it.agent.kind == BlockedKind.Permission }
        shotOpened("agent-folder-dialog", { onNodeWithText("Laptop \u00b7 ~/work/billing").performClick() }) {
            AgentContent(AgentUi(row, screenText, connected = true, draft = "", nowMs = now), withReplyButtons())
        }
    }

    @Test fun voiceSettings() = with(rule) {
        val cfg = dev.dickey.herdroid.voice.VoiceConfig(dev.dickey.herdroid.voice.VoiceService.Custom, "https://stt.example.com/v1", "whisper-1", "Herdr, Claude", "en", hasKey = true)
        shot("voice-settings") { dev.dickey.herdroid.ui.settings.VoiceSettingsContent(cfg, dev.dickey.herdroid.ui.settings.VoiceCallbacks()) }
    }

    @Test fun composerListening() = with(rule) {
        val rows = demoRows().take(2)
        val ui = dev.dickey.herdroid.ui.terminal.TerminalUi(
            "build", "Laptop", dev.dickey.herdroid.ui.terminal.TermState.Live, agent = rows[0].agent,
            composer = dev.dickey.herdroid.ui.reply.ComposerUi(draft = "Open the", chips = rows, current = rows[0].ref, keysShown = false),
        )
        val cbs = dev.dickey.herdroid.ui.terminal.TerminalCallbacks(composer = dev.dickey.herdroid.ui.reply.ComposerCallbacks(micSlot = { dev.dickey.herdroid.voice.MicButton(dev.dickey.herdroid.voice.MicUi(dev.dickey.herdroid.voice.MicPhase.Listening, 0.7f), true, onTap = {}) }))
        shot("composer-listening") { dev.dickey.herdroid.ui.terminal.TerminalContent(ui, cbs) { } }
        onNodeWithContentDescription("Stop dictating").assertExists(); Unit
    }

    @Test fun machinesWithVitals() = with(rule) {
        val ms = listOf(Machine("a", "Laptop", "laptop.example", username = "me"), Machine("b", "Server", "server.example", username = "root"), Machine("c", "Old NAS", "nas.example", username = "admin"))
        val st = mapOf("a" to MachineStatus(LinkState.Connected, latencyMs = 14), "b" to MachineStatus(LinkState.Connected, latencyMs = 9), "c" to MachineStatus(LinkState.Connected, latencyMs = 20))
        val v = mapOf("a" to dev.dickey.herdroid.backend.Vitals(12, 41, 63, 0.42), "b" to dev.dickey.herdroid.backend.Vitals(97, 91, 88, 7.5))
        shot("machines-vitals") { MachinesContent(ms, st, onOpen = {}, onAdd = {}, onExitDemo = null, vitals = v) }
    }

    @Test fun machinesOfferTheOtherServer() = with(rule) {
        val m = Machine("a", "Server", "server.example", username = "me", server = dev.dickey.herdroid.backend.BackendKind.Core)
        val st = mapOf("a" to MachineStatus(LinkState.Reconnecting, detail = "herdr-core not found"))
        shot("machines-other-server") { MachinesContent(listOf(m), st, onOpen = {}, onAdd = {}, onExitDemo = null, suggest = mapOf("a" to dev.dickey.herdroid.backend.BackendKind.Tui)) }
    }

    @Test fun machinesEmpty() = with(rule) {
        shot("machines-empty") { MachinesContent(emptyList(), emptyMap(), onOpen = {}, onAdd = {}, onExitDemo = null) }
    }

    @Test fun settings() = with(rule) {
        shot("settings") { SettingsContent(SettingsUi(showAll = false, theme = ThemeMode.Dark, version = "0.1.0", update = UpdateState.Idle), SettingsCallbacks()) }
    }

    @Test fun settingsTerminalColoursPickLive() = with(rule) {
        val picked = mutableListOf<TerminalLook>()
        shotOpened("settings-look", { onNodeWithText("Terminal colors").performClick() }) {
            SettingsContent(
                SettingsUi(showAll = false, theme = ThemeMode.Dark, version = "0.1.0", update = UpdateState.Idle, terminalLook = TerminalLook.APP),
                SettingsCallbacks(onTerminalLook = { picked += it }),
            )
        }
        onNodeWithText("Nord").performClick()
        assertEquals(listOf(TerminalLook.Nord), picked)
        Unit
    }

    @Test fun terminalSampleAppTheme() = with(rule) { sample(TerminalLook.APP) }

    @Test fun terminalSampleGruvboxDark() = with(rule) { sample(TerminalLook.GruvboxDark) }

    @Test fun terminalSampleCatppuccinMocha() = with(rule) { sample(TerminalLook.CatppuccinMocha) }

    @Test fun terminalSampleNord() = with(rule) { sample(TerminalLook.Nord) }

    @Test fun terminalSampleSolarizedLight() = with(rule) { sample(TerminalLook.SolarizedLight) }

    private fun ComposeRule.sample(look: TerminalLook) = shot("terminal-look-${look.id}") {
        dev.dickey.herdroid.ui.terminal.TerminalSample(look, Modifier.fillMaxWidth())
    }

    @Test fun quickKeys() = with(rule) {
        val ui = QuickKeysUi(QuickKeys.DEFAULT_SCREEN, QuickKeys.DEFAULT_TERMINAL)
        shot("quick-keys") { QuickKeysContent(ui, QuickKeysCallbacks()) }
    }

    @Test fun quickKeysAdd() = with(rule) {
        shot("quick-keys-add") { AddKeyDialog(QuickKeyList.Terminal, {}, {}) }
    }

    @Test fun key() = with(rule) {
        shot("key") { KeyContent("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPLEEXAMPL herdroid", {}, {}, {}, {}, {}) }
    }
}

private fun androidx.compose.ui.Modifier.androidBg() = this.then(androidx.compose.ui.Modifier.background(dev.dickey.herdroid.ui.theme.Surface))
