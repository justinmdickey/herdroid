package dev.dickey.herdroid.ui.reply

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.dickey.herdroid.ui.terminal.WatchingChip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #42: the composer keeps the keyboard across agent-chip hops, and the Watching chip is one line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComposerPolishTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val field = hasContentDescription("Message agent")

    @Test fun `a composer opened by a hop with the keyboard up takes focus`() {
        rule.setContent { Composer(ComposerUi(focusOnOpen = true), ComposerCallbacks()) }
        rule.waitForIdle()
        rule.onNode(field).assertIsFocused()
    }

    @Test fun `a hop to an agent that is still connecting takes focus once it connects`() {
        var connected by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { Composer(ComposerUi(focusOnOpen = true, connected = connected), ComposerCallbacks()) }
        rule.waitForIdle()
        connected = true
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200)
        rule.onNode(field).assertIsFocused()
    }

    @Test fun `a composer opened normally does not grab focus`() {
        rule.setContent { Composer(ComposerUi(), ComposerCallbacks()) }
        rule.waitForIdle()
        rule.onNode(field).assertIsNotFocused()
    }

    @Test fun `focus changes are reported so the route knows the keyboard is up`() {
        val seen = mutableListOf<Boolean>()
        rule.setContent { Composer(ComposerUi(), ComposerCallbacks(onFocusChange = { seen += it })) }
        rule.onNode(field).performClick()
        rule.waitForIdle()
        assertTrue("focus gained was reported: $seen", seen.lastOrNull() == true)
    }

    @Test fun `the Watching chip is one line and still takes the tap`() {
        var taps = 0
        rule.setContent { WatchingChip { taps++ } }
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("Watching").fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertEquals(1, layouts.single().lineCount)
        rule.onNode(hasContentDescription("Watching, tap to take control")).performClick()
        assertEquals(1, taps)
    }

    @Test fun `typing in the terminal collapses the composer to a bar that says so and returns on tap`() {
        var toggles = 0
        rule.setContent { Composer(ComposerUi(typeInTerminal = true), ComposerCallbacks(onToggleTyping = { toggles++ })) }
        rule.onNode(field).assertDoesNotExist()
        rule.onNodeWithText("Typing in terminal · tap to write a message").performClick()
        assertEquals(1, toggles)
    }

    @Test fun `the type toggle is an icon with a label for accessibility and the full-height editor button is gone`() {
        var toggles = 0
        rule.setContent { Composer(ComposerUi(), ComposerCallbacks(onToggleTyping = { toggles++ })) }
        rule.onNode(hasContentDescription("Type in terminal")).performClick()
        assertEquals(1, toggles)
        rule.onNode(hasContentDescription("Open the full-height editor")).assertDoesNotExist()
    }
}
