package dev.dickey.herdroid.ui.text

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import dev.dickey.herdroid.ui.links.LocalLinks
import dev.dickey.herdroid.ui.links.hardToSee
import dev.dickey.herdroid.ui.links.mark
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.OnAccent
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.SymbolsFont
import dev.dickey.herdroid.ui.theme.TerminalPalette
import dev.dickey.herdroid.ui.theme.TextMuted

/** The styled lines as one AnnotatedString: SGR colours, bold, dim, inverse; Nerd Font glyphs in the symbols font. */
fun styledScreen(p: PreparedScreen): AnnotatedString = buildAnnotatedString {
    val fg = Color(TerminalPalette.FOREGROUND); val bgDefault = Color(TerminalPalette.BACKGROUND)
    p.lines.forEachIndexed { idx, line ->
        if (idx > 0) append('\n')
        for (run in line) {
            val st = run.style
            var f = st.fg?.let { Color(it) } ?: fg
            var b = st.bg?.let { Color(it) }
            if (st.inverse) { val nf = b ?: bgDefault; b = f; f = nf }
            if (st.dim) f = f.copy(alpha = 0.6f)
            val base = SpanStyle(
                color = f, background = b ?: Color.Unspecified,
                fontWeight = if (st.bold) FontWeight.Bold else null,
                fontStyle = if (st.italic) FontStyle.Italic else null,
                textDecoration = if (st.underline) TextDecoration.Underline else null,
            )
            // Split the run at private-use glyphs so each one is drawn from the symbols font.
            var i = 0
            val t = run.text
            while (i < t.length) {
                val cp = t.codePointAt(i); val len = Character.charCount(cp)
                val sym = ScreenPrep.isSymbol(cp)
                var j = i + len
                while (j < t.length) {
                    val c2 = t.codePointAt(j)
                    if (ScreenPrep.isSymbol(c2) != sym) break
                    j += Character.charCount(c2)
                }
                withStyle(if (sym) base.copy(fontFamily = SymbolsFont) else base) { append(t.substring(i, j)) }
                i = j
            }
        }
    }
}

/**
 * The agent's screen for a phone: empty rows around the text cut off, the text pinned to the bottom like a chat, the size
 * chosen so the width fits (lines wrap only when even the smallest size is too wide), terminal colours, Nerd Font glyphs.
 */
@Composable
fun FittedScreen(text: String, modifier: Modifier = Modifier, emptyText: String = "Nothing on screen yet.") {
    val prepared = remember(text) { ScreenPrep.prepare(text, TerminalPalette.ANSI) }
    val links = LocalLinks.current
    val styled = remember(prepared, links) { styledScreen(prepared).let { links.mark(it, prepared.cols, it.hardToSee(Color(TerminalPalette.BACKGROUND))) } }
    val scroll = rememberScrollState()
    // Follows new output only while the reader is at the bottom; dragging up stops the following, the chip or reaching the bottom resumes it.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(scroll) {
        snapshotFlow { Triple(scroll.isScrollInProgress, scroll.value, scroll.maxValue) }.collect { (moving, v, max) -> if (moving) follow = v >= max - 8 }
    }
    LaunchedEffect(text) { if (follow) scroll.scrollTo(scroll.maxValue) }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.clip(RoundedCornerShape(12.dp)).background(Color(TerminalPalette.BACKGROUND))) {
        val inner = maxWidth - 20.dp
        val size = ScreenPrep.fontSp(prepared.cols, inner.value)
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(scroll).padding(10.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (prepared.isEmpty) Text(emptyText, color = dev.dickey.herdroid.ui.theme.TextSecondary, fontSize = 13.sp)
            else Text(
                styled, color = Color(TerminalPalette.FOREGROUND),
                style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, lineHeight = (size * 1.35f).sp),
                softWrap = true,
            )
        }
        if (!follow) Text(
            "Jump to bottom", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(20.dp)).background(Accent)
                .clickable { follow = true; scope.launch { scroll.animateScrollTo(scroll.maxValue) } }.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
