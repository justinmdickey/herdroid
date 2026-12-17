package dev.dickey.herdroid.ui.search

import dev.dickey.herdroid.backend.AgentRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitsTest {
    private fun at(vararg lines: Long) = lines.map { Match(listOf(Span(it, 0, 3))) }

    @Test fun `plain text, whatever the case, and no pattern`() {
        val text = TextSearch.fold("Error: ERROR error.* Straße ÉTÉ")
        assertEquals(listOf(0, 7, 13), TextSearch.starts(text, TextSearch.fold("eRRor")))
        assertEquals(listOf(13), TextSearch.starts(text, TextSearch.fold("error.*")))
        assertEquals(listOf(28), TextSearch.starts(text, TextSearch.fold("été")))
        assertEquals(text.length, "Error: ERROR error.* Straße ÉTÉ".length)
    }

    @Test fun `matches do not overlap, and blank words match nothing`() {
        assertEquals(listOf(0, 2), TextSearch.starts("aaaaa", "aa"))
        assertTrue(TextSearch.starts("a b", " ").isEmpty() && TextSearch.starts("a", "").isEmpty())
    }

    @Test fun `it starts at the newest match and steps round`() {
        val h = Hits().with("x", at(1, 5, 9))
        assertEquals(2, h.current)
        assertEquals(1, h.previous().current)
        assertEquals(0, h.next().current)
        assertEquals(2, h.next().previous().current)
        assertNull(Hits().next().now)
    }

    @Test fun `new output does not move the current match, and the count grows`() {
        val h = Hits().with("x", at(1, 5, 9)).previous().with("x", at(1, 5, 9, 12, 13))
        assertEquals(5L, h.now!!.line); assertEquals(1, h.current); assertEquals(5, h.list.size)
        // Older lines were dropped.
        assertEquals(5L, h.with("x", at(5, 9, 12)).now!!.line)
    }

    @Test fun `a match that is gone for a moment is current again when it is back`() {
        val h = Hits().with("x", at(1, 5, 9)).previous()
        assertEquals(5L, h.with("x", at()).with("x", at(1, 5, 9)).now!!.line)
        assertEquals(1L, h.with("x", at(1, 9)).now!!.line)
        assertEquals(5L, h.with("x", at(1, 9)).with("x", at(1, 5, 9)).now!!.line)
    }

    @Test fun `when the current match is dropped for good the nearest one takes over`() {
        val h = Hits().with("x", at(1, 50, 90)).next()
        assertEquals(1L, h.now!!.line)
        assertEquals(50L, h.with("x", at(50, 90)).now!!.line)
        assertEquals(10L, Hits().with("x", at(1, 50)).with("x", at(10)).now!!.line)
    }

    @Test fun `lines that are broken anew keep the order of the matches`() {
        val h = Hits().with("x", at(10, 20, 30)).previous().with("x", at(15, 33, 48), rewrapped = true)
        assertEquals(33L, h.now!!.line)
        assertEquals(33L, h.with("x", at(15, 33, 48)).now!!.line)
    }

    @Test fun `other words start at the newest match again`() = assertEquals(2, Hits().with("x", at(1, 5, 9)).previous().with("xy", at(1, 5, 9)).current)

    @Test fun `the marks of the lines in view, also of a match that began above them`() {
        val h = Hits().with("x", listOf(Match(listOf(Span(1, 0, 2))), Match(listOf(Span(3, 8, 10), Span(4, 0, 1))), Match(listOf(Span(5, 2, 4)))))
        assertEquals(listOf(Span(4, 0, 1) to false, Span(5, 2, 4) to true), h.on(4, 9))
        assertTrue(h.on(6, 9).isEmpty() && Hits().on(0, 9).isEmpty())
    }

    @Test fun `words are kept for each terminal`() {
        val w = SearchWords(); val a = AgentRef("m", "t1"); val b = AgentRef("m", "t2")
        w[a] = "error"
        assertEquals("error", w[a]); assertEquals("", w[b])
        w[a] = ""
        assertEquals("", w[a])
    }

    @Test fun `what the bar says`() {
        val h = Hits().with("x", at(1, 5, 9))
        assertEquals("3 of 3", SearchUi.of("x", h, null).count)
        assertEquals("", SearchUi.of("xy", h, null).count)
        assertEquals("No match", SearchUi.of("x", Hits().with("x", at()), null).count)
        assertEquals("Last 1,000 lines", SearchUi.lastLines(1000))
    }
}
