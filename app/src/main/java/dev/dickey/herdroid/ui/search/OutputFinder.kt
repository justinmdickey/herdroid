package dev.dickey.herdroid.ui.search

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.ui.theme.TerminalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The open search of an agent's screen text. One per search. [history] reads that many lines of it from the backend. */
@Stable
class OutputFinder(words: String, history: suspend (lines: Int) -> ScreenText) {
    var words by mutableStateOf(words)
    /** What was read last, before it is searched. */
    private var read by mutableStateOf<OutputLog?>(null)
    /** What is shown, and what was found in it: these two belong together. */
    var log by mutableStateOf<OutputLog?>(null); private set
    var hits by mutableStateOf(Hits()); private set

    private val reader = LogReader(TerminalPalette.ANSI, read = history)

    val ui: SearchUi get() = SearchUi.of(words, hits, log?.takeIf { it.cut }?.let { SearchUi.lastLines(it.lines.size) })

    fun next() { hits = hits.next() }
    fun previous() { hits = hits.previous() }

    /** [screen] is the read the agent screen makes every few seconds, with [asked] lines of history. */
    suspend fun run(asked: Int, screen: () -> ScreenText?) = coroutineScope {
        launch {
            while (true) {
                val s = snapshotFlow(screen).first { it != null }!!
                withContext(Dispatchers.Default) { reader.feed(s, asked) { l -> read = l } }
                withTimeoutOrNull(if (reader.wantsMore) LogReader.AGAIN_MS else Long.MAX_VALUE) { snapshotFlow(screen).first { it !== s } }
            }
        }
        snapshotFlow { read to words }.conflate().collect { (l, w) ->
            if (l == null) return@collect
            val list = withContext(Dispatchers.Default) { l.find(w) }
            if (w != words) return@collect
            hits = hits.with(w, list); log = l
        }
    }
}
