package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.chat.AgentMsg
import dev.dickey.herdroid.backend.chat.ChatItem
import dev.dickey.herdroid.backend.chat.Notice
import dev.dickey.herdroid.backend.chat.Thinking
import dev.dickey.herdroid.backend.chat.ToolCall
import dev.dickey.herdroid.backend.chat.ToolStatus
import dev.dickey.herdroid.backend.chat.UserMsg
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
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
class ChatShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val now = t0 + 5 * 60_000
    private fun agent(state: AgentState, kind: BlockedKind? = null, message: String = "", task: String = "") =
        Agent("m", "t1", "billing", task, "claude-code", "~/work/billing", state, kind, message, t0, program = "claude")
    private fun ui(a: Agent, items: List<ChatItem>?, screen: String = "", degraded: Boolean = false, showChat: Boolean = true) =
        AgentUi(AgentRow(a, "Laptop"), screen, connected = true, draft = "", nowMs = now, chat = items, showChat = showChat, chatDegraded = degraded, zone = ZoneOffset.UTC)

    private fun tool(i: Int, name: String, summary: String, status: ToolStatus = ToolStatus.Ok, output: String? = "ok", input: String? = summary) =
        ToolCall("tool$i", "c$i", name, summary, input, output, status, t0 + i * 1_000)

    private val short = listOf(
        UserMsg("u1", "The billing tests fail on the rounding of tax. Can you find out why?", t0),
        AgentMsg("a1", "I'll start with the tax calculation and the failing test.", t0 + 4_000),
        tool(1, "Grep", "roundTax", output = "src/billing/Tax.kt:41: fun roundTax(cents: Double): Long"),
        AgentMsg(
            "a2",
            "Found it. `roundTax` **truncates** instead of rounding, so every odd cent is lost.\n\n```kotlin\nfun roundTax(cents: Double): Long = Math.round(cents)\n```\n\nI'll change it and run the tests.",
            t0 + 15_000,
        ),
        UserMsg("u2", "Go ahead.", t0 + 40_000),
    )

    private val rich = listOf(
        UserMsg("u1", "Summarise the release plan and show the migration commands.", t0, attachments = listOf("Image")),
        Thinking("t1", "The plan has three phases. Keep it short and give the commands in a block.", t0 + 2_000),
        AgentMsg(
            "a1",
            "## Release plan\n\n1. **Freeze** the branch on Monday\n2. Run the migration\n3. Ship on Thursday\n\n- Rollback is one command\n- Docs live in [the wiki](https://example.com/wiki)\n\n> Nothing ships on a Friday.\n\n| Phase | Owner |\n|---|---|\n| Freeze | Ana |\n| Ship | Bo |\n\n```sh\n./gradlew migrate --dry-run && ./gradlew migrate --environment staging --verbose --stacktrace\n```",
            t0 + 9_000,
        ),
        Notice("n1", "Conversation compacted", t0 + 10_000),
        UserMsg("u2", "Thanks, and the tax fix?", t0 + 3_000_000),
        AgentMsg("a2", "Done, see above.", t0 + 3_005_000),
    )

    private val heavy: List<ChatItem> = buildList {
        add(UserMsg("u1", "Refactor the billing module and keep the tests green.", t0))
        add(AgentMsg("a1", "On it. I'll read the module first, then change it in small steps.", t0 + 1_000))
        add(tool(1, "Read", "Invoice.kt", input = "file_path: /home/user/work/billing/Invoice.kt", output = "class Invoice(val lines: List<Line>) {\n    fun total() = lines.sumOf { it.cents }\n}"))
        add(tool(2, "Read", "Tax.kt"))
        add(tool(3, "Grep", "roundTax"))
        add(tool(4, "Edit", "Tax.kt"))
        add(tool(5, "Bash", "./gradlew test", status = ToolStatus.Error, output = "FAILED: TaxTest > rounds half up\nexpected 11 but was 10"))
        add(AgentMsg("a2", "One test fails on rounding. Fixing the rounding mode next.", t0 + 20_000))
        add(tool(6, "Edit", "Tax.kt"))
        add(tool(7, "Bash", "./gradlew test", status = ToolStatus.Running, output = null))
    }

    @Test fun chatShort() = with(rule) { shot("chat-short", loads = true) { AgentContent(ui(agent(AgentState.Idle), short), withReplyButtons()) } }

    @Test fun chatRich() = with(rule) { shot("chat-rich", loads = true) { AgentContent(ui(agent(AgentState.Idle), rich), withReplyButtons()) } }

    @Test fun chatToolHeavy() = with(rule) { shot("chat-tools", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Running the tests"), heavy), withReplyButtons()) } }

    @Test fun chatWorking() = with(rule) { shot("chat-working", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Editing Tax.kt"), short.dropLast(1)), withReplyButtons()) } }

    @Test fun chatPendingApproval() = with(rule) {
        val items = short.dropLast(1) + tool(9, "Bash", "rm -rf build/", status = ToolStatus.Running, output = null)
        shot("chat-approval", loads = true) { AgentContent(ui(agent(AgentState.Blocked, BlockedKind.Permission, "Run: rm -rf build/"), items, screen = "Do you want to proceed?\n  ❯ 1. Yes\n    2. No\n"), withReplyButtons()) }
    }

    @Test fun chatAttaching() = with(rule) {
        shot("chat-attaching", loads = true) { AgentContent(ui(agent(AgentState.Idle), short).copy(draft = "Does it look like this?"), withReplyButtons(attach = dev.dickey.herdroid.ui.reply.AttachUi(busy = true, percent = 40))) }
    }

    private val notes = short.dropLast(1) + listOf(
        Notice("h1", "build needs approval", t0 + 16_000),
        Notice("h2", "speed: The cache fix is in. Tests pass, and the slow path is gone now", t0 + 17_000, detail = "The cache fix is in.\nTests pass, and the slow path is gone now."),
        Notice("h3", "docs: done", t0 + 18_000, detail = "done"),
    )

    @Test fun chatHerdrNotes() = with(rule) { shot("chat-herdr-notes", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Editing Tax.kt"), notes), withReplyButtons()) } }

    @Test fun aNoteWithMoreToSayOpensWithATap() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Idle), notes), AgentCallbacks()) } }
        onNodeWithText("The cache fix is in.\nTests pass, and the slow path is gone now.").assertDoesNotExist()
        onNodeWithContentDescription("Show all of it").performClick()   // the only one: the short note has nothing to open
        onNodeWithText("The cache fix is in.\nTests pass, and the slow path is gone now.").assertExists()
    } }

    private fun pending(vararg texts: String) = texts.fold(dev.dickey.herdroid.backend.chat.PendingSends()) { p, t -> p.start(t, short) }

    @Test fun chatSending() = with(rule) {
        val p = pending("Use half-up rounding.", "And add a test for refunds.")
        shot("chat-sending", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Editing Tax.kt"), short).copy(pending = p.sent(p.list.first().id, now).list), withReplyButtons()) }
    }

    @Test fun theFirstMessageOfANewConversationShowsAlone() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Idle), emptyList()).copy(pending = pending("Hello").list), AgentCallbacks()) } }
        onNodeWithText("Hello").assertExists(); onNodeWithText("Sending").assertExists()
        onNodeWithText("New conversation").assertDoesNotExist()
    } }

    @Test fun chatLongDraft() = with(rule) {
        shot("chat-long-draft", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Editing Tax.kt"), short).copy(draft = "Also check:\n- refunds\n- credit notes\n- the yearly export\nThen run all tests."), withReplyButtons()) }
    }

    @Test fun chatLoading() { with(rule) {
        shot("chat-loading") { AgentContent(ui(agent(AgentState.Working, task = "Editing Tax.kt"), null, screen = "plain screen text").copy(chatLoading = true), withReplyButtons()) }
        onNodeWithContentDescription("Loading chat").assertExists()
        onNodeWithText("plain screen text", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("Screen text").assertExists()   // you need not wait for it
    } }

    @Test fun fallbackShowsTheScreen() = with(rule) {
        shot("chat-fallback", loads = true) { AgentContent(ui(agent(AgentState.Working, task = "Editing"), null, screen = "● Editing build config\n\n  Bash(ls)\n", degraded = true), withReplyButtons()) }
    }

    @Test fun theToggleSwitchesBetweenChatAndScreen() { with(rule) {
        var toggled = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Idle), short, screen = "screen text here"), AgentCallbacks(onToggleChat = { toggled++ })) } }
        onNodeWithContentDescription("Screen text").performClick()
        assertEquals(1, toggled)
        onNodeWithText("Go ahead.").assertExists()
    } }

    @Test fun theScreenToggleShowsTheScreenText() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Idle), short, screen = "screen text here", showChat = false), AgentCallbacks()) } }
        onNodeWithText("screen text here").assertExists()
        onNodeWithContentDescription("Chat").assertExists()
    } }

    @Test fun approveStaysOnTheHerdrBar() { with(rule) {
        var approved = 0; var denied = 0
        val items = short + tool(9, "Bash", "rm -rf build/", status = ToolStatus.Running, output = null)
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Blocked, BlockedKind.Permission, "Run: rm -rf build/"), items), AgentCallbacks(onApprove = { approved++ }, onDeny = { denied++ })) } }
        onNodeWithContentDescription("Approve").performClick(); onNodeWithContentDescription("Deny").performClick()
        assertEquals(1 to 1, approved to denied)
    } }

    @Test fun aToolCardOpensToItsInputAndOutput() { with(rule) {
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { AgentContent(ui(agent(AgentState.Idle), listOf(tool(1, "Bash", "ls -la", input = "ls -la", output = "main.txt\nREADME.txt"))), AgentCallbacks()) } }
        onNodeWithText("main.txt\nREADME.txt").assertDoesNotExist()
        onNodeWithContentDescription("Show Bash").performClick()
        onNodeWithText("main.txt\nREADME.txt").assertExists()
    } }
}
