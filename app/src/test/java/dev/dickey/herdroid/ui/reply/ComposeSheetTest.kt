package dev.dickey.herdroid.ui.reply

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComposeSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `paste goes in at the cursor and replaces the selection`() {
        val at = insertAtCursor(TextFieldValue("hello world", TextRange(5)), ", dear")
        assertEquals("hello, dear world", at.text); assertEquals(TextRange(11), at.selection)
        val over = insertAtCursor(TextFieldValue("hello world", TextRange(6, 11)), "there")
        assertEquals("hello there", over.text)
        assertEquals("an empty paste changes nothing", "abc", insertAtCursor(TextFieldValue("abc"), "").text)
    }

    @Test fun `send and paste reach their callbacks, send waits for text and a connection`() {
        var sent = 0; var pasted = 0; var closed = 0
        var draft by androidx.compose.runtime.mutableStateOf("")
        rule.setContent {
            ComposeSheetContent("Agent", draft, connected = true, sending = false, notice = null, needsForce = false,
                onDraft = { draft = it }, onPaste = { pasted++; "from clipboard" }, onSend = { sent++ }, onSendAnyway = {}, onDismissNotice = {}, onClose = { closed++ })
        }
        rule.onNodeWithText("Send").performClick()
        assertEquals("blank draft: Send does nothing", 0, sent)
        rule.onNodeWithText("Paste").performClick()
        rule.waitForIdle()
        assertEquals(1, pasted); assertEquals("from clipboard", draft)
        rule.onNodeWithText("Send").performClick()
        assertEquals(1, sent)
    }

    @Test fun `the guard's question shows with Send anyway`() {
        var forced = 0
        rule.setContent {
            ComposeSheetContent("Agent", "go", connected = true, sending = false, notice = "It is waiting on a permission.", needsForce = true,
                onDraft = {}, onPaste = { null }, onSend = {}, onSendAnyway = { forced++ }, onDismissNotice = {}, onClose = {})
        }
        rule.onNodeWithText("It is waiting on a permission.").assertExists()
        rule.onNodeWithText("Send anyway").performClick()
        assertEquals(1, forced)
    }
}
