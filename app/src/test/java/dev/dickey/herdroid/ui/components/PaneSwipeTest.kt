package dev.dickey.herdroid.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.theme.Raised
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class PaneSwipeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val taps = mutableListOf<Int>()

    private fun showHeader() {
        rule.setContent {
            HerdroidTheme {
                Box(Modifier.fillMaxWidth().height(56.dp).background(Raised).paneSwipe { taps += it }) {
                    Text("header", Modifier.padding(12.dp))
                }
            }
        }
    }

    @Test fun `a swipe left is the next pane, right the one before`() = with(rule) {
        showHeader()
        onNodeWithText("header").performTouchInput {
            down(center); moveBy(Offset(-160f, 0f)); moveBy(Offset(-160f, 0f)); up()   // a clear swipe left
        }
        onNodeWithText("header").performTouchInput {
            down(center); moveBy(Offset(160f, 0f)); moveBy(Offset(160f, 0f)); up()     // and right
        }
        assertEquals(listOf(1, -1), taps)
    }

    @Test fun `a drag under 48 dp is not a hop`() = with(rule) {
        showHeader()
        // A short drag: the header is 393 dp wide, so 20 dp left of the middle stays under the 48 dp step.
        onNodeWithText("header").performTouchInput {
            down(center); moveBy(Offset(-30f, 0f)); up()                       // a drag under the step
        }
        assertEquals(emptyList<Int>(), taps)
    }
}