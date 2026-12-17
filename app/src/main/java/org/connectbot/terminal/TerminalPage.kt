@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.Match
import dev.dickey.herdroid.ui.terminal.LineNumbers
import dev.dickey.herdroid.ui.terminal.SearchRow
import dev.dickey.herdroid.ui.terminal.ViewAt
import dev.dickey.herdroid.ui.theme.Accent
import java.util.IdentityHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** termlib 0.4.0 keeps this many lines of history (`ScrollbackHistory(limit = 1000)`), and has no setting for it. */
const val TERMINAL_HISTORY = 1_000

/** All that the terminal holds at one moment: its history and its screen. [first] is the number of the oldest line ([LineNumbers]). */
class TerminalPage internal constructor(internal val screen: TerminalSnapshot, val first: Long) {
    val rows: Int get() = screen.rows
    val cols: Int get() = screen.cols
    val history: Int get() = screen.scrollback.size
    /** A full-screen program: it has no history here. The history kept is of what ran before it. */
    val fullScreen: Boolean get() = screen.alternateScreen

    internal fun cells(line: Long): PackedCells? {
        val i = line - first
        if (i < 0 || i >= history + screen.lines.size) return null
        return screen.getLine(i.toInt()).cells
    }

    /** Where the view is; null while it does not show this page (yet). */
    fun at(scroll: TerminalScrollHandle): ViewAt? = if (scroll.history == history) ViewAt(first, history, rows, scroll.back) else null
}

/** Every state of the terminal from now on, at the frame in which the terminal view shows it. */
fun TerminalEmulator.pages(): Flow<TerminalPage> = flow {
    val emulator = this@pages as? TerminalEmulatorImpl ?: return@flow
    val numbers = LineNumbers()
    var size: Pair<Int, Int>? = null
    emulator.snapshot.collect {
        withFrameNanos { }
        val s = emulator.snapshot.value
        val now = s.rows to s.cols
        emit(TerminalPage(s, numbers.update(s.lineIds(), resized = size != null && size != now)))
        size = now
    }
}

/** One object per line of history that is the same for as long as the line is kept: a line with an image is copied, its cells are not. */
internal fun TerminalSnapshot.lineIds(): List<Any> = object : AbstractList<Any>() {
    override val size: Int get() = scrollback.size
    override fun get(index: Int): Any = scrollback[index].cells
}

/** Searches pages. Keeps the rows of the last page, since most of them are in the next one too. */
class TerminalSearcher {
    private var known = IdentityHashMap<PackedCells, SearchRow>()

    fun find(page: TerminalPage, words: String): List<Match> {
        if (words.isBlank()) return emptyList()
        val s = page.screen
        val lines: List<TerminalLine> = if (page.fullScreen) s.lines else s.scrollback + s.lines
        val next = IdentityHashMap<PackedCells, SearchRow>(lines.size * 2)
        val rows = lines.map { l -> (known[l.cells]?.takeIf { it.wrapped == l.softWrapped } ?: SearchRow(l.cells.texts(), l.softWrapped)).also { next[l.cells] = it } }
        known = next
        return SearchRow.find(rows, page.first + if (page.fullScreen) page.history else 0, words)
    }
}

/** What a search found in [page]; [now] is what the terminal shows at this moment. */
class TerminalMarks(val page: TerminalPage, val hits: Hits, val now: TerminalPage)

/**
 * Draws the matches over the terminal: termlib has no marks of its own. A line that has changed since it was searched gets none until it is
 * searched again, so a mark is never on the wrong words.
 */
internal fun Modifier.terminalMarks(cells: TerminalCells, scroll: TerminalScrollHandle, marks: () -> TerminalMarks?): Modifier = drawWithContent {
    drawContent()
    val m = marks() ?: return@drawWithContent
    val at = m.now.at(scroll) ?: return@drawWithContent
    clipRect { drawMarks(m, at.top, cells) }
}

internal fun DrawScope.drawMarks(m: TerminalMarks, top: Long, cells: TerminalCells) {
    val w = cells.width; val h = cells.height
    for ((span, current) in m.hits.on(top, top + m.now.rows - 1)) {
        // With the type left out, or with `?: continue`, the compiler casts to a class that does not exist: termlib's types are internal.
        val line: PackedCells? = m.now.cells(span.line)
        if (line == null || line != m.page.cells(span.line)) continue
        for (r in cells.drawn(line, span.start, span.end)) {
            val place = Offset(r.first * w, (span.line - top) * h); val size = Size((r.last - r.first + 1) * w, h)
            drawRect(Accent.copy(alpha = if (current) 0.45f else 0.25f), place, size)
            if (current) drawRect(Accent, place, size, style = Stroke(1.5.dp.toPx()))
        }
    }
}
