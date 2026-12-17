package dev.dickey.herdroid.ui.search

import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.ui.theme.TerminalPalette
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogReaderTest {
    private val small = 400

    /** A terminal whose server gives at most [limit] lines, like the Herdr TUI does with 1,000. */
    private class Server(val limit: Int = Int.MAX_VALUE, var failAbove: Int = Int.MAX_VALUE) {
        val lines = ArrayList<String>()
        val asked = ArrayList<Int>()
        fun screen(n: Int): ScreenText = minOf(n, limit).let { ScreenText(lines.takeLast(it).joinToString("\n"), lines.size <= it) }
        fun read(n: Int): ScreenText { asked += n; if (n > failAbove) error("refused"); return screen(n) }
    }

    private var now = 0L
    private var log: OutputLog? = null
    private fun reader(s: Server) = LogReader(TerminalPalette.ANSI, { now }) { s.read(it) }
    private suspend fun LogReader.feed(s: Server) = feed(s.screen(small), small) { log = it }
    private val found get() = log!!.find("needle").map { log!!.lines[(it.line - log!!.first).toInt()].text }

    @Test fun `5,000 lines with 3 matches steps through all three`() = runTest {
        val s = Server()
        (1..5_000).mapTo(s.lines) { if (it == 7 || it == 2_500 || it == 4_990) "line $it NEEDLE" else "line $it" }
        reader(s).feed(s)
        val l = log!!
        assertEquals(5_000, l.lines.size); assertFalse(l.cut)
        var h = Hits().with("needle", l.find("needle"))
        val seen = List(3) { val m = h.now!!; h = h.previous(); l.lines[(m.line - l.first).toInt()].text }
        assertEquals(listOf("line 4990 NEEDLE", "line 2500 NEEDLE", "line 7 NEEDLE"), seen)
        assertEquals(h.list.lastIndex, h.current)
    }

    @Test fun `short output needs no second read`() = runTest {
        val s = Server(); (1..50).mapTo(s.lines) { "line $it" }
        reader(s).feed(s)
        assertTrue(s.asked.isEmpty()); assertFalse(log!!.cut); assertEquals(50, log!!.lines.size)
    }

    @Test fun `history cut by the server says so`() = runTest {
        val s = Server(limit = 1_000); (1..5_000).mapTo(s.lines) { "line $it" }
        reader(s).feed(s)
        assertTrue(log!!.cut); assertEquals(1_000, log!!.lines.size)
    }

    @Test fun `an answer as long as what was asked is not taken for everything`() = runTest {
        val s = object { fun read(n: Int) = ScreenText((1..n).joinToString("\n") { "line $it" }, complete = true) }
        LogReader(TerminalPalette.ANSI, { now }) { s.read(it) }.feed(s.read(small), small) { log = it }
        assertTrue(log!!.cut)
    }

    @Test fun `new output is laid over the end, without reading all of it again, and lines keep their numbers`() = runTest {
        val s = Server(); (1..3_000).mapTo(s.lines) { if (it == 100) "needle a" else "line $it" }
        val r = reader(s); r.feed(s)
        val at = log!!.find("needle").single().line
        s.lines[s.lines.lastIndex] = "redrawn"   // the screen at the end is drawn over
        (1..200).mapTo(s.lines) { if (it == 150) "needle b" else "more $it" }
        r.feed(s)
        assertEquals(1, s.asked.size)
        assertEquals(s.lines, log!!.lines.map { it.text })
        assertEquals(listOf("needle a", "needle b"), found); assertEquals(at, log!!.find("needle").first().line)
    }

    @Test fun `more new output than a short read holds is read again, not guessed`() = runTest {
        val s = Server(); (1..3_000).mapTo(s.lines) { "line $it" }
        val r = reader(s); r.feed(s)
        (1..900).mapTo(s.lines) { if (it == 10) "needle" else "more $it" }
        r.feed(s)
        // Too soon after the last long read.
        assertEquals(1, s.asked.size); assertTrue(r.wantsMore)
        now += LogReader.AGAIN_MS; r.feed(s)
        assertEquals(2, s.asked.size); assertFalse(r.wantsMore)
        assertEquals(s.lines, log!!.lines.map { it.text }); assertEquals(listOf("needle"), found)
    }

    @Test fun `lines that could belong in two places are read again`() = runTest {
        val s = Server(); repeat(3_000) { s.lines += "waiting" }
        val r = reader(s); r.feed(s); now += LogReader.AGAIN_MS
        repeat(5) { s.lines += "waiting" }
        r.feed(s)
        assertEquals(2, s.asked.size); assertEquals(3_005, log!!.lines.size)
    }

    @Test fun `a server that refuses the long read is asked for less, and for nothing more when it refuses that too`() = runTest {
        val s = Server(failAbove = 5_000); (1..3_000).mapTo(s.lines) { "line $it" }
        reader(s).feed(s)
        assertEquals(LogReader.DEEP, s.asked); assertEquals(1_000, log!!.lines.size); assertTrue(log!!.cut)
        val none = Server(failAbove = 500); (1..3_000).mapTo(none.lines) { "line $it" }
        val r = reader(none); r.feed(none)
        assertEquals(small, log!!.lines.size); assertTrue(log!!.cut); assertTrue(r.wantsMore)
        // It goes on with what it has.
        none.lines += "needle"; r.feed(none)
        assertEquals(listOf("needle"), found); assertEquals(2, none.asked.size)
    }

    @Test fun `the history above what was known gets lower numbers`() = runTest {
        val s = Server(); (1..1_000).mapTo(s.lines) { if (it == 990) "needle" else "line $it" }
        val seen = ArrayList<Long>()
        reader(s).feed(s.screen(small), small) { seen += it.find("needle").single().line; log = it }
        assertEquals(2, seen.size); assertEquals(seen[0], seen[1]); assertEquals(1_000, log!!.lines.size)
    }

    @Test fun `it does not grow for ever`() = runTest {
        val s = Server(); (1..9_000).mapTo(s.lines) { "line $it" }
        val r = reader(s); r.feed(s)
        repeat(20) { k -> (1..300).mapTo(s.lines) { "more $k $it" }; r.feed(s) }
        assertEquals(LogReader.MOST, log!!.lines.size); assertTrue(log!!.cut); assertEquals(1, s.asked.size)
        assertEquals(s.lines.takeLast(LogReader.MOST), log!!.lines.map { it.text })
    }

    @Test fun `colours are not searched, and say nothing about where a line is`() = runTest {
        val s = Server(); s.lines += "a \u001b[31mnee\u001b[1mdle\u001b[0m b"
        reader(s).feed(s)
        assertEquals(Span(0, 2, 8), log!!.find("Needle").single().spans.single())
    }
}
