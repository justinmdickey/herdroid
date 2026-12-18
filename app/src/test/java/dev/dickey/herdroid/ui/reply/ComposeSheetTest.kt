package dev.dickey.herdroid.ui.reply

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import dev.dickey.herdroid.voice.MicPhase
import dev.dickey.herdroid.voice.MicUi
import dev.dickey.herdroid.voice.VoiceInput

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComposeSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** A draft that starts at [text] and can be read back, the way a [ReplyState] does. */
    private class Draft(text: String) {
        var value by mutableStateOf(text)
    }

    @Test fun `paste goes in at the cursor and replaces the selection`() {
        val at = insertAtCursor(TextFieldValue("hello world", TextRange(5)), ", dear")
        assertEquals("hello, dear world", at.text); assertEquals(TextRange(11), at.selection)
        val over = insertAtCursor(TextFieldValue("hello world", TextRange(6, 11)), "there")
        assertEquals("hello there", over.text)
        assertEquals("an empty paste changes nothing", "abc", insertAtCursor(TextFieldValue("abc"), "").text)
    }

    @Test fun `dictation goes into the field at the cursor, over the selection, and the draft follows`() {
        val d = Draft("hello world")
        val e = ComposeEditor({ d.value }, { d.value = it })
        e.edited(TextFieldValue("hello world", TextRange(5)))
        e.dictate(", dear")
        assertEquals("hello, dear world", d.value)
        assertEquals(TextRange(11), e.field.selection)
        e.edited(TextFieldValue("hello there", TextRange(6, 11)))
        e.dictate("you")
        // Over the selection, and the words go in exactly as spoken: where they land is the cursor's business.
        assertEquals("hello you", d.value); assertEquals(TextRange(9, 9), e.field.selection)
        e.dictate("   ")
        assertEquals("a blank dictation changes nothing", "hello you", e.text)
    }

    @Test fun `the field follows the draft when it changes from outside, and keeps the cursor when it does not`() {
        val d = Draft("one")
        val e = ComposeEditor({ d.value }, { d.value = it })
        e.edited(TextFieldValue("one two", TextRange(7)))
        e.synced()
        assertEquals("an unchanged draft keeps the cursor", TextRange(7), e.field.selection)
        d.value = ""   // a send emptied it
        e.synced()
        assertEquals("", e.text); assertEquals(TextRange(0), e.field.selection)
        d.value = "saved"
        e.synced()
        assertEquals("saved", e.text); assertEquals(TextRange(5), e.field.selection)
    }

    @Test fun `send and paste reach their callbacks, send waits for text and a connection`() {
        var sent = 0; var pasted = 0; var closed = 0
        val d = Draft("")
        val e = ComposeEditor({ d.value }, { d.value = it })
        rule.setContent {
            ComposeSheetContent("Agent", e, connected = true, sending = false, notice = null, needsForce = false,
                onPaste = { pasted++; "from clipboard" }, onSend = { sent++ }, onSendAnyway = {}, onDismissNotice = {}, onClose = { closed++ })
        }
        rule.onNodeWithText("Send").performClick()
        assertEquals("blank draft: Send does nothing", 0, sent)
        rule.onNodeWithText("Paste").performClick()
        rule.waitForIdle()
        assertEquals(1, pasted); assertEquals("from clipboard", d.value)
        rule.onNodeWithText("Send").performClick()
        assertEquals(1, sent)
    }

    @Test fun `the guard's question shows with Send anyway`() {
        var forced = 0
        val d = Draft("go")
        val e = ComposeEditor({ d.value }, { d.value = it })
        rule.setContent {
            ComposeSheetContent("Agent", e, connected = true, sending = false, notice = "It is waiting on a permission.", needsForce = true,
                onPaste = { null }, onSend = {}, onSendAnyway = { forced++ }, onDismissNotice = {}, onClose = {})
        }
        rule.onNodeWithText("It is waiting on a permission.").assertExists()
        rule.onNodeWithText("Send anyway").performClick()
        assertEquals(1, forced)
    }

    @Test fun `the mic is there, tap starts it, and nothing is sent`() {
        var taps = 0; var sent = 0; var holds = 0
        val d = Draft("one two")
        val e = ComposeEditor({ d.value }, { d.value = it })
        var listening by mutableStateOf(true)
        val mic = VoiceInput(MicUi(), null, onTap = { taps++; e.dictate("three") }, dismissError = {})
        val held = VoiceInput(MicUi(), null, { taps++ }, { taps++ }, onHoldStart = { holds++ }, onHoldEnd = { holds++ })
        rule.setContent {
            ComposeSheetContent("Agent", e, connected = true, sending = false, notice = null, needsForce = false,
                mic = if (listening) mic else held, onPaste = { null }, onSend = { sent++ }, onSendAnyway = {}, onDismissNotice = {}, onClose = {})
        }
        rule.onNodeWithContentDescription("Dictate").performClick()
        rule.waitForIdle()
        assertEquals("tap starts dictation", 1, taps)
        assertEquals("what was said is in the field at the cursor", "one twothree", d.value)
        assertEquals("nothing is sent by the mic", 0, sent)
        assertEquals("the editor has no slide-to-send", 0, holds)
        // The reply box's own mic still gets its press-and-hold, and a tap still works.
        listening = false
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Dictate").performClick()
        assertEquals(2, taps)
    }

    @Test fun `the mic is not drawn without one`() {
        val d = Draft("go")
        val e = ComposeEditor({ d.value }, { d.value = it })
        rule.setContent {
            ComposeSheetContent("Agent", e, connected = true, sending = false, notice = null, needsForce = false,
                onPaste = { null }, onSend = {}, onSendAnyway = {}, onDismissNotice = {}, onClose = {})
        }
        rule.onNodeWithContentDescription("Dictate").assertDoesNotExist()
    }
}