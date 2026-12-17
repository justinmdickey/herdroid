package dev.dickey.herdroid.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.TerminalLook

/**
 * A small piece of terminal output in one [TerminalLook]: the Settings preview, and what the terminal sample pictures show.
 * The live terminal draws through termlib, whose renderer needs the library's native code (nothing in a JVM test has it), so this
 * draws the same colours the terminal gets - the 16 ANSI ones, the text, the ground, the selection and the cursor - with plain text.
 */
@Composable
fun TerminalSample(look: TerminalLook, modifier: Modifier = Modifier, sizeSp: Int = 12) {
    val size = sizeSp.sp
    val text = Color(look.foreground)
    val bright = Color(look.ansi[8]); val brightRed = Color(look.ansi[9]); val white = Color(look.ansi[7])
    val red = Color(look.ansi[1]); val green = Color(look.ansi[2]); val yellow = Color(look.ansi[3])
    val blue = Color(look.ansi[4]); val magenta = Color(look.ansi[5]); val cyan = Color(look.ansi[6])

    fun line(parts: List<Pair<String, Color>>) = buildAnnotatedString {
        parts.forEach { (words, color) -> withStyle(SpanStyle(color = color)) { append(words) } }
    }
    @Composable fun row(content: AnnotatedString) = Text(
        content, fontFamily = FontFamily.Monospace, fontSize = size, lineHeight = size, color = text, maxLines = 1, softWrap = false,
    )

    Column(modifier.background(Color(look.background)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        row(line(listOf("build-api" to text)))
        row(line(listOf("\u25cf packaged " to green, "2.4s" to bright)))
        row(line(listOf("! " to yellow, "2 warnings " to yellow, "1 skipped" to brightRed)))
        row(line(listOf("\u2717 " to red, "tests:api" to red)))
        row(line(listOf("\u2192 " to cyan, "docs/deploy.md " to blue, "written" to magenta)))
        // A selection and the cursor: both over the ground, as in the terminal.
        row(
            buildAnnotatedString {
                withStyle(SpanStyle(color = text, background = Color(look.selection))) { append("continue?") }
                append(" ")
                // The cursor: the character under it in the ground colour, on the cursor colour.
                withStyle(SpanStyle(color = Color(look.background), background = Color(look.cursor))) { append("y") }
                withStyle(SpanStyle(color = white)) { append("/N") }
            },
        )
    }
}