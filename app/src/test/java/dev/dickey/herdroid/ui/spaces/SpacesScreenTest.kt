package dev.dickey.herdroid.ui.spaces

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.SpacePlace
import dev.dickey.herdroid.ui.theme.Raised
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.backend.GitStatusCache
import dev.dickey.herdroid.backend.SpaceRef
import dev.dickey.herdroid.demo.DemoBackend
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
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
class SpacesScreenTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private val t0 = 1_800_000_000_000L
    private val machines = listOf(Machine("demo-a", "Laptop", "demo", username = "demo", demo = true), Machine("demo-b", "Server", "demo", username = "demo", demo = true))

    private fun board(): SpaceBoard {
        val a = DemoBackend("demo-a") { t0 }; val b = DemoBackend("demo-b") { t0 }
        val layouts: Map<String, SpaceLayout?> = mapOf("demo-a" to a.layout.value, "demo-b" to b.layout.value)
        val agents = mapOf("demo-a" to a.agents.value, "demo-b" to b.agents.value)
        val rows = machines.flatMap { m ->
            val places = Spaces.places(layouts[m.id], agents[m.id]!!)
            agents[m.id]!!.map { AgentRow(it, m.name, places[it.id]) }
        }
        return SpaceBoard.of(rows, layouts, machines, showFinished = false)
    }

    @Test fun `the tab shows a card per space with its agents and a No space card last`() { with(rule) {
        val groups = board().groups
        assertEquals(listOf("billing-api", "web-app", "docs-site", "infra", "No space"), groups.map { it.name })
        var opened: SpaceRef? = null; var agent: AgentRef? = null
        shot("spaces") { SpacesContent(groups, true, emptyMap(), { opened = it }, { agent = it }, {}, {}, {}) }
        onNodeWithText("LAPTOP").assertIsDisplayed(); onNodeWithText("SERVER").assertIsDisplayed()
        onNodeWithText("web-app").performClick()
        assertEquals("demo-a", opened!!.machineId)
        onNodeWithText("No space").assertIsDisplayed()
        onAllNodesWithText("No space").assertCountEquals(1)
    } }

    @Test fun `one machine shows no machine label and git sits under the space name`() { with(rule) {
        val g = board().groups.filter { it.machineId == "demo-a" || it.id == null }
        val one = g.filter { it.machineId != "demo-b" }
        val dir = one.first().dir
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { SpacesContent(one.filter { it.machineId == "demo-a" }, true, mapOf(GitStatusCache.key("demo-a", dir) to GitInfo("main", 3, 61, 9)), {}, {}, {}, {}, {}) } }
        waitForIdle()
        onAllNodesWithText("LAPTOP").assertCountEquals(0)
        onNodeWithText("main · 3 changed").assertIsDisplayed()
    } }

    @Test fun `no machines offers the demo, no spaces offers a new one`() { with(rule) {
        var demo = 0; var added = 0
        setContent { dev.dickey.herdroid.ui.theme.HerdroidTheme { SpacesContent(emptyList(), false, emptyMap(), {}, {}, {}, { added++ }, { demo++ }) } }
        onNodeWithText("Try the demo").performClick(); onNodeWithText("Add a machine").performClick()
        assertEquals(1, demo); assertEquals(1, added)
    } }

    @Test fun `a space screen has its name, machine and branch, and a plus that starts a session there`() { with(rule) {
        val b = board(); val g = b.groups.first { it.name == "web-app" }
        var started = 0
        val git = GitInfo("feature", 2)
        shot("space") { SpaceContent(g, b.view, git, t0, {}, {}, { started++ }) }
        onNodeWithText("web-app").assertIsDisplayed()
        onNodeWithText("Laptop · feature · 2 changed").assertIsDisplayed()
        onNodeWithContentDescription("New session in web-app").performClick()
        assertEquals(1, started)
    } }

    @Test fun `the move sheet offers a new space first, then the machine's other spaces`() { with(rule) {
        var fresh = 0; var picked = ""
        shot("move-sheet") {
            Column(Modifier.fillMaxWidth().background(Raised).padding(top = 16.dp)) {
                MoveSheetContent("tests", listOf(SpacePlace("a", "billing-api"), SpacePlace("b", "docs-site")), { picked = it.spaceId }, { fresh++ })
            }
        }
        onNodeWithText("New space").performClick(); onNodeWithText("docs-site").performClick()
        assertEquals(1, fresh); assertEquals("b", picked)
    } }

    @Test fun `the subtitle drops what it does not know`() {
        assertEquals("Laptop", spaceSubtitle("Laptop", null))
        assertEquals("Laptop · main", spaceSubtitle("Laptop", GitInfo("main")))
        assertEquals("main", spaceSubtitle("", GitInfo("main")))
    }
}
