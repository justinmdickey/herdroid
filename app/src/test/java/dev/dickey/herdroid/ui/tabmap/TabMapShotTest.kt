package dev.dickey.herdroid.ui.tabmap

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentState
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
class TabMapShotTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    /** The demo's storefront tab: three panes with agents and one the document lists but nothing runs. */
    private fun tiles() = listOf(
        TabTileUi(AgentRef("demo-a", "t8"), "pricing", AgentState.Working, "Working", listOf("● Reading the price table", "  Moving the module"), false),
        TabTileUi(AgentRef("demo-a", "t9"), "checkout", AgentState.Blocked, "Has a question", listOf("Stripe or Adyen?", "  ❯ 1. Stripe", "    2. Adyen"), false),
        TabTileUi(AgentRef("demo-a", "t10"), "stock", AgentState.Done, "Done", listOf("● All 38 checks pass", "  Report: runs/38"), false),
        TabTileUi(null, "", AgentState.None, "", emptyList(), false),
    )

    @Test fun `the map shows every pane of the tab, gone ones quiet`() = with(rule) {
        val opened = mutableListOf<AgentRef>()
        shot("tab-map") { TabMapContent("storefront", "Laptop · 4 panes", tiles(), { }, { opened += it }) }
        onNodeWithContentDescription("pricing").performClick()
        onNodeWithContentDescription("checkout").performClick()
        assertEquals(listOf(AgentRef("demo-a", "t8"), AgentRef("demo-a", "t9")), opened)
    }

    @Test @Config(qualifiers = "w840dp-h900dp-xxhdpi") fun wide() = with(rule) {
        shot("tab-map-wide") { TabMapContent("storefront", "Laptop · 4 panes", tiles(), {}, {}) }
    }

    @Test fun `a stale tile keeps its last text and says so`() = with(rule) {
        val stale = tiles().map { if (it.name == "pricing") it.copy(stale = true) else it }
        shot("tab-map-stale") { TabMapContent("storefront", "Laptop · 4 panes", stale, {}, {}) }
    }

    @Test fun `two columns on a phone, a third when the window is wide`() {
        assertEquals(2, TabMapGrid.columns(393.dp))
        assertEquals(3, TabMapGrid.columns(840.dp))
        assertEquals(2, TabMapGrid.columns(599.dp))
        assertEquals(3, TabMapGrid.columns(600.dp))
    }
}
