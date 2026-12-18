package dev.dickey.herdroid.ui.spaces

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.DocRefused
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.Shots.shot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

/** Deleting a space: what the confirmation says, the taps that ask and confirm, and the call behind them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class DeleteSpaceTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val demo = DemoBackend("demo-a") { 1_800_000_000_000L }
    private val said = CopyOnWriteArrayList<String>()

    private val laptop = Machine("demo-a", "Laptop", "demo", username = "demo", demo = true)
    private fun names(vararg ids: String) = ids.map { id -> Format.displayName(demo.agents.value.first { it.id == id }) }

    @Test fun `the confirmation says what happens to the sessions`() {
        assertEquals("Nothing is running here.", deleteLine(emptyList()))
        assertEquals("tests keeps running, in No space.", deleteLine(listOf("tests")))
        assertEquals("These keep running, in No space:", deleteLine(listOf("api-refactor", "release")))
        val (listed, rest) = deleteListed((1..9).map { "s$it" })
        assertEquals(6, listed.size); assertEquals(3, rest)
        assertEquals(0, deleteListed(listOf("one")).second)
    }

    @Test fun `the tap that confirms closes the question and deletes`() { with(rule) {
        var shown by mutableStateOf(true)
        shot("spaces-delete") { if (shown) DeleteSpaceDialog("web-app", names("t3", "t4"), onConfirm = { }, onDismiss = { shown = false }) }
        onNodeWithText("These keep running, in No space:").assertIsDisplayed()
        onNodeWithText("tests").assertIsDisplayed()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        onNodeWithText("Delete web-app?").assertDoesNotExist()
    } }

    @Test fun `an empty space is asked about without a list, and Cancel is the way out`() { with(rule) {
        var shown = true
        rule.setContent { if (shown) DeleteSpaceDialog("side-idea", emptyList(), onConfirm = { shown = false }, onDismiss = { shown = false }) }
        rule.waitForIdle()
        onNodeWithText("Delete side-idea?").assertIsDisplayed()
        onNodeWithText("Nothing is running here.").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(false, shown)
    } }

    @Test fun `confirming on a slow link deletes the space and says so after the question closed`() {
        val group = SpaceBoardFixture.groupOf(demo, "demo-a", "Laptop", "sp-app")
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val slow = object : HerdrBackend by demo {
            override suspend fun deleteSpace(spaceId: String): List<String> { delay(300); return demo.deleteSpace(spaceId) }
        }
        var shown by mutableStateOf(true)
        rule.setContent { if (shown) DeleteSpaceAsk(group, { slow }, appScope, { said += it }, onDone = { shown = false }) }
        rule.waitForIdle()
        rule.onNodeWithText("Delete web-app?").performClick()
        rule.onNodeWithText("Delete").performClick()
        val deadline = System.currentTimeMillis() + 5_000
        while (said.isEmpty() && System.currentTimeMillis() < deadline) { Thread.sleep(20); rule.waitForIdle() }
        assertEquals(listOf("Deleted web-app"), said.toList())
        assertTrue(demo.layout.value!!.spaces.none { it.id == "sp-app" })
    }

    @Test fun `a delete that fails or has no link says why in plain words`() = runBlocking {
        fun failing(e: Exception) = object : HerdrBackend by demo { override suspend fun deleteSpace(spaceId: String): List<String> { delay(50); throw e } }
        assertEquals("The layout keeps changing.", deleteNow(failing(DocRefused("The layout keeps changing.")), "web-app", "sp-app"))
        assertEquals("Couldn't delete it. Not connected.", deleteNow(null, "web-app", "sp-app"))
        assertEquals("Couldn't delete it. Not connected.", deleteNow(demo, "web-app", null))
        assertEquals("Couldn't delete it. Try again.", deleteNow(failing(LinkLost("reset")), "web-app", "sp-app"))
    }

    @Test fun `a tap on a space card opens it, a long-press asks about it`() { with(rule) {
        val groups = SpaceBoardFixture.groups(demo, laptop)
        var opened: String? = null; var asked: String? = null
        rule.setContent { SpacesContent(groups, true, emptyMap(), { opened = it.spaceId }, { }, {}, {}, {}, onDeleteSpace = { asked = it.id }) }
        waitForIdle()
        onNodeWithText("web-app").performClick()
        assertEquals("sp-app", opened)
        onNodeWithText("web-app").performTouchInput { longClick() }
        assertEquals("sp-app", asked)
    } }

    @Test fun `the space screen's header offers the delete where spaces exist`() { with(rule) {
        val group = SpaceBoardFixture.groupOf(demo, "demo-a", "Laptop", "sp-app")
        var asked = 0
        rule.setContent { SpaceContent(group, null, null, 0L, {}, {}, {}, onMore = null, actions = null, onDeleteSpace = { asked++ }) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Delete web-app").performClick()
        assertEquals(1, asked)
    } }

    @Test fun `a machine with no spaces has no delete button on the space screen`() { with(rule) {
        val group = SpaceBoardFixture.groupOf(demo, "demo-a", "Laptop", "sp-app")
        rule.setContent { SpaceContent(group, null, null, 0L, {}, {}, {}, onMore = null, actions = null) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Delete web-app").assertDoesNotExist()
    } }
}