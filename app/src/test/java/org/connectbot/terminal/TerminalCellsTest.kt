@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package org.connectbot.terminal

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalCellsTest {
    @Test fun `text in the colour behind it is unseen, also when reversed, empty cells are not`() {
        fun cell(c: Char, fg: Color, bg: Color, reverse: Boolean = false) = TerminalLine.Cell(char = c, fgColor = fg, bgColor = bg, reverse = reverse)
        val cells = PackedCells.from(
            listOf(cell('a', Color.White, Color.Black), cell('b', Color.Black, Color.Black), cell('c', Color.Red, Color.Red, reverse = true), cell(' ', Color.Black, Color.Black), cell('d', Color.Black, Color.White)),
        )
        assertEquals(setOf(1, 2), cells.unseen())
    }
}
