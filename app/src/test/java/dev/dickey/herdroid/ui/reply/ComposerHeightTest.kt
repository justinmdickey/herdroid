package dev.dickey.herdroid.ui.reply

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reply box keeps its height when typing starts, and the hint sits exactly where the text will be. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h851dp-xxhdpi")
class ComposerHeightTest {
    @get:Rule val rule = createComposeRule()

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult =
        mutableListOf<TextLayoutResult>().also { l -> fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(l) }.first()

    @Test fun `empty and one line are the same height, in chat and under the terminal, at every font size`() {
        var draft by mutableStateOf("")
        var scale by mutableStateOf(1f)
        var target: Dp by mutableStateOf(48.dp)
        var strip by mutableStateOf(false)
        rule.setContent {
            HerdroidTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Box(Modifier.width(411.dp).testTag("box")) { Composer(ComposerUi(draft, strip = strip, target = target), ComposerCallbacks(onDraft = { draft = it }, attachSlot = { Box(Modifier.width(48.dp)) })) }
                }
            }
        }
        fun height(): Int = rule.onNodeWithTag("box").fetchSemanticsNode().size.height
        fun place(n: SemanticsNodeInteraction): Rect = n.fetchSemanticsNode().boundsInRoot
        for ((t, s) in listOf(48.dp to false, 44.dp to true)) for (f in listOf(0.85f, 1f, 1.3f, 1.5f, 2f)) {
            val at = "target $t, font $f"
            target = t; strip = s; scale = f; draft = ""
            rule.waitForIdle()
            val empty = height()
            val hint = rule.onNode(hasText("Message agent") and !hasSetTextAction(), useUnmergedTree = true)
            val hintLayout = hint.layout(); val hintAt = place(hint)
            draft = "Message agent"
            rule.waitForIdle()
            assertEquals(at, empty, height())
            val field = rule.onNode(hasSetTextAction(), useUnmergedTree = true)
            val text = field.layout(); val textAt = place(field)
            assertEquals(at, hintAt.topLeft, textAt.topLeft)
            assertEquals(at, hintLayout.getLineBaseline(0), text.getLineBaseline(0), 0f)
            assertEquals(at, hintLayout.getLineRight(0), text.getLineRight(0), 1f)   // same font, size and spacing (a Text rounds up to a whole pixel)
            assertEquals(at, hintLayout.layoutInput.style.lineHeight, text.layoutInput.style.lineHeight)
            draft = "one\ntwo\nthree"
            rule.waitForIdle()
            assertTrue("$at: it still grows with the text", height() > empty)
        }
    }
}
