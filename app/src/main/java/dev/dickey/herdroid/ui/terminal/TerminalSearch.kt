package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.ui.search.Match
import dev.dickey.herdroid.ui.search.Span
import dev.dickey.herdroid.ui.search.TextSearch

/** The text of one row of the terminal, ready to be searched, with the column every character stands in. [wrapped]: it runs on in the next row. */
class SearchRow(cells: List<String>, val wrapped: Boolean) {
    /** The first column is the start of a wide character. */
    private val wideStart = cells.size > 1 && cells[1].isEmpty()
    private val blankEnd = cells.lastOrNull()?.isBlank() == true && cells.last().isNotEmpty()
    private val startsWithText = cells.firstOrNull()?.isNotBlank() == true
    /** Text up to the last column, and up to the one before it. */
    private val full = cells.lastOrNull { it.isNotEmpty() }?.isNotBlank() == true
    private val fullButOne = blankEnd && cells.subList(0, cells.size - 1).lastOrNull { it.isNotEmpty() }?.isNotBlank() == true
    private val text: String
    private val cols: IntArray
    /** The column after each character: a wide one takes two. */
    private val ends: IntArray

    init {
        val b = StringBuilder(); val c = ArrayList<Int>(); val e = ArrayList<Int>()
        var i = 0
        while (i < cells.size) {
            var end = i + 1
            while (end < cells.size && cells[end].isEmpty()) end++
            for (ch in cells[i]) { b.append(ch); c += i; e += end }
            i = end
        }
        text = TextSearch.fold(b); cols = c.toIntArray(); ends = e.toIntArray()
    }

    /**
     * This row and the [next] one are one line. The terminal does not always know: herdr-core draws plain rows when the size changes, as it
     * does when the keyboard opens. So a row without room for what the next one starts with counts too.
     */
    private fun runsOnIn(next: SearchRow): Boolean = wrapped || next.startsWithText && (full || fullButOne && next.wideStart)

    companion object {
        /** The matches of [words] in [rows], whose first one has the number [first]. Rows that are one line are searched as one. */
        fun find(rows: List<SearchRow>, first: Long, words: String): List<Match> {
            val w = TextSearch.fold(words)
            if (w.isBlank()) return emptyList()
            val out = ArrayList<Match>()
            var r = 0
            while (r < rows.size) {
                var last = r
                while (last < rows.lastIndex && rows[last].runsOnIn(rows[last + 1])) last++
                if (last == r) {
                    val row = rows[r]
                    // The padding at the end of a row is no text.
                    val text = if (row.wrapped) row.text else row.text.trimEnd()
                    for (at in TextSearch.starts(text, w)) out += Match(listOf(Span(first + r, row.cols[at], row.ends[at + w.length - 1])))
                } else {
                    val line = StringBuilder()
                    val begins = IntArray(last - r + 1)
                    for (k in r..last) {
                        begins[k - r] = line.length
                        // A wide character that did not fit leaves the last column empty: that gap is not in the text.
                        val gap = k < last && rows[k].blankEnd && rows[k + 1].wideStart
                        line.append(if (gap) rows[k].text.dropLast(1) else rows[k].text)
                    }
                    var k0 = r   // a screen full of text is one long line: go through its rows once
                    for (at in TextSearch.starts(line.trimEnd().toString(), w)) {
                        val end = at + w.length
                        val spans = ArrayList<Span>()
                        while (k0 < last && begins[k0 - r + 1] <= at) k0++
                        for (k in k0..last) {
                            if (begins[k - r] >= end) break
                            val row = rows[k]
                            val from = maxOf(at, begins[k - r]) - begins[k - r]
                            val to = minOf(end, if (k < last) begins[k - r + 1] else line.length) - begins[k - r]
                            if (from < to) spans += Span(first + k, row.cols[from], row.ends[to - 1])
                        }
                        out += Match(spans)
                    }
                }
                r = last + 1
            }
            return out
        }
    }
}

/**
 * Gives every line of the terminal a number that stays. The terminal keeps its last 1,000 lines of history and counts them from the oldest,
 * so once it is full every new line gives all others another place.
 */
class LineNumbers {
    private var old: List<Any> = emptyList()
    /** The number of the oldest line kept. */
    var first = 0L; private set

    /** [history] has one object per line, the same object for as long as the line is kept. [resized]: lines may have moved from the history back to the screen. */
    fun update(history: List<Any>, resized: Boolean = false): Long {
        val before = old
        old = history
        if (before.isEmpty()) return first
        val head = history.firstOrNull()
        if (head == null) { if (!resized) first += before.size }   // cleared
        else if (head !== before[0]) first += before.indexOfFirst { it === head }.let { if (it < 0) before.size else it }
        return first
    }
}

/** Where the view is: the number of the oldest line, the lines of history, the rows on screen, and how many lines it is scrolled [back]. */
data class ViewAt(val first: Long, val history: Int, val rows: Int, val back: Int) {
    val top: Long get() = first + history - back
}

/**
 * Keeps the lines in view where they are while a search is open and output keeps coming. Every call answers how far back the view has to
 * be scrolled now. Scrolling to the newest line lets go: the view follows the output again.
 */
class ViewHold {
    private var top: Long? = null
    private var last: ViewAt? = null

    /** Something changed: output, or a finger that scrolls. */
    fun follow(at: ViewAt): Int {
        // termlib moves with the lines that are added to its history, but not with the ones a full history drops.
        val expected = last?.let { if (it.back == 0) 0 else (it.back + at.history - it.history).coerceIn(0, at.history) } ?: at.back
        if (at.back != expected) top = if (at.back == 0) null else at.top
        return to(at)
    }

    /** Brings [line] into view, unless it is there. */
    fun show(line: Long, at: ViewAt): Int {
        val now = top ?: at.top
        top = if (line in now until now + at.rows) now else line - at.rows / 3
        return to(at)
    }

    /** The view is a new one, at the newest line. */
    fun reset() { top = null; last = null }

    private fun to(at: ViewAt): Int {
        val back = top?.let { (at.first + at.history - it).coerceIn(0L, at.history.toLong()).toInt() } ?: at.back
        last = at.copy(back = back)
        if (top != null) top = last?.top
        return back
    }
}
