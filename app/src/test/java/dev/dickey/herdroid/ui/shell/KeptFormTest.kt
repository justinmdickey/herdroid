package dev.dickey.herdroid.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The machine form is replaced by the key screen while it is open; what was typed must come back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeptFormTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `host and user survive opening the SSH key screen and coming back`() {
        var route by mutableStateOf("machine:new")
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            if (route == "key") {
                Text("key screen", Modifier.testTag("back"))
            } else {
                KeptForm(holder, route) {
                    var host by rememberSaveable { mutableStateOf("") }
                    var user by rememberSaveable { mutableStateOf("") }
                    Column {
                        TextField(host, { host = it }, Modifier.testTag("host"))
                        TextField(user, { user = it }, Modifier.testTag("user"))
                    }
                }
            }
        }
        rule.onNodeWithTag("host").performTextInput("box.example")
        rule.onNodeWithTag("user").performTextInput("sam")
        rule.runOnIdle { route = "key" }
        rule.waitForIdle()
        rule.runOnIdle { route = "machine:new" }
        rule.waitForIdle()
        rule.onNodeWithTag("host").assertTextContains("box.example")
        rule.onNodeWithTag("user").assertTextContains("sam")
    }
}
