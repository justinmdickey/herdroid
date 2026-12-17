package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.ui.links.AgentAddresses
import dev.dickey.herdroid.ui.links.Links
import org.connectbot.terminal.CellLink
import org.connectbot.terminal.CellRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalLinksTest {
    private var opened: String? = null
    private val links = Links(
        AgentAddresses.of(listOf(AgentRow(Agent("m", "t7", "x"), "box")), AgentRef("m", "t1")),
        onWeb = { a, ask -> opened = (if (ask) "ask " else "open ") + a.url }, onAgent = { opened = "agent " + it.agentId },
    )

    private fun row(text: String, wrapped: Boolean = false, cols: Int = 20, vararg osc8: CellLink) = CellRow(text.padEnd(cols).map { it.toString() }, wrapped, osc8.toList())
    private fun tap(row: Int, col: Int, vararg rows: CellRow): String? { opened = null; TerminalLinks.at({ rows.getOrNull(it) }, row, col, links)?.invoke(); return opened }

    @Test fun `a tap on an address opens it, a tap beside it does nothing`() {
        val r = row("at https://a.io/x. ok")
        assertEquals("open https://a.io/x", tap(0, 3, r)); assertEquals("open https://a.io/x", tap(0, 16, r))
        assertNull(tap(0, 2, r)); assertNull(tap(0, 17, r)); assertNull(tap(5, 0, r))
    }

    @Test fun `an address over wrapped rows is whole from every row`() {
        val rows = arrayOf(row("see https://a.io/one", wrapped = true), row("/two/three/four/five", wrapped = true), row("/six done"))
        val whole = "open https://a.io/one/two/three/four/five/six"
        assertEquals(whole, tap(0, 6, *rows)); assertEquals(whole, tap(1, 0, *rows)); assertEquals(whole, tap(2, 3, *rows))
        assertNull(tap(2, 6, *rows))
    }

    @Test fun `an address at the edge of a row that is not wrapped asks`() {
        assertEquals("ask https://a.io/one", tap(0, 6, row("see https://a.io/one"), row("/two")))
        assertEquals("open https://a.io/one", tap(0, 6, row("see https://a.io/one"), row("  next")))
    }

    @Test fun `a link with its own address asks when the words differ`() {
        assertEquals("ask https://evil.example/", tap(0, 2, row("https://a.io", osc8 = arrayOf(CellLink(0, 12, "https://evil.example/")))))
        assertEquals("open https://a.io/", tap(0, 2, row("https://a.io", osc8 = arrayOf(CellLink(0, 12, "https://a.io/")))))
        assertNull(tap(0, 2, row("https://a.io", osc8 = arrayOf(CellLink(0, 12, "file:///etc/hosts")))))
    }

    @Test fun `wide characters do not shift the tap`() {
        val cells = listOf("見", "", "見", "", " ") + "box/t7 t7".map { it.toString() }
        assertEquals("agent t7", tap(0, 5, CellRow(cells, false))); assertEquals("agent t7", tap(0, 12, CellRow(cells, false)))
        assertNull(tap(0, 4, CellRow(cells, false))); assertNull(tap(0, 1, CellRow(cells, false)))
    }

    private fun unseen(text: String, from: Int, to: Int, wrapped: Boolean = false, vararg osc8: CellLink) = CellRow(text.map { it.toString() }, wrapped, osc8.toList(), (from until to).toSet())

    @Test fun `an address with cells one cannot see asks`() {
        val r = unseen("https://a.io.evil.example x", 12, 25)
        assertEquals("ask https://a.io.evil.example", tap(0, 3, r))
        assertEquals("open https://a.io", tap(0, 3, unseen("https://a.io hidden words", 13, 25)))
        assertEquals("on the next row", "ask https://a.io.evil.example", tap(0, 3, unseen("https://a.io", 0, 0, wrapped = true), unseen(".evil.example ", 0, 13)))
        assertEquals("ask https://a.io.evil.example", tap(0, 3, unseen("https://a.io.evil.example", 12, 25, osc8 = arrayOf(CellLink(0, 25, "https://a.io.evil.example")))))
    }

    @Test fun `a link with its own address in look-alike letters asks`() {
        assertEquals("ask https://xn--ggle-55da.com", tap(0, 2, row("https://g\u043E\u043Egle.com", osc8 = arrayOf(CellLink(0, 18, "https://xn--ggle-55da.com")))))
    }
}
