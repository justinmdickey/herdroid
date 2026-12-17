package dev.dickey.herdroid.ui.terminal

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import dev.dickey.herdroid.ui.theme.TerminalLook
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every palette reaches the terminal view: its ground is the palette's own, not the app's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class TerminalLookUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `the terminal is drawn on the gruvbox ground`() = ground(TerminalLook.GruvboxDark)

    @Test fun `the terminal is drawn on the catppuccin ground`() = ground(TerminalLook.CatppuccinMocha)

    @Test fun `the terminal is drawn on the nord ground`() = ground(TerminalLook.Nord)

    @Test fun `the terminal is drawn on the solarized ground`() = ground(TerminalLook.SolarizedLight)

    private fun ground(look: TerminalLook) {
        rule.setContent { TerminalContent(TerminalUi("build", "Laptop", TermState.Live, look = look), TerminalCallbacks()) { } }
        rule.waitForIdle()
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val found = (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == androidx.compose.ui.graphics.Color(look.background) } }
        assertTrue("${look.id} ground #${Integer.toHexString(look.background)} is not on screen", found)
    }
}