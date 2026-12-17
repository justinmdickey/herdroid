@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import dev.dickey.herdroid.ui.links.hardToSee
import kotlin.math.ceil

/** A hyperlink a program put on its text with OSC 8: the columns from [start] until [end]. */
data class CellLink(val start: Int, val end: Int, val url: String)

/**
 * One row of the terminal: the text of every cell ("" for the second half of a wide character), and whether it runs on in the next row.
 * [unseen] are the columns with text in a colour one cannot see.
 */
class CellRow(val cells: List<String>, val wrapped: Boolean, val links: List<CellLink> = emptyList(), val unseen: Set<Int> = emptySet())

/**
 * Which cell is under a finger, and what the rows around it say. termlib 0.4.0 has no hook for a tap at a cell: it only says that there
 * was a tap. This reads its screen (the same internals, at compile time, as [TerminalScrollHandle]) and measures a cell as termlib does.
 */
class TerminalCells {
    private var emulator: TerminalEmulatorImpl? = null
    private var paint: TerminalTextPaint? = null
    internal var width = 0f; private set
    internal var height = 0f; private set
    /** Where the last finger came down. */
    internal var down = Offset.Unspecified

    internal fun attach(e: TerminalEmulator?, typeface: Typeface, sizePx: Float) {
        emulator = e as? TerminalEmulatorImpl
        paint = TerminalTextPaint(typeface, sizePx).also {
            width = it.measureText("M")
            height = ceil(it.fontMetrics.descent - it.fontMetrics.ascent)
        }
    }

    /** The row (counted from the oldest line kept) and column at a point of the view, scrolled up [back] lines; null when it is on no cell. */
    internal fun at(x: Float, y: Float, back: Int): Pair<Int, Int>? {
        val screen = emulator?.snapshot?.value ?: return null
        if (width <= 0f || height <= 0f || x < 0f || y < 0f) return null
        val col = (x / width).toInt(); val row = (y / height).toInt()
        if (col >= screen.cols || row >= screen.rows) return null
        val index = (screen.scrollback.size - back + row).coerceAtLeast(0)
        // Right-to-left text is drawn in another order than it is stored.
        val stored = paint?.layout(screen.getLine(index).cells, width)?.logicalColumn(col) ?: col
        return index to stored
    }

    /** As above, for a view that shows what [scroll] says. */
    fun at(x: Float, y: Float, scroll: TerminalScrollHandle): Pair<Int, Int>? = at(x, y, scroll.back)

    /** Where the stored columns from [start] until [end] are drawn: one stretch, or one per cell in a row with right-to-left text. */
    internal fun drawn(cells: PackedCells, start: Int, end: Int): List<IntRange> {
        val shaped = paint?.layout(cells, width) ?: return listOf(start until end)
        return (start until end).map { shaped.visualColumn(it).let { v -> v..v } }
    }

    internal fun linkUnderFinger(scroll: TerminalScrollHandle): String? =
        at(down.x, down.y, scroll.back)?.let { (row, col) -> row(row)?.links?.firstOrNull { col >= it.start && col < it.end }?.url }

    fun row(index: Int): CellRow? {
        val screen = emulator?.snapshot?.value ?: return null
        if (index !in 0 until screen.scrollback.size + screen.lines.size) return null
        val line = screen.getLine(index)
        val cells = line.cells
        return CellRow(
            cells = cells.texts(),
            wrapped = line.softWrapped,
            links = line.semanticSegments.filter { it.semanticType == SemanticType.HYPERLINK && !it.metadata.isNullOrEmpty() }.map { CellLink(it.startCol, it.endCol, it.metadata!!) },
            unseen = cells.unseen(),
        )
    }
}

/** The text of every cell; "" for the second half of a wide character. */
internal fun PackedCells.texts(): List<String> = indices.map { c -> if (width(c) == 0) "" else if (blank(c) || placeholder(c)) " " else buildString { appendCellText(this, c) } }

/** The columns whose text is drawn in (nearly) the colour behind it. Reversed text swaps the two, which changes nothing here. */
internal fun PackedCells.unseen(): Set<Int> =
    indices.filterTo(HashSet()) { c -> width(c) != 0 && !blank(c) && !placeholder(c) && hardToSee(foreground(c).toArgb(), background(c).toArgb()) }
