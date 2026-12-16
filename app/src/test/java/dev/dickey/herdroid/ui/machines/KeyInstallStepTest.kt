package dev.dickey.herdroid.ui.machines

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.conn.LinkState
import dev.dickey.herdroid.conn.MachineStatus
import dev.dickey.herdroid.data.AuthMode
import dev.dickey.herdroid.data.Machine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A new machine whose key is not installed yet: the card says what to do and offers Copy command and Retry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyInstallStepTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val box = Machine("m1", "Box", "203.0.113.5", username = "u")

    @Test fun `only a key machine that refused the sign-in needs the key installed`() {
        val refused = MachineStatus(LinkState.AuthFailed)
        assertTrue(needsKeyInstall(box, refused))
        assertFalse("a password machine refused for another reason", needsKeyInstall(box.copy(auth = AuthMode.Password), refused))
        assertFalse(needsKeyInstall(box, MachineStatus(LinkState.Connected)))
        assertFalse(needsKeyInstall(box, null))
        assertFalse(needsKeyInstall(box.copy(demo = true), refused))
    }

    @Test fun `the card offers the command and a retry that work`() {
        var copied = 0; var retried: Machine? = null
        rule.setContent { MachinesContent(listOf(box), mapOf("m1" to MachineStatus(LinkState.AuthFailed)), onOpen = {}, onAdd = {}, onExitDemo = null, onRetry = { retried = it }, onCopyAuthorize = { copied++ }) }
        rule.onNodeWithText("Sign-in refused").assertExists()
        rule.onNodeWithText("Copy command").performClick()
        rule.onNodeWithText("Retry").performClick()
        assertEquals(1, copied); assertEquals(box, retried)
    }

    @Test fun `a connected machine shows no key step`() {
        rule.setContent { MachinesContent(listOf(box), mapOf("m1" to MachineStatus(LinkState.Connected)), onOpen = {}, onAdd = {}, onExitDemo = null) }
        assertTrue(runCatching { rule.onNodeWithText("Retry").assertExists() }.isFailure)
    }

    @Test fun `a machine card shows one problem strip with its button`() {
        var fixed = ""; var used: dev.dickey.herdroid.backend.BackendKind? = null
        val st = mapOf("m1" to MachineStatus(LinkState.Connected, latencyMs = 220, logoutFix = "loginctl enable-linger me"))
        rule.setContent { MachinesContent(listOf(box), st, onOpen = {}, onAdd = {}, onExitDemo = null, onCopyText = { fixed = it }, suggest = mapOf("m1" to dev.dickey.herdroid.backend.BackendKind.Tui), onUse = { _, k -> used = k }) }
        rule.onNodeWithText("220 ms").assertExists()   // slow link: the latency shows
        rule.onNodeWithText("Sessions stop when you log out.").assertExists()
        rule.onNodeWithText("Copy fix").performClick(); assertEquals("loginctl enable-linger me", fixed)
        rule.onNodeWithText("Use Herdr TUI").performClick(); assertEquals(dev.dickey.herdroid.backend.BackendKind.Tui, used)
    }
}
