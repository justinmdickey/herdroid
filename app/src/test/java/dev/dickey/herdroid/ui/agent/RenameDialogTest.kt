package dev.dickey.herdroid.ui.agent

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #73: Save must send the rename even when saving removes the whole host from the screen (the list's peek sheet does). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RenameDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun `the rename is sent although the host composable leaves at once`() {
        val backend = Recorder()
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val actions = AgentActions({ backend }, "t7")
        var shown by mutableStateOf(true)
        rule.setContent { if (shown) RenameDialog("zsh", appScope, actions, say = {}, onDismiss = { shown = false }) }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("My Agent: Fix #3 (v2)")
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        val deadline = System.currentTimeMillis() + 3000
        while (backend.ended.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(listOf("rename t7 My Agent: Fix #3 (v2)"), backend.ended)
    }
}
