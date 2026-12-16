package dev.dickey.herdroid.ui.text

/** How a run of text is drawn. Colours are resolved ARGB ints (null = the terminal's default). */
data class AnsiStyle(
    val fg: Int? = null,
    val bg: Int? = null,
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val inverse: Boolean = false,
)

data class AnsiRun(val text: String, val style: AnsiStyle = AnsiStyle())

/**
 * Turns terminal text with ANSI escapes (what `pane.read` gives with `format: "ansi"`) into lines of styled runs.
 * SGR is applied (bold, dim, italic, underline, inverse, 16 / 256 / truecolour); every other escape (cursor moves, OSC titles,
 * hyperlinks) is dropped, so a stray sequence never shows up as text. Plain text comes out as one unstyled run per line.
 */
object Ansi {
    /** [palette] is the 16 ANSI colours (index 0-7, then bright 8-15). */
    fun parse(text: String, palette: IntArray): List<List<AnsiRun>> {
        val lines = ArrayList<List<AnsiRun>>()
        var runs = ArrayList<AnsiRun>()
        val buf = StringBuilder()
        var style = AnsiStyle()
        fun flush() { if (buf.isNotEmpty()) { runs += AnsiRun(buf.toString(), style); buf.setLength(0) } }
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                c == '\u001b' && i + 1 < n && text[i + 1] == '[' -> {
                    // CSI: parameters 0x30-0x3F, intermediates 0x20-0x2F, final byte 0x40-0x7E
                    var j = i + 2
                    while (j < n && text[j].code in 0x30..0x3F) j++
                    val params = text.substring(i + 2, j)
                    while (j < n && text[j].code in 0x20..0x2F) j++
                    if (j >= n) { i = n; continue }
                    if (text[j] == 'm') { flush(); style = sgr(style, params, palette) }
                    i = j + 1
                }
                c == '\u001b' && i + 1 < n && text[i + 1] == ']' -> {
                    // OSC: up to BEL or ST (ESC \)
                    var j = i + 2
                    while (j < n && text[j] != '\u0007' && !(text[j] == '\u001b' && j + 1 < n && text[j + 1] == '\\')) j++
                    i = if (j < n && text[j] == '\u0007') j + 1 else minOf(n, j + 2)
                }
                c == '\u001b' -> i += minOf(2, n - i) // a two-byte escape
                c == '\n' -> { flush(); lines += runs; runs = ArrayList(); i++ }
                c == '\r' -> i++
                c == '\t' -> { buf.append("    "); i++ }
                c.code < 0x20 -> i++
                else -> { buf.append(c); i++ }
            }
        }
        flush(); lines += runs
        return lines
    }

    private fun sgr(start: AnsiStyle, params: String, palette: IntArray): AnsiStyle {
        val p = if (params.isEmpty()) listOf(0) else params.split(';', ':').map { it.toIntOrNull() ?: 0 }
        var s = start
        var k = 0
        while (k < p.size) {
            when (val v = p[k]) {
                0 -> s = AnsiStyle()
                1 -> s = s.copy(bold = true)
                2 -> s = s.copy(dim = true)
                3 -> s = s.copy(italic = true)
                4 -> s = s.copy(underline = true)
                7 -> s = s.copy(inverse = true)
                22 -> s = s.copy(bold = false, dim = false)
                23 -> s = s.copy(italic = false)
                24 -> s = s.copy(underline = false)
                27 -> s = s.copy(inverse = false)
                in 30..37 -> s = s.copy(fg = palette[v - 30])
                39 -> s = s.copy(fg = null)
                in 40..47 -> s = s.copy(bg = palette[v - 40])
                49 -> s = s.copy(bg = null)
                in 90..97 -> s = s.copy(fg = palette[v - 90 + 8])
                in 100..107 -> s = s.copy(bg = palette[v - 100 + 8])
                38, 48 -> {
                    val color: Int?
                    if (p.getOrNull(k + 1) == 5) { color = p.getOrNull(k + 2)?.let { color256(it, palette) }; k += 2 }
                    else if (p.getOrNull(k + 1) == 2) {
                        color = if (k + 4 < p.size) rgb(p[k + 2], p[k + 3], p[k + 4]) else null; k += 4
                    } else color = null
                    if (color != null) s = if (v == 38) s.copy(fg = color) else s.copy(bg = color)
                }
            }
            k++
        }
        return s
    }

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** The xterm 256-colour table: 0-15 the palette, 16-231 a 6x6x6 cube, 232-255 greys. */
    fun color256(n: Int, palette: IntArray): Int {
        if (n < 0) return palette[0]
        if (n < 16) return palette[n]
        if (n < 232) {
            val c = n - 16
            return rgb(level(c / 36), level(c / 6 % 6), level(c % 6))
        }
        if (n < 256) { val g = 8 + 10 * (n - 232); return rgb(g, g, g) }
        return palette[7]
    }

    private fun level(x: Int) = if (x == 0) 0 else 55 + 40 * x
}
