package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.ui.search.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSearchTest {
    /** A row as the terminal has it: wide characters take two cells, the second one empty. */
    private fun row(text: String, cols: Int = 10, wrapped: Boolean = false): SearchRow {
        val cells = ArrayList<String>()
        text.codePoints().forEach { cp -> cells += String(Character.toChars(cp)); if (cp in 0x3000..0x9FFF || cp > 0xFFFF) cells += "" }
        while (cells.size < cols) cells += " "
        return SearchRow(cells, wrapped)
    }

    private fun find(words: String, vararg rows: SearchRow) = SearchRow.find(rows.toList(), 100, words).map { it.spans }

    @Test fun `a match says its line and columns`() =
        assertEquals(listOf(listOf(Span(100, 3, 8)), listOf(Span(102, 0, 5))), find("ERROR", row("an error"), row("ok"), row("Error")))

    @Test fun `a match runs over wrapped rows, not over lines that only follow each other`() {
        assertEquals(listOf(listOf(Span(100, 8, 10), Span(101, 0, 3))), find("error", row("01234567er", wrapped = true), row("ror")))
        assertTrue(find("error", row("0123456er"), row("ror")).isEmpty())
        // Over a whole row in between.
        assertEquals(listOf(Span(100, 9, 10), Span(101, 0, 10), Span(102, 0, 1)), find("a" + "b".repeat(10) + "c", row("123456789a", wrapped = true), row("b".repeat(10), wrapped = true), row("c")).single())
    }

    /** herdr-core draws plain rows when the terminal gets another size, as it does when the keyboard opens: nothing says then that they are one line. */
    @Test fun `full rows are one line too when the terminal does not say that they are wrapped`() {
        assertEquals(listOf(listOf(Span(100, 8, 10), Span(101, 0, 3)), listOf(Span(101, 5, 10))), find("error", row("01234567er"), row("ror, error")))
        assertEquals(listOf(Span(100, 9, 10), Span(101, 0, 10), Span(102, 0, 1)), find("a" + "b".repeat(10) + "c", row("123456789a"), row("b".repeat(10)), row("c")).single())
        // A wide character at the edge, and one that did not fit there.
        assertEquals(listOf(listOf(Span(100, 8, 10), Span(101, 0, 1))), find("本x", row("01234567本"), row("x")))
        assertEquals(listOf(listOf(Span(100, 8, 9), Span(101, 0, 2))), find("x本", row("01234567x"), row("本")))
        assertEquals(listOf(listOf(Span(100, 7, 9), Span(101, 0, 2))), find("日本", row("0123456日"), row("本")))
    }

    @Test fun `rows that are not full, or go on with a space or nothing, are not joined`() {
        assertTrue(find("error", row("0123456er"), row("ror")).isEmpty())
        assertTrue(find("er ror", row("0123456er"), row("ror")).isEmpty())
        assertTrue(find("er ror", row("01234567er"), row(" ror")).isEmpty())
        assertTrue(find("error", row("01234567er"), row(""), row("ror")).isEmpty())
        assertTrue(find("x本", row("0123456x"), row("本")).isEmpty())   // two columns free: it would have fitted
    }

    @Test fun `wide characters do not shift the marks`() {
        assertEquals(listOf(listOf(Span(100, 4, 6))), find("ok", row("日本ok")))
        assertEquals(listOf(listOf(Span(100, 2, 4))), find("本", row("日本ok")))
        assertEquals(listOf(listOf(Span(100, 3, 5))), find("ab", row("😀 ab")))
    }

    @Test fun `the gap before a wide character that did not fit is not in the text`() {
        assertEquals(listOf(listOf(Span(100, 8, 9), Span(101, 0, 2))), find("x本", row("01234567x", wrapped = true), row("本")))
        // A real space at the end of a full row is.
        assertEquals(listOf(listOf(Span(100, 8, 10), Span(101, 0, 1))), find("x y", row("01234567x", wrapped = true), row("y")))
    }

    @Test fun `the empty rest of a row is no text`() = assertTrue(find("ok ", row("ok")).isEmpty() && find("  ", row("a")).isEmpty())

    @Test fun `accents that are a character of their own belong to the cell`() =
        assertEquals(listOf(listOf(Span(100, 0, 2))), SearchRow.find(listOf(SearchRow(listOf("e\u0301", "a", "b"), false)), 100, "e\u0301a").map { it.spans })

    @Test fun `lines keep their number when a full history drops the oldest`() {
        val all = List(20) { Any() }
        val n = LineNumbers()
        assertEquals(0L, n.update(all.subList(0, 8)))
        assertEquals(0L, n.update(all.subList(0, 10)))
        assertEquals(3L, n.update(all.subList(3, 13)))
        assertEquals(3L, n.update(all.subList(3, 11), resized = true))   // two went back to the screen
        assertEquals(11L, n.update(all.subList(15, 20)))                // nothing of it is left
        assertEquals(16L, n.update(emptyList()))                        // cleared
    }

    @Test fun `a match out of view is brought into it, one in view is left where it is`() {
        val at = ViewAt(first = 0, history = 100, rows = 30, back = 0)
        assertEquals(0, ViewHold().show(110, at))
        assertEquals(60, ViewHold().show(50, at))   // ten rows from the top
        assertEquals(100, ViewHold().show(2, at))
        assertEquals(0, ViewHold().show(100, at))
    }

    @Test fun `output does not move the match, whether the history grows or is full`() {
        val h = ViewHold()
        var at = ViewAt(0, 990, 30, 0)
        assertEquals(0, h.show(1_000, at))
        at = ViewAt(0, 1_000, 30, 0)
        assertEquals(10, h.follow(at))
        // Full: five lines came and five were dropped. termlib leaves the position, so the text would move.
        assertEquals(15, h.follow(ViewAt(5, 1_000, 30, 10)))
        assertEquals(15, h.follow(ViewAt(5, 1_000, 30, 15)))
    }

    @Test fun `a match that was dropped leaves the view at the oldest line`() {
        val h = ViewHold()
        h.show(1, ViewAt(0, 1_000, 30, 0))
        assertEquals(1_000, h.follow(ViewAt(50, 1_000, 30, 1_000)))
    }

    @Test fun `a finger moves the view, and at the newest line it follows the output again`() {
        val h = ViewHold()
        h.show(50, ViewAt(0, 100, 30, 0))
        assertEquals(40, h.follow(ViewAt(0, 100, 30, 40)))
        assertEquals(45, h.follow(ViewAt(0, 105, 30, 45)))
        assertEquals(0, h.follow(ViewAt(0, 105, 30, 0)))
        assertEquals(0, h.follow(ViewAt(0, 120, 30, 0)))
    }

    @Test fun `without a match the view follows the output`() {
        val h = ViewHold()
        assertEquals(0, h.follow(ViewAt(0, 10, 30, 0))); assertEquals(0, h.follow(ViewAt(0, 20, 30, 0)))
    }
}
