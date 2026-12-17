package dev.dickey.herdroid.ui.terminal

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.SearchUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.terminal.TERMINAL_HISTORY
import org.connectbot.terminal.TerminalMarks
import org.connectbot.terminal.TerminalPage
import org.connectbot.terminal.TerminalScrollHandle
import org.connectbot.terminal.TerminalSearcher

/** The open search of the live terminal: searches again as output comes, and keeps the view on the current match. One per search. */
@Stable
class TerminalFinder(words: String, private val scroll: TerminalScrollHandle) {
    var words by mutableStateOf(words)
    private var page by mutableStateOf<TerminalPage?>(null)
    private var searched by mutableStateOf<TerminalPage?>(null)
    private var hits by mutableStateOf(Hits())

    private val hold = ViewHold()
    private var views = 0
    /** The current match has to be brought into view as soon as the view can be moved. */
    private var show = false

    val ui: SearchUi get() = SearchUi.of(words, hits, page?.let(::note))
    val marks: TerminalMarks? get() { val p = page ?: return null; return searched?.let { TerminalMarks(it, hits, p) } }

    fun next() = move(hits.next())
    fun previous() = move(hits.previous())
    private fun move(to: Hits) { hits = to; show = true; settle() }

    /** [pages] is every state of the terminal ([org.connectbot.terminal.pages]). */
    suspend fun run(pages: Flow<TerminalPage>) = coroutineScope {
        launch { pages.collect { page = it } }
        launch { snapshotFlow { page?.at(scroll) to scroll.views }.collect { settle() } }
        val searcher = TerminalSearcher()
        snapshotFlow { page to words }.conflate().collect { (p, w) ->
            if (p == null) return@collect
            val list = withContext(Dispatchers.Default) { searcher.find(p, w) }
            if (w != words) return@collect
            val before = searched
            val anew = before == null || before.rows != p.rows || before.cols != p.cols || before.fullScreen != p.fullScreen
            if (anew || w != hits.words || hits.waiting) show = true
            hits = hits.with(w, list, rewrapped = before != null && before.cols != p.cols)
            searched = p
            settle()
            delay(GAP_MS)
        }
    }

    private fun settle() {
        val at = page?.at(scroll) ?: return
        if (views != scroll.views) { views = scroll.views; hold.reset(); show = true }
        val match = hits.now
        var back = hold.follow(at)
        if (show && match != null) { back = hold.show(match.line, at); show = false }
        scroll.scrollTo(back)
    }

    private companion object {
        /** Output can come with every frame: searching has a pause in between. */
        const val GAP_MS = 100L

        /** The terminal only has what came since it was opened, and what the server sent of before: say how much that is. */
        fun note(p: TerminalPage): String =
            if (p.fullScreen || p.history == 0) SearchUi.SCREEN_ONLY else SearchUi.lastLines(if (p.history >= TERMINAL_HISTORY) TERMINAL_HISTORY else p.history + p.rows)
    }
}
