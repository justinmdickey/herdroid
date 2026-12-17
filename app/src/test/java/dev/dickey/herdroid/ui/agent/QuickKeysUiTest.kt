package dev.dickey.herdroid.ui.agent

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The quick keys as they are drawn and tapped: the panel behind "Keys" and the terminal's extra-key row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickKeysUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `the agent screen's keys go out spelled as the servers spell it, a snippet goes to the reply`() {
        val keys = ArrayList<String>(); val inserted = ArrayList<String>()
        val list = listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("lgtm"))
        rule.setContent { QuickKeyPanel(emptyList(), enabled = true, onKey = { keys += it }, keys = list, onInsert = { inserted += it }) }
        rule.onNodeWithContentDescription("More keys").performClick()
        rule.onNodeWithText("Shift+Tab").performClick()
        rule.onNodeWithText("lgtm").performClick()
        assertEquals(listOf("shift+tab"), keys)
        assertEquals(listOf("lgtm"), inserted)
    }

    @Test fun `the defaults are the keys of today`() {
        val keys = ArrayList<String>()
        rule.setContent { QuickKeyPanel(emptyList(), enabled = true, onKey = { keys += it }) }
        rule.onNodeWithContentDescription("More keys").performClick()
        listOf("Esc", "Ctrl+C", "Tab").forEach { rule.onNodeWithText(it).performClick() }
        assertEquals(listOf("esc", "ctrl+c", "tab"), keys)
    }

    @Test fun `the terminal row shows the saved keys and says what they are`() {
        val taps = ArrayList<QuickKey>()
        val list = listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("lgtm"), QuickKey.StickyCtrl)
        rule.setContent {
            dev.dickey.herdroid.ui.terminal.TerminalContent(
                dev.dickey.herdroid.ui.terminal.TerminalUi("build", "box", dev.dickey.herdroid.ui.terminal.TermState.Live, keys = list),
                dev.dickey.herdroid.ui.terminal.TerminalCallbacks(onKey = { taps += it }),
            ) {}
        }
        rule.onNodeWithText("Shift+Tab").performClick()
        rule.onNodeWithText("lgtm").performClick()
        rule.onNodeWithText("Ctrl").performClick()
        assertEquals(listOf(QuickKey.Key("tab", QuickKeys.MOD_SHIFT), QuickKey.Text("lgtm"), QuickKey.StickyCtrl), taps)
    }

    @Test fun `the terminal's default row is the one it had`() {
        val labels = listOf("Esc", "Tab", "Ctrl", "\u2190", "\u2193", "\u2191", "\u2192", "Paste", "1", "2", "3", "Enter")
        rule.setContent {
            dev.dickey.herdroid.ui.terminal.TerminalContent(
                dev.dickey.herdroid.ui.terminal.TerminalUi("build", "box", dev.dickey.herdroid.ui.terminal.TermState.Live),
                dev.dickey.herdroid.ui.terminal.TerminalCallbacks(),
            ) {}
        }
        labels.forEach { rule.onNodeWithText(it).assertExists() }
    }

    @Test fun `the settings screen moves, removes, adds and resets`() {
        val moved = ArrayList<Triple<dev.dickey.herdroid.ui.settings.QuickKeyList, QuickKey, Int>>()
        val removed = ArrayList<Pair<dev.dickey.herdroid.ui.settings.QuickKeyList, QuickKey>>()
        val added = ArrayList<Pair<dev.dickey.herdroid.ui.settings.QuickKeyList, QuickKey>>()
        val reset = ArrayList<dev.dickey.herdroid.ui.settings.QuickKeyList>()
        val cb = dev.dickey.herdroid.ui.settings.QuickKeysCallbacks(
            onMove = { w, e, t -> moved += Triple(w, e, t) }, onRemove = { w, e -> removed += w to e },
            onAdd = { w, k -> added += w to k }, onReset = { w -> reset += w },
        )
        val ui = dev.dickey.herdroid.ui.settings.QuickKeysUi(
            listOf(QuickKey.Key("esc"), QuickKey.Key("tab")),
            dev.dickey.herdroid.data.QuickKeys.DEFAULT_TERMINAL,
        )
        rule.setContent { dev.dickey.herdroid.ui.settings.QuickKeysContent(ui, cb) }
        rule.onAllNodesWithContentDescription("Move Esc down")[0].performClick()   // the first "esc" moves down, by name
        rule.onAllNodesWithContentDescription("Remove Tab")[0].performClick()
        assertEquals(listOf(Triple(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen, QuickKey.Key("esc"), 1)), moved)
        assertEquals(listOf(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen to QuickKey.Key("tab")), removed)
        // Add: the dialog offers the named keys, letters and digits, and the terminal's specials.
        rule.onAllNodesWithText("Add key")[0].performClick()
        rule.onNodeWithText("Home").performClick()
        assertEquals(listOf(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen to QuickKey.Key("home")), added)
        // The live terminal's "Add key" row is below the fold: a semantics click needs no coordinates.
        rule.onAllNodesWithText("Add key")[1].performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Ctrl, then a key").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen to QuickKey.Key("home"), dev.dickey.herdroid.ui.settings.QuickKeyList.Terminal to QuickKey.StickyCtrl), added)
        // Reset is offered while the list differs from the default; only the Screen list differs here.
        rule.onAllNodesWithText("Reset")[0].performClick()
        assertEquals(listOf(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen), reset)
    }

    @Test fun `a snippet is added from the text field and nothing invalid gets in`() {
        val added = ArrayList<QuickKey>()
        rule.setContent { dev.dickey.herdroid.ui.settings.AddKeyDialog(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen, { added += it }, {}) }
        rule.onNodeWithText("Text snippet\u2026").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasSetTextAction()).performTextInput("two words")
        rule.onNodeWithContentDescription("Add the snippet").performClick()
        assertEquals(listOf(QuickKey.Text("two words")), added)
    }

    @Test fun `an empty snippet leaves Add disabled and nothing is added`() {
        var added = 0
        rule.setContent { dev.dickey.herdroid.ui.settings.AddKeyDialog(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen, { added++ }, {}) }
        rule.onNodeWithText("Text snippet\u2026").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Add the snippet").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Add the snippet").performClick()
        assertEquals(0, added)
    }

    @Test fun `the snippet page goes back to the keys and cancels`() {
        var added = 0; var dismissed = 0
        rule.setContent { dev.dickey.herdroid.ui.settings.AddKeyDialog(dev.dickey.herdroid.ui.settings.QuickKeyList.Terminal, { added++ }, { dismissed++ }) }
        rule.onNodeWithText("Text snippet\u2026").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasSetTextAction()).performTextInput("hi")
        rule.onNodeWithContentDescription("Back to the keys").performClick()
        rule.onNodeWithText("Home").assertExists()   // the keys are back, the snippet went with it
        rule.onNodeWithText("Cancel").assertDoesNotExist()
        rule.onNodeWithText("Text snippet\u2026").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithContentDescription("Cancel").performClick()
        assertEquals(0, added); assertEquals(1, dismissed)
    }

    @Test fun `a pasted line break in the snippet becomes a space`() {
        rule.setContent { dev.dickey.herdroid.ui.settings.AddKeyDialog(dev.dickey.herdroid.ui.settings.QuickKeyList.Screen, {}, {}) }
        rule.onNodeWithText("Text snippet\u2026").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNode(hasSetTextAction()).performTextInput("two\nwords")
        rule.onNode(hasSetTextAction()).assert(hasText("two words"))
    }
}