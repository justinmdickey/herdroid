package dev.dickey.herdroid.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabMapTest {

    private fun row(id: String, name: String) = AgentRow(Agent("m", id, name), "Laptop")

    @Test fun `tiles follow the document's order, and a terminal that no longer exists is gone`() {
        val tiles = TabMap.tiles(listOf("t3", "t4", "t11", "t8"), listOf(row("t4", "release"), row("t8", "pricing"), row("t3", "tests")))
        assertEquals(listOf("t3", "t4", "t11", "t8"), tiles.map { it.terminalId })
        assertEquals("tests", tiles[0].row!!.agent.name)
        assertEquals("release", tiles[1].row!!.agent.name)
        assertTrue(tiles[2].gone)
        assertEquals(null, tiles[2].row)
        assertFalse(tiles[3].gone)
    }

    @Test fun `an empty tab has no tiles`() {
        assertEquals(emptyList<TabMap.Tile>(), TabMap.tiles(emptyList(), listOf(row("t1", "a"))))
    }

    @Test fun `last lines are the newest six non-blank ones, without escapes or trailing space`() {
        val screen = "one  \n\n   \n  three\nfour\n\u001B[31mfive\u001B[0m\nsix\nseven\neight\n"
        // Trailing space goes, indentation stays: the terminal put it there.
        assertEquals(listOf("  three", "four", "five", "six", "seven", "eight"), TabMap.lastLines(screen))
    }

    @Test fun `an empty screen gives no lines`() {
        assertEquals(emptyList<String>(), TabMap.lastLines(""))
        assertEquals(emptyList<String>(), TabMap.lastLines("\n  \n\n"))
    }

    @Test fun `fewer lines than the tile shows are all shown, in order`() {
        assertEquals(listOf("only"), TabMap.lastLines("only\n\n"))
    }

    @Test fun `a long line stays whole`() {
        val long = "x".repeat(500)
        assertEquals(listOf(long), TabMap.lastLines(long))
    }

    @Test fun `neighbour steps through the tab's terminals and stops at its ends`() {
        val layout = SpaceLayout(listOf(SpaceInfo("sp", "s", "~/s", listOf(TabInfo("tb", "", listOf("a", "b", "c")), TabInfo("other", "", listOf("z"))))))
        assertEquals("b", TabMap.neighbour("a", 1, layout))
        assertEquals("b", TabMap.neighbour("c", -1, layout))
        assertEquals(null, TabMap.neighbour("c", 1, layout))    // the end
        assertEquals(null, TabMap.neighbour("a", -1, layout))   // the start
        assertEquals(null, TabMap.neighbour("q", 1, layout))    // no tab holds it
        assertEquals(null, TabMap.neighbour("a", 1, null))
        assertEquals(null, TabMap.neighbour("z", 1, layout))    // a tab of one has no neighbour
    }

    @Test fun `osc escapes and SGR alike go`() {
        assertEquals(listOf("saved"), TabMap.lastLines("\u001B]0;title\u0007saved\u001B[0m\u001B[1;32m"))
    }
}