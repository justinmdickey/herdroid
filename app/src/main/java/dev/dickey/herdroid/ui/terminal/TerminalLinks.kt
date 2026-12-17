package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.ui.links.FoundLink
import dev.dickey.herdroid.ui.links.Links
import dev.dickey.herdroid.ui.links.WebAddress
import org.connectbot.terminal.CellRow

/** The link under a tapped cell of the live terminal. */
object TerminalLinks {
    /** Rows read above and below the tapped one while the terminal says they are one line. */
    private const val MAX_ROWS = 60

    /** What a tap on the cell at [row] and [col] opens, as a call to make; null when there is no link. [rows] gives a row by number, null past the ends. */
    fun at(rows: (Int) -> CellRow?, row: Int, col: Int, links: Links): (() -> Unit)? {
        val tapped = rows(row) ?: return null
        tapped.links.firstOrNull { col >= it.start && col < it.end }?.let { l ->
            val address = WebAddress.parse(l.url) ?: return null   // it says where it goes, and that is nothing we open
            val shown = tapped.cells.subList(l.start.coerceIn(0, tapped.cells.size), l.end.coerceIn(0, tapped.cells.size)).joinToString("")
            return { links.open(address, shown, unsure = tapped.unseen.any { it >= l.start && it < l.end }) }
        }
        // The whole line, over every row it is wrapped on.
        var first = row
        while (row - first < MAX_ROWS && rows(first - 1)?.wrapped == true) first--
        val text = StringBuilder()
        val unseen = ArrayList<Int>()   // places in the text
        var at = -1
        var ends = -1   // where the tapped line fills its last row, with more text right under it
        var r = first
        while (r - row <= MAX_ROWS) {
            val line = rows(r) ?: break
            line.cells.forEachIndexed { c, s -> if (r == row && c == col) at = if (s.isEmpty()) text.length - 1 else text.length; if (c in line.unseen) unseen += text.length; text.append(s) }
            if (!line.wrapped) {
                if (line.cells.lastOrNull()?.isBlank() == false && rows(r + 1)?.cells?.firstOrNull()?.isBlank() == false) ends = text.length
                break
            }
            r++
        }
        val link = links.find(text.toString()).firstOrNull { at >= it.start && at < it.end } ?: return null
        // A program that breaks its lines itself leaves half an address at the edge, or hides a part of one: ask, so all of it is seen.
        val sure = if (link is FoundLink.Web && (link.end == ends || unseen.any { it >= link.start && it < link.end })) link.copy(unsure = true) else link
        return { links.open(sure) }
    }
}
