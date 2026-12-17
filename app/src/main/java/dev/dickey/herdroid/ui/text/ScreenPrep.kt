package dev.dickey.herdroid.ui.text

/** A terminal screen made ready for a phone: styled lines with the empty rows around the text cut off. */
data class PreparedScreen(val lines: List<List<AnsiRun>>, val cols: Int) {
    val isEmpty get() = lines.isEmpty()
}

object ScreenPrep {
    /** Blank rows at the top and bottom and the padding at the end of each row are cut; blank rows between text stay. */
    fun prepare(text: String, palette: IntArray): PreparedScreen {
        val parsed = Ansi.parse(text, palette).map(::trimEnd)
        val first = parsed.indexOfFirst { !isBlank(it) }
        if (first < 0) return PreparedScreen(emptyList(), 0)
        val last = parsed.indexOfLast { !isBlank(it) }
        val lines = parsed.subList(first, last + 1)
        return PreparedScreen(lines, lines.maxOf { width(it) })
    }

    /** Every row, the blank ones at the top too: only the padding at the end of each row and the blank rows under the text are cut. */
    fun rows(text: String, palette: IntArray): List<List<AnsiRun>> = Ansi.parse(text, palette).map(::trimEnd).dropLastWhile(::isBlank)

    private fun width(line: List<AnsiRun>) = line.sumOf { it.text.codePointCount(0, it.text.length) }
    private fun isBlank(line: List<AnsiRun>) = line.all { it.text.isBlank() }

    private fun trimEnd(line: List<AnsiRun>): List<AnsiRun> {
        val out = ArrayList(line)
        while (out.isNotEmpty()) {
            val t = out.last().text.trimEnd()
            if (t.isEmpty()) out.removeAt(out.lastIndex) else { out[out.lastIndex] = out.last().copy(text = t); break }
        }
        return out
    }

    /**
     * The text size that puts [cols] columns inside [widthDp] without sideways scrolling: as large as [maxSp] when it fits, smaller
     * down to [minSp] when it does not. Below that the lines wrap instead, so the text stays readable. A monospace cell is about
     * 0.6 of the size wide.
     */
    fun fontSp(cols: Int, widthDp: Float, maxSp: Float = 12f, minSp: Float = 8.5f, cell: Float = 0.6f): Float {
        if (cols <= 0 || widthDp <= 0f) return maxSp
        return (widthDp / (cols * cell)).coerceIn(minSp, maxSp)
    }

    /** Whether even the smallest size is too wide, so the screen must wrap. */
    fun needsWrap(cols: Int, widthDp: Float, minSp: Float = 8.5f, cell: Float = 0.6f) = cols * minSp * cell > widthDp

    /** Private-use code points: where Nerd Font and Powerline symbols live (BMP E000-F8FF, planes 15 and 16). */
    fun isSymbol(cp: Int) = cp in 0xE000..0xF8FF || cp in 0xF0000..0x10FFFD
}
