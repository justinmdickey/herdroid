package dev.dickey.herdroid.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The rename field: typing must replace the old name, never end up in front of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun selection(): TextRange =
        rule.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    @Test fun `select-all opens with the whole old name selected`() {
        rule.setContent { EditDialog("Rename", "build-box", "Name", selectAll = true, onSave = {}, onDismiss = {}) }
        rule.waitForIdle()
        assertEquals(TextRange(0, 9), selection())
    }

    @Test fun `typing over a selected name replaces it`() {
        var saved = ""
        rule.setContent { EditDialog("Rename", "build-box", "Name", selectAll = true, onSave = { saved = it }, onDismiss = {}) }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("api")
        rule.onNodeWithText("Save").performClick()
        assertEquals("api", saved)
    }

    @Test fun `without select-all the cursor sits at the end`() {
        rule.setContent { EditDialog("Rename", "build-box", "Name", onSave = {}, onDismiss = {}) }
        rule.waitForIdle()
        assertEquals(TextRange(9), selection())
    }
}

