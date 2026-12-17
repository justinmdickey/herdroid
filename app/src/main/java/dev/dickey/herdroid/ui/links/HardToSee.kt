package dev.dickey.herdroid.ui.links

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString

/**
 * Whether text in colour [fg] on [bg] (ARGB) is hard or impossible to see. 3 to 1 is the least contrast the accessibility rules allow for
 * any text; the greys and the dim text of ordinary programs are above it. A link with a part below it asks first: `https://good.example`
 * with `.evil.example` in black behind it looks like an address it is not.
 */
fun hardToSee(fg: Int, bg: Int): Boolean {
    val a = Color(fg).luminance() + 0.05f
    val b = Color(bg).luminance() + 0.05f
    return maxOf(a, b) / minOf(a, b) < 3f
}

/** The parts of a terminal's text that are hard to see on [ground], in order. Blank ones too: no link has a blank in it. */
internal fun AnnotatedString.hardToSee(ground: Color): List<IntRange> = spanStyles.mapNotNull { s ->
    if (s.item.color == Color.Unspecified) return@mapNotNull null
    val back = if (s.item.background == Color.Unspecified) ground else s.item.background.compositeOver(ground)
    (s.start until s.end).takeIf { hardToSee(s.item.color.compositeOver(back).toArgb(), back.toArgb()) }
}

