@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import android.graphics.Typeface
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.ComposeRule
import dev.dickey.herdroid.ui.Shots.shot
import dev.dickey.herdroid.ui.reply.ComposerUi
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.SearchUi
import dev.dickey.herdroid.ui.search.Span
import dev.dickey.herdroid.ui.terminal.TermState
import dev.dickey.herdroid.ui.terminal.TerminalCallbacks
import dev.dickey.herdroid.ui.terminal.TerminalContent
import dev.dickey.herdroid.ui.terminal.TerminalFinder
import dev.dickey.herdroid.ui.terminal.TerminalUi
import dev.dickey.herdroid.ui.theme.TerminalPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The search of the live terminal over termlib's own snapshots and scroll state. Its native part, which makes the snapshots, does not run here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class TerminalFinderTest {
    @get:Rule val rule: ComposeRule = createAndroidComposeRule<ComponentActivity>()

    private fun wide(cp: Int) = cp in 0x3000..0x9FFF
    private fun line(text: String, cols: Int, wrapped: Boolean = false): TerminalLine {
        fun cell(c: Char, width: Int = 1) = TerminalLine.Cell(char = c, fgColor = Color(TerminalPalette.FOREGROUND), bgColor = Color.Black, width = width)
        val cells = text.map { cell(it, if (wide(it.code)) 2 else 1) }   // termlib adds the second half of a wide one
        return TerminalLine(0, cells + List(cols - cells.sumOf { it.width }) { cell(' ') }, softWrapped = wrapped)
    }

    /** What the terminal holds, and its view, as termlib keeps them: at most 1,000 lines of history. */
    private inner class Terminal(val rows: Int = 10, val cols: Int = 20) {
        private val all = ArrayList<TerminalLine>()
        private var dropped = 0
        val view = TerminalScreenState(TerminalSnapshot.empty(rows, cols))
        val scroll = TerminalScrollHandle().also { it.attach(controller()) }
        val pages = MutableStateFlow<TerminalPage?>(null)
        private val numbers = dev.dickey.herdroid.ui.terminal.LineNumbers()
        var full = false

        fun controller() = object : ScrollController {
            override val scrollbackPosition get() = view.scrollbackPosition
            override val maxScrollback get() = view.snapshot.scrollback.size
            override fun scrollToBottom() = view.scrollToBottom()
            override fun scrollToTop() = view.scrollToTop()
            override fun scrollBy(lines: Int) = view.scrollBy(lines)
        }

        fun print(vararg text: String) = print(text.map { line(it, cols) })
        fun print(lines: List<TerminalLine>) {
            all.addAll(lines)
            while (all.size < rows) all.add(line("", cols))
            val history = all.dropLast(rows)
            dropped = maxOf(0, history.size - TERMINAL_HISTORY)
            show(TerminalSnapshot.empty(rows, cols).copy(scrollback = history.drop(dropped), lines = all.takeLast(rows), alternateScreen = full))
        }

        fun show(s: TerminalSnapshot) { view.updateSnapshot(s); pages.value = TerminalPage(s, numbers.update(s.lineIds())) }

        /** The rows one sees. */
        val seen: List<String> get() = List(rows) { view.getVisibleLine(it).text.trimEnd() }
    }

    private fun search(t: Terminal, words: String): TerminalFinder {
        val f = TerminalFinder(words, t.scroll)
        rule.setContent { LaunchedEffect(f) { f.run(t.pages.filterNotNull()) } }
        until { f.ui.of != null }
        return f
    }

    private fun until(what: () -> Boolean) = rule.waitUntil(5_000) { rule.mainClock.advanceTimeBy(50); what() }

    @Test fun `it steps through the history from the newest match, each one in view`() {
        val t = Terminal(); t.print(*Array(900) { if (it in listOf(3, 400, 895)) "needle $it" else "line $it" })
        val f = search(t, "NEEDLE")
        assertEquals("3 of 3", f.ui.count); assertTrue("needle 895" in t.seen); assertEquals(0, t.scroll.back)
        rule.runOnIdle { f.previous() }
        assertEquals("2 of 3", f.ui.count); assertTrue("needle 400" in t.seen)
        rule.runOnIdle { f.previous() }
        assertEquals("1 of 3", f.ui.count); assertTrue("needle 3" in t.seen)
        rule.runOnIdle { f.previous() }
        assertEquals("3 of 3", f.ui.count); assertTrue("needle 895" in t.seen)
    }

    @Test fun `output that keeps coming moves neither the match nor the view, and is counted`() {
        val t = Terminal(); t.print(*Array(990) { if (it == 500 || it == 985) "needle $it" else "line $it" })
        val f = search(t, "needle")
        rule.runOnIdle { f.previous() }
        val seen = t.seen
        // Past the thousand lines that are kept.
        repeat(30) { k -> rule.runOnIdle { t.print("more $k", if (k == 29) "needle new" else "more") }; rule.waitForIdle() }
        until { f.ui.of == 3 }
        assertEquals("1 of 3", f.ui.count); assertEquals(seen, t.seen)
        assertEquals("Last 1,000 lines", f.ui.note)
    }

    @Test fun `a match on the live screen is held there too`() {
        val t = Terminal(); t.print(*Array(50) { if (it == 45) "needle" else "line $it" })
        val f = search(t, "needle")
        val seen = t.seen
        rule.runOnIdle { t.print("a", "b", "c", "d", "e", "f", "g", "h") }; rule.waitForIdle()
        assertEquals(seen, t.seen); assertEquals("1 of 1", f.ui.count)
    }

    @Test fun `a full-screen program is searched on its screen only, and that is said`() {
        val t = Terminal(); t.print(*Array(50) { "needle $it" }); t.full = true
        t.print(*Array(10) { if (it == 4) "needle" else "row $it" })
        val f = search(t, "needle")
        assertEquals("1 of 1", f.ui.count); assertEquals(SearchUi.SCREEN_ONLY, f.ui.note)
    }

    @Test fun `another text size makes a new view, and the match is brought into it`() {
        val t = Terminal(); t.print(*Array(300) { if (it == 20) "needle" else "line $it" })
        val f = search(t, "needle")
        assertTrue("needle" in t.seen)
        rule.runOnIdle { t.scroll.detach(); t.view.scrollToBottom(); t.scroll.attach(t.controller()) }
        until { "needle" in t.seen }
        assertEquals("1 of 1", f.ui.count)
    }

    @Test fun `other words start again, none and no words say so`() {
        val t = Terminal(); t.print("alpha", "beta alpha", "beta")
        val f = search(t, "alpha")
        rule.runOnIdle { f.previous(); f.words = "beta" }
        until { f.ui.of == 2 }
        assertEquals("2 of 2", f.ui.count)
        rule.runOnIdle { f.words = "gamma" }; until { f.ui.count == "No match" }
        rule.runOnIdle { f.words = "" }; rule.waitForIdle(); assertEquals("", f.ui.count)
    }

    @Test fun `a line that changed since it was searched is not marked`() {
        val old = TerminalPage(TerminalSnapshot.empty(2, 10).copy(lines = listOf(line("needle", 10), line("x", 10))), 0)
        val same = TerminalPage(TerminalSnapshot.empty(2, 10).copy(lines = listOf(line("needle", 10), line("y", 10))), 0)
        val other = TerminalPage(TerminalSnapshot.empty(2, 10).copy(lines = listOf(line("noodle", 10), line("x", 10))), 0)
        assertEquals(old.cells(0), same.cells(0))
        assertTrue(old.cells(0) != other.cells(0) && old.cells(5) == null)
    }

    @Test fun `no class here was compiled with a type the compiler could not see`() {
        val loader = javaClass.classLoader!!
        val names = java.io.File("src/main/java/org/connectbot/terminal").list()!!.map { it.removeSuffix(".kt") + "Kt" } +
            listOf("TerminalPage", "TerminalSearcher", "TerminalMarks", "TerminalCells", "TerminalScrollHandle", "TerminalPageKt\$pages$1", "TerminalPageKt\$pages$1$1", "TerminalPageKt\$lineIds$1")
        val found = names.associateWith { n -> loader.getResourceAsStream("org/connectbot/terminal/$n.class")!!.use { it.readBytes() } }
        assertEquals(emptyList<String>(), found.filter { "error/NonExistentClass" in String(it.value, Charsets.ISO_8859_1) }.keys.toList())
    }

    @Test fun `a line over two plain rows counts every match`() {
        val t = Terminal(cols = 51)
        t.print("this long line runs over the edge of phones, see ne", "edle and it goes on until needle again", "a needle", "end")
        val f = search(t, "needle")
        assertEquals("3 of 3", f.ui.count)
        rule.runOnIdle { f.previous(); f.previous() }
        assertEquals("1 of 3", f.ui.count); assertEquals(2, f.marks!!.hits.now!!.spans.size)
    }

    @Test fun `wide characters and wrapped rows come out of the cells right`() {
        val p = TerminalPage(TerminalSnapshot.empty(2, 8).copy(lines = listOf(line("日本 err", 8, wrapped = true), line("or", 8))), 0)
        assertEquals(listOf(Span(0, 5, 8), Span(1, 0, 2)), TerminalSearcher().find(p, "error").single().spans)
    }

    /** Draws the cells where termlib draws them, with the marks over them. */
    @Composable
    private fun Drawn(page: TerminalPage, hits: Hits, sp: Int) {
        val px = with(LocalDensity.current) { sp.sp.toPx() }
        val cells = remember(sp) { TerminalCells().also { it.attach(null, Typeface.MONOSPACE, px) } }
        val paint = remember(sp) { TerminalTextPaint(Typeface.MONOSPACE, px).also { it.color = TerminalPalette.FOREGROUND } }
        Canvas(Modifier.fillMaxSize()) {
            for (r in 0 until page.rows) {
                val c = page.cells(page.first + page.history + r) ?: continue
                for (col in c.indices) if (c.width(col) > 0) c.draw(drawContext.canvas.nativeCanvas, col, col * cells.width, r * cells.height - paint.fontMetrics.ascent, paint, c.width(col) * cells.width)
            }
            drawMarks(TerminalMarks(page, hits, page), page.first + page.history, cells)
        }
    }

    private val log = listOf(
        "$ ./gradlew test" to false, "> Task :app:compileKotlin" to false, "warning: 2 errors were ignored last ti" to true, "me" to false, "> Task :app:test" to false, "" to false,
        "TaxTest > rounds half up FAILED" to false, "  AssertionError: expected 12.35" to false, "  日本語 のファイル error 出力" to false, "  at TaxTest.kt:41  see the log for er" to true, "rors in other tests" to false, "" to false,
        "212 tests completed, 1 failed" to false, "BUILD FAILED in 41s" to false, "$ " to false,
    )
    private fun page(full: Boolean = false) = TerminalPage(TerminalSnapshot.empty(log.size, 38).copy(lines = log.map { (t, w) -> line(t, 38, w) }, alternateScreen = full), 0)

    private fun shots(name: String, words: String, note: String, agent: Agent? = null, sp: Int = 14, step: (Hits) -> Hits = { it }) = with(rule) {
        val p = page(); val hits = step(Hits().with(words, TerminalSearcher().find(p, words)))
        shot(name) {
            TerminalContent(TerminalUi("build", "Laptop", TermState.Live, agent = agent, composer = ComposerUi(), search = SearchUi.of(words, hits, note)), TerminalCallbacks()) { Drawn(p, hits, sp) }
        }
    }

    @Test fun matches() = shots("terminal-search", "error", SearchUi.lastLines(1_000)) { it.previous() }
    @Test fun matchOverWrappedRow() = shots("terminal-search-wrapped", "errors", SearchUi.SCREEN_ONLY)
    @Test fun smallText() = shots("terminal-search-small", "error", SearchUi.lastLines(1_000), sp = 10)
    @Test fun noMatch() = shots("terminal-search-none", "timeout", SearchUi.SCREEN_ONLY)

    @Test fun header() = with(rule) {
        val a = Agent("m", "t1", "build", "Run the tests", state = AgentState.Working, live = true, sinceMs = 0)
        shot("terminal-search-closed") { TerminalContent(TerminalUi("build", "Laptop", TermState.Live, agent = a, composer = ComposerUi()), TerminalCallbacks(onSearch = {})) { Drawn(page(), Hits(), 14) } }
    }
}
