package dev.dickey.herdroid.ui.search

import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.ui.text.AnsiRun
import kotlin.coroutines.cancellation.CancellationException

/** One line of an agent's output. */
class LogLine(val runs: List<AnsiRun>) {
    val text: String = if (runs.size == 1) runs[0].text else runs.joinToString("") { it.text }
    val folded: String by lazy { TextSearch.fold(text) }
}

/** An agent's output as far as it was read: [first] is the number of the first line. [cut]: there is, or may be, older output that was not read. */
class OutputLog(val first: Long, val lines: List<LogLine>, val cut: Boolean) {
    val cols: Int by lazy { lines.maxOfOrNull { it.text.codePointCount(0, it.text.length) } ?: 0 }

    fun find(words: String): List<Match> {
        val w = TextSearch.fold(words)
        val out = ArrayList<Match>()
        lines.forEachIndexed { i, l -> for (at in TextSearch.starts(l.folded, w)) out += Match(listOf(Span(first + i, at, at + w.length))) }
        return out
    }

    /** This log with the newest [lines] laid over its end; null when it cannot be told where they belong. */
    fun with(lines: List<LogLine>): OutputLog? {
        val at = place(this.lines, lines) ?: return null
        return OutputLog(first, this.lines.subList(0, at) + lines, cut)
    }

    companion object {
        /** Lines that must be the same to know a place again. */
        private const val SAME = 40

        /**
         * Where in [old] the lines of [new] begin, when [new] goes on at least as far as [old]. Only the start of [new] is compared: its end is
         * the screen, which programs draw over. Null when it is nowhere, or in more than one place.
         */
        internal fun place(old: List<LogLine>, new: List<LogLine>): Int? {
            val head = new.subList(0, minOf(SAME, new.size))
            if (head.all { it.text.isBlank() }) return null
            var found: Int? = null
            for (k in 0..old.size - head.size) {
                if (head.indices.all { old[k + it].text == head[it].text }) { if (found != null) return null; found = k }
            }
            return found
        }
    }
}

/**
 * Keeps an [OutputLog] while a search is open. The screen is read every few seconds anyway, with a little history ([feed]). The whole history
 * is read once and those short reads are laid over its end; it is read again only when they no longer fit. [read] is the backend's own read.
 *
 * How far a read goes: the Herdr TUI gives 1,000 lines at most, whatever is asked, and says when there were more. herdr-core has no limit that
 * we know of, so an answer as long as what was asked counts as cut too.
 */
class LogReader(private val palette: IntArray, private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }, private val read: suspend (lines: Int) -> ScreenText) {
    private var log: OutputLog? = null
    private var deepAt: Long? = null
    /** [log] goes back as far as a read can. */
    private var whole = false

    /** The whole history still has to be read: call [feed] again after [AGAIN_MS], also when nothing new came. */
    var wantsMore = false; private set

    /** [screen] was read with [asked] lines of history. [onLog] gets what is known so far, at once, and again when the long read is in. */
    suspend fun feed(screen: ScreenText, asked: Int, onLog: suspend (OutputLog) -> Unit) {
        val lines = parse(screen)
        if (covers(screen, asked)) { whole = true; wantsMore = false; return put(renumbered(log, lines, cut = false), onLog) }
        val joined = if (whole) log?.with(lines) else null
        if (joined != null) { wantsMore = false; return put(trimmed(joined), onLog) }
        wantsMore = true
        // Until the history is there, this short read is all that is known.
        if (!whole) put(renumbered(log, lines, cut = true), onLog)
        deepAt?.let { if (nowMs() - it < AGAIN_MS) return }
        deepAt = nowMs()
        for (n in DEEP) {
            val all = try { read(n) } catch (e: CancellationException) { throw e } catch (e: Exception) { continue }
            whole = true; wantsMore = false
            return put(renumbered(log, parse(all), cut = !covers(all, n)), onLog)
        }
        whole = false
        put(renumbered(log, lines, cut = true), onLog)
    }

    private suspend fun put(l: OutputLog, onLog: suspend (OutputLog) -> Unit) { log = l; onLog(l) }

    private fun parse(s: ScreenText) = dev.dickey.herdroid.ui.text.ScreenPrep.rows(s.text, palette).map(::LogLine)

    private fun covers(s: ScreenText, asked: Int) = s.complete && s.text.count { it == '\n' } < asked - 1

    private fun trimmed(l: OutputLog): OutputLog {
        val over = l.lines.size - MOST
        return if (over <= 0) l else OutputLog(l.first + over, l.lines.subList(over, l.lines.size).toList(), cut = true)
    }

    /** [lines] in the place of [old], with the numbers its lines had. */
    private fun renumbered(old: OutputLog?, lines: List<LogLine>, cut: Boolean): OutputLog {
        if (old == null) return OutputLog(0, lines, cut)
        OutputLog.place(old.lines, lines)?.let { return OutputLog(old.first + it, lines, cut) }
        OutputLog.place(lines, old.lines)?.let { return OutputLog(old.first - it, lines, cut) }
        return OutputLog(old.first + old.lines.size - lines.size, lines, cut)
    }

    companion object {
        /** Asked for in this order until one is answered. */
        val DEEP = listOf(10_000, 1_000)
        const val AGAIN_MS = 10_000L
        /** Lines kept while output goes on. */
        const val MOST = 12_000
    }
}
