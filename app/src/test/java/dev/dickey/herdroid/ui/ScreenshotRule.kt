package dev.dickey.herdroid.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.dickey.herdroid.ui.logo.WithoutLogoMotion
import dev.dickey.herdroid.ui.theme.AccentColor
import dev.dickey.herdroid.ui.theme.AccentState
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.HerdroidTheme
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState

typealias ComposeRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/**
 * Golden images: src/test/screenshots/<name>-<dark|light>.png. Record with -Proborazzi.test.record=true, check with
 * -Proborazzi.test.verify=true. Fixed theme and accent, no dynamic colour, so images are reproducible.
 */
object Shots {
    const val DIR = "src/test/screenshots"

    fun ComposeRule.shot(name: String, content: @Composable () -> Unit) {
        ThemeState.set(ThemeMode.Dark)
        AccentState.set(AccentColor.DEFAULT)
        setContent { HerdroidTheme { WithoutLogoMotion { Box(Modifier.fillMaxSize().background(Background)) { content() } } } }
        for (dark in listOf(true, false)) {
            // The theme is Compose state: flipping it recomposes the same content in the other palette.
            ThemeState.set(if (dark) ThemeMode.Dark else ThemeMode.Light)
            repeat(4) { Thread.sleep(100); waitForIdle() }
            mainClock.advanceTimeBy(1000)
            waitForIdle()
            onRoot().captureRoboImage("$DIR/$name-${if (dark) "dark" else "light"}.png")
        }
        ThemeState.set(ThemeMode.Dark)
    }
}
