package dev.dickey.herdroid.ui.text

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The agent screen: reading earlier output must not be yanked away by refreshes, and a chip brings you back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FittedScreenScrollTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun lines(n: Int) = (1..n).joinToString("\n") { "line $it" }

    @Test fun `no chip while following the bottom`() {
        rule.setContent { Box(Modifier.width(300.dp).height(300.dp)) { FittedScreen(lines(200), Modifier.height(300.dp).width(300.dp)) } }
        rule.waitForIdle()
        rule.onNodeWithText("Jump to bottom").assertDoesNotExistCompat()
    }

    @Test fun `scrolling up stops following and shows the chip, which returns to the bottom`() {
        val text = mutableStateOf(lines(200))
        rule.setContent { Box(Modifier.width(300.dp).height(300.dp)) { FittedScreen(text.value, Modifier.height(300.dp).width(300.dp)) } }
        rule.waitForIdle()
        rule.onNodeWithText("line 1", substring = true).performTouchInput { swipeDown() }
        rule.waitForIdle()
        text.value = lines(210)
        rule.waitForIdle()
        rule.onNodeWithText("Jump to bottom").assertExists()
        rule.onNodeWithText("Jump to bottom").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Jump to bottom").assertDoesNotExistCompat()
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() =
    assertTrue(runCatching { assertExists() }.isFailure)
