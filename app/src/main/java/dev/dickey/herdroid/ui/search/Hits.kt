package dev.dickey.herdroid.ui.search

import dev.dickey.herdroid.backend.AgentRef
import kotlin.math.abs

/** A part of one line that matches: from [start] until [end]. Lines are numbered for good: a line keeps its number when older ones are dropped. */
data class Span(val line: Long, val start: Int, val end: Int)

/** One match. It has more than one span when it runs over wrapped rows. */
data class Match(val spans: List<Span>) {
    val line: Long get() = spans.first().line
    val start: Int get() = spans.first().start

    internal fun compareTo(line: Long, start: Int): Int = if (this.line != line) this.line.compareTo(line) else this.start.compareTo(start)
}

object TextSearch {
    /** [s] with upper and lower case made the same, one character for one, so places in it are places in [s]. */
    fun fold(s: CharSequence): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = s[i].uppercaseChar().lowercaseChar()
        return String(out)
    }

    /** Where [words] begin in [text], both folded. Matches do not overlap. Blank words match nothing. */
    fun starts(text: String, words: String): List<Int> {
        if (words.isBlank()) return emptyList()
        var at = text.indexOf(words)
        if (at < 0) return emptyList()
        val out = ArrayList<Int>()
        while (at >= 0) { out += at; at = text.indexOf(words, at + words.length) }
        return out
    }
}

/**
 * The matches of [words], oldest first, and which one is current. New output makes a new list through [with]: the current match stays the
 * one that was chosen, wherever it now is in the list.
 */
class Hits(val words: String = "", val list: List<Match> = emptyList(), val current: Int = -1, private val chosen: Match? = null, /** Goes up with every [next] and [previous]. */ val steps: Int = 0) {
    val now: Match? get() = list.getOrNull(current)

    /** Nothing was found for these words so far. */
    val waiting: Boolean get() = chosen == null

    /** Towards the newest, then on from the oldest. */
    fun next(): Hits = go(1)

    /** Towards the oldest, then on from the newest. */
    fun previous(): Hits = go(-1)

    private fun go(step: Int): Hits = if (list.isEmpty()) this else (current + step).mod(list.size).let { Hits(words, list, it, list[it], steps + 1) }

    /**
     * The same search over what is there now, or a new one. A new search starts at the newest match. [rewrapped]: the lines were broken
     * anew, so places say nothing, but the matches are still in the same order.
     */
    fun with(words: String, list: List<Match>, rewrapped: Boolean = false): Hits {
        val keep = chosen.takeIf { words == this.words }
        if (list.isEmpty()) return Hits(words, list, -1, keep, steps)
        if (keep == null) return Hits(words, list, list.lastIndex, list.last(), steps)
        if (rewrapped && list.size == this.list.size) return Hits(words, list, current, list[current], steps)
        val i = list.binarySearch { it.compareTo(keep.line, keep.start) }
        if (i >= 0) return Hits(words, list, i, keep, steps)
        // It is not there (a screen that is being drawn again, or a line that was dropped): the nearest one, until it comes back.
        val after = -i - 1
        val near = when {
            after == 0 -> 0
            after > list.lastIndex -> list.lastIndex
            abs(list[after].line - keep.line) < abs(list[after - 1].line - keep.line) -> after
            else -> after - 1
        }
        return Hits(words, list, near, keep, steps)
    }

    /** What to mark on the lines from [first] to [last]; true for the current match. */
    fun on(first: Long, last: Long): List<Pair<Span, Boolean>> {
        var i = list.binarySearch { it.compareTo(first, 0) }.let { if (it < 0) -it - 1 else it }
        while (i > 0 && list[i - 1].spans.last().line >= first) i--
        val out = ArrayList<Pair<Span, Boolean>>()
        while (i < list.size && list[i].line <= last) { for (s in list[i].spans) if (s.line in first..last) out += s to (i == current); i++ }
        return out
    }
}

/** The words last searched for in each terminal, for as long as the app runs. They can be private: never store or log them. */
class SearchWords {
    private val words = HashMap<AgentRef, String>()
    operator fun get(ref: AgentRef): String = words[ref].orEmpty()
    operator fun set(ref: AgentRef, value: String) { if (value.isEmpty()) words.remove(ref) else words[ref] = value }
}
