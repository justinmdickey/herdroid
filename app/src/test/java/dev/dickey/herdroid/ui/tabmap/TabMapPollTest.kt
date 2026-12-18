package dev.dickey.herdroid.ui.tabmap

import dev.dickey.herdroid.backend.ScreenText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabMapPollTest {

    private fun screen(vararg lines: String) = ScreenText(lines.joinToString("\n"))

    @Test fun `a fast read updates its tile while a slow one is still running`() = runTest {
        val slow = CompletableDeferred<Unit>()
        val seen = mutableMapOf<String, TileRead>()
        suspend fun read(id: String): ScreenText {
            if (id == "slow") slow.await()
            return screen("line of $id")
        }
        val pass = launch {
            TabMapPoll.refreshOnce(listOf("fast", "slow"), { read(it) }) { id, r -> seen[id] = TabMapPoll.merge(seen[id], r) }
        }
        runCurrent()
        assertEquals(listOf("line of fast"), seen["fast"]!!.lines)
        assertEquals(null, seen["slow"])
        slow.complete(Unit)
        pass.join()
        assertEquals(listOf("line of slow"), seen["slow"]!!.lines)
    }

    @Test fun `a failing read keeps the last text and marks the tile stale`() = runTest {
        var fail = false
        val seen = mutableMapOf<String, TileRead>()
        suspend fun read(id: String): ScreenText {
            if (fail) throw RuntimeException("link down")
            return screen("old")
        }
        suspend fun pass() = TabMapPoll.refreshOnce(listOf("t"), { read(it) }) { id, r -> seen[id] = TabMapPoll.merge(seen[id], r) }
        pass()
        assertEquals(listOf("old"), seen["t"]!!.lines)
        fail = true
        pass()
        assertEquals(listOf("old"), seen["t"]!!.lines)   // the last good text stays
        assertTrue(seen["t"]!!.stale)
        fail = false
        pass()
        assertTrue(!seen["t"]!!.stale)                  // a good read clears it
    }

    @Test fun `the poll reads on the interval and stops when the map is no longer shown`() = runTest {
        var passes = 0
        var shown = true
        val loop = launch {
            TabMapPoll.poll(listOf("t"), { screen("x") }, { _, _ -> passes++ }) { shown }
        }
        runCurrent()
        assertEquals(1, passes)
        advanceTimeBy(TabMapPoll.INTERVAL_MS)
        runCurrent()
        assertEquals(2, passes)
        shown = false
        advanceTimeBy(TabMapPoll.INTERVAL_MS)
        runCurrent()
        assertEquals(2, passes)   // no more reads once it is not shown
        loop.cancel()
    }
}