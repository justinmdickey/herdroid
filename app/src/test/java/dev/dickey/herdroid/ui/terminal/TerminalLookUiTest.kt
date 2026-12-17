package dev.dickey.herdroid.ui.terminal

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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

    @Test fun `picking a colour in Settings changes the terminal on screen`() {
        rule.setContent {
            var look by remember { mutableStateOf(TerminalLook.APP) }
            androidx.compose.foundation.layout.Column {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(160.dp)) {
                    TerminalContent(TerminalUi("build", "Laptop", TermState.Live, look = look), TerminalCallbacks()) { }
                }
                dev.dickey.herdroid.ui.settings.SettingsContent(
                    dev.dickey.herdroid.ui.settings.SettingsUi(showAll = false, theme = dev.dickey.herdroid.ui.theme.ThemeMode.Dark, version = "0.1.0", update = dev.dickey.herdroid.update.UpdateState.Idle, terminalLook = look),
                    dev.dickey.herdroid.ui.settings.SettingsCallbacks(onTerminalLook = { look = it }),
                )
            }
        }
        rule.onNodeWithText("Terminal colours").performClick()
        rule.onNodeWithText("Nord").performClick()
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val nord = androidx.compose.ui.graphics.Color(0xFF2E3440.toInt())
        assertTrue("the terminal is still on the app ground", (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == nord } })
    }
}