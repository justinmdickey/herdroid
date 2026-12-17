package dev.dickey.herdroid.ui.spaces

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.SpaceTarget
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.backend.core.DocRefused
import dev.dickey.herdroid.demo.DemoBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** A tap closes the sheet, which takes its composable away; the move still has its round trips to make and must finish. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MoveDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val demo = DemoBackend("demo-a") { 1_800_000_000_000L }
    private val said = CopyOnWriteArrayList<String>()

    /** The demo machine with a slow link: every move waits before it lands. */
    private val slow = object : HerdrBackend by demo {
        override suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget) { delay(300); demo.moveToSpace(id, alsoIds, to) }
    }

    private fun open(id: String, backend: suspend () -> HerdrBackend?) {
        val agents = demo.agents.value; val layout = demo.layout.value
        val a = agents.first { it.id == id }
        val row = AgentRow(a, "Laptop", Spaces.places(layout, agents)[id])
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var shown by mutableStateOf(true)
        rule.setContent { if (shown) MoveDialog(row, agents, layout, backend, appScope, { said += it }, onDone = { shown = false }) }
        rule.waitForIdle()
    }

    private fun awaitWord() {
        val deadline = System.currentTimeMillis() + 5_000
        while (said.isEmpty() && System.currentTimeMillis() < deadline) { Thread.sleep(20); rule.waitForIdle() }
    }

    @Test fun `a move over a slow link finishes after the sheet closed, and says so`() {
        open("t2") { slow }
        rule.onNodeWithText("billing-api").performClick()
        awaitWord()
        assertEquals(listOf("t1", "t2"), demo.layout.value!!.spaces.first { it.id == "sp-billing" }.terminals)
        assertEquals(listOf("Moved to billing-api"), said.toList())
    }

    @Test fun `New space is one tap and takes the helpers along`() {
        open("t4") { slow }
        rule.onNodeWithText("New space").performClick()
        awaitWord()
        val spaces = demo.layout.value!!.spaces
        assertEquals(listOf("t4"), spaces.last().terminals); assertEquals("~/work/app", spaces.last().folder)
        assertEquals(listOf("t3"), spaces.first { it.id == "sp-app" }.terminals)
        assertEquals(spaces.last().id, Spaces.places(demo.layout.value, demo.agents.value)["t6"]!!.spaceId) // a helper without a pane follows
        assertEquals(listOf("Moved to a new space"), said.toList())
    }

    @Test fun `an agent alone in its space is not offered a new one`() {
        open("t1") { slow }
        rule.onNodeWithText("web-app").assertExists()
        rule.onNodeWithText("New space").assertDoesNotExist()
    }

    private fun failing(e: Exception) = object : HerdrBackend by demo { override suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget) { delay(50); throw e } }

    @Test fun `a move that fails says why in plain words`() {
        open("t2") { failing(DocRefused("That space is no longer on this machine.")) }
        rule.onNodeWithText("web-app").performClick()
        awaitWord()
        assertEquals(listOf("That space is no longer on this machine."), said.toList())
    }

    @Test fun `server errors and a missing link are not shown raw`() = runBlocking {
        assertEquals("Couldn't move it. Try again.", moveNow(failing(LinkLost("stream reset")), "t2", emptyList(), SpaceTarget("sp-app", "web-app")))
        assertEquals("Couldn't move it. Not connected.", moveNow(null, "t2", emptyList(), SpaceTarget()))
    }
}
