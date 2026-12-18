package dev.dickey.herdroid.ui.tabmap

import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.TabMap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How a tile's screen reads: [lines] the last lines to show, [stale] true when the last read failed and [lines] are the last ones that worked. */
data class TileRead(val lines: List<String>, val stale: Boolean = false)

/**
 * The tile refresh: every terminal of the tab is read on its own coroutine, so one slow or failing read holds up no other tile — a tile
 * whose read fails keeps the lines its last good read gave and says it is stale. Reads only: nothing is attached, nothing is resized.
 */
object TabMapPoll {

    /** How long a tile waits between reads while the map is on screen. */
    const val INTERVAL_MS = 2_000L

    /** The merge a tile makes with a read: a good read replaces what it showed, a failed one keeps the last lines and marks stale. */
    fun merge(previous: TileRead?, now: TileRead): TileRead = if (now.stale) TileRead(previous?.lines.orEmpty(), stale = true) else now

    /** One pass over the terminals. Each read runs alone; [set] takes the outcome as it comes (merge with [merge] to keep a failed tile's text). */
    suspend fun refreshOnce(ids: List<String>, read: suspend (String) -> ScreenText, set: (String, TileRead) -> Unit) {
        coroutineScope {
            for (id in ids) launch {
                val r = try { Result.success(read(id)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
                set(id, r.fold({ TileRead(TabMap.lastLines(it.text)) }, { TileRead(emptyList(), stale = true) }))
            }
        }
    }

    /**
     * The refresh loop: a pass, then a wait, while [shown] holds. It stops when the map leaves the screen (the caller's effect is
     * cancelled) or [shown] goes false — the route ties that to the window being resumed, so the app in the background reads nothing.
     */
    suspend fun poll(ids: List<String>, read: suspend (String) -> ScreenText, set: (String, TileRead) -> Unit, shown: () -> Boolean = { true }) {
        while (shown()) {
            refreshOnce(ids, read, set)
            delay(INTERVAL_MS)
        }
    }
}