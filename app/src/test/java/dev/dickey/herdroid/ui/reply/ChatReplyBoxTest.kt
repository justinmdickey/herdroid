package dev.dickey.herdroid.ui.reply

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.backend.SlashCommand
import dev.dickey.herdroid.backend.SlashSource
import dev.dickey.herdroid.backend.chat.AgentMsg
import dev.dickey.herdroid.ui.agent.AgentCallbacks
import dev.dickey.herdroid.ui.agent.AgentContent
import dev.dickey.herdroid.ui.agent.AgentUi
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.withReplyButtons
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shared reply box as the agent screen uses it, over the chat and over the screen text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class ChatReplyBoxTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun ui(state: AgentState, draft: String = "", connected: Boolean = true, chat: Boolean = true) = AgentUi(
        AgentRow(Agent("m", "t1", "billing", state = state, kind = if (state == AgentState.Blocked) BlockedKind.Permission else null), "Laptop"),
        "screen text", connected, draft, chat = listOf(AgentMsg("a1", "Done.")), showChat = chat,
    )
    private fun show(ui: AgentUi, cb: AgentCallbacks = withReplyButtons()) = rule.setContent { HerdroidTheme { AgentContent(ui, cb) } }

    @Test fun `attach and dictate are there over the chat, at 48 dp`() {
        show(ui(AgentState.Idle))
        for (d in listOf("Attach a photo or file", "Dictate", "Send")) rule.onNodeWithContentDescription(d).assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test fun `the same box shows over the screen text`() {
        show(ui(AgentState.Idle, chat = false))
        rule.onNodeWithText("screen text").assertExists()
        for (d in listOf("Attach a photo or file", "Dictate", "Send")) rule.onNodeWithContentDescription(d).assertIsDisplayed()
    }

    @Test fun `the terminal's own switches are not in the chat`() {
        show(ui(AgentState.Idle))
        rule.onNodeWithContentDescription("Type in terminal").assertDoesNotExist()
        rule.onNodeWithContentDescription("Quick keys").assertDoesNotExist()
    }

    @Test fun `a working agent has Stop in the box and no second one in the menu`() {
        var stops = 0
        show(ui(AgentState.Working), AgentCallbacks(reply = ComposerCallbacks(onStop = { stops++ })))
        rule.onNodeWithContentDescription("Stop the agent").performClick()
        assertEquals(1, stops)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Rename").assertExists()
        rule.onNodeWithText("Interrupt").assertDoesNotExist()
    }

    @Test fun `a typed message takes Stop's place, so the menu has Interrupt`() {
        var interrupts = 0
        show(ui(AgentState.Working, draft = "one more thing"), AgentCallbacks(onInterrupt = { interrupts++ }))
        rule.onNodeWithContentDescription("Stop the agent").assertDoesNotExist()
        rule.onNodeWithContentDescription("Send").assertExists()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Interrupt").performClick()
        assertEquals(1, interrupts)
    }

    @Test fun `a message can be written offline, but not sent`() {
        var draft by mutableStateOf(""); var sends = 0
        rule.setContent { HerdroidTheme { AgentContent(ui(AgentState.Idle, draft, connected = false), AgentCallbacks(reply = ComposerCallbacks(onDraft = { draft = it }, onSend = { sends++ }))) } }
        rule.onNodeWithContentDescription("Message agent").performTextInput("later")
        rule.waitForIdle()
        assertEquals("later", draft)
        rule.onNodeWithContentDescription("Send").performClick()
        assertEquals(0, sends)
    }

    @Test fun `the full-height editor is offered from four lines on`() {
        var draft by mutableStateOf("a\nb\nc"); var opened = 0
        rule.setContent { HerdroidTheme { AgentContent(ui(AgentState.Idle, draft), AgentCallbacks(reply = ComposerCallbacks(onExpand = { opened++ }))) } }
        rule.onNodeWithContentDescription("Open the full-height editor").assertDoesNotExist()
        draft = "a\nb\nc\nd"
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Open the full-height editor").assertWidthIsAtLeast(48.dp).performClick()
        assertEquals(1, opened)
    }

    @Test fun `after a picked command or an attachment you go on typing at the end`() {
        var draft by mutableStateOf("")
        rule.setContent { HerdroidTheme { AgentContent(ui(AgentState.Idle, draft), AgentCallbacks(reply = ComposerCallbacks(onDraft = { draft = it }))) } }
        val field = rule.onNodeWithContentDescription("Message agent")
        field.performTextInput("/co"); rule.waitForIdle()
        draft = "/compact "; rule.waitForIdle()
        field.performTextInput("now"); rule.waitForIdle()
        assertEquals("/compact now", draft)
    }

    @Test fun `slash commands are offered in the chat and a pick sends nothing`() {
        val picked = mutableListOf<String>(); var sends = 0
        show(ui(AgentState.Idle, draft = "/re").copy(slash = listOf(SlashCommand("review", "Review the changes", SlashSource.entries.first()))), AgentCallbacks(reply = ComposerCallbacks(onPickSlash = { picked += it.name }, onSend = { sends++ })))
        rule.onNodeWithText("/review").performClick()
        assertEquals(listOf("review"), picked); assertEquals(0, sends)
    }

    @Test fun `approve, deny, the guard's question and Send anyway stay`() {
        var forced = 0; var approved = 0
        show(ui(AgentState.Blocked, draft = "use the other one").copy(notice = "Waiting on an answer. Send anyway?", needsForce = true), AgentCallbacks(onApprove = { approved++ }, reply = ComposerCallbacks(onSendAnyway = { forced++ })))
        rule.onNodeWithText("Send anyway").performClick()
        rule.onNodeWithContentDescription("Approve").performClick()
        assertEquals(1 to 1, forced to approved)
    }
}
