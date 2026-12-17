package dev.dickey.herdroid.ui.text

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.links.Links
import dev.dickey.herdroid.ui.links.LocalLinks
import dev.dickey.herdroid.ui.links.hardToSee
import dev.dickey.herdroid.ui.links.mark
import dev.dickey.herdroid.ui.search.Hits
import dev.dickey.herdroid.ui.search.OutputLog
import dev.dickey.herdroid.ui.search.Span
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.TerminalPalette

/**
 * [FittedScreen] while it is searched: the same text with all the history that was read, one row per line so that thousands of them stay
 * quick, and the matches marked. The current match is brought into view when it becomes current, not when output comes.
 */
@Composable
fun SearchedScreen(log: OutputLog?, hits: Hits, modifier: Modifier = Modifier) {
    val links = LocalLinks.current
    BoxWithConstraints(modifier.clip(RoundedCornerShape(12.dp)).background(Color(TerminalPalette.BACKGROUND))) {
        if (log == null || log.lines.isEmpty()) return@BoxWithConstraints
        val size = ScreenPrep.fontSp(log.cols, (maxWidth - 20.dp).value)
        val list = rememberLazyListState(log.lines.lastIndex)
        var following by remember { mutableStateOf(true) }
        LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (moving, more) -> if (moving) following = !more } }
        // The history comes in above what is shown: the same lines stay in view.
        val top = remember { longArrayOf(log.first) }
        SideEffect {
            val added = (top[0] - log.first).toInt()
            if (added != 0) list.requestScrollToItem((list.firstVisibleItemIndex + added).coerceIn(0, log.lines.lastIndex), list.firstVisibleItemScrollOffset)
            top[0] = log.first
        }
        val now by rememberUpdatedState(log)
        LaunchedEffect(hits.words, hits.waiting, hits.steps) {
            val match = hits.now ?: return@LaunchedEffect
            following = false
            val i = (match.line - now.first).toInt()
            val view = list.layoutInfo
            val seen = view.visibleItemsInfo.any { it.index == i && it.offset >= 0 && it.offset + it.size <= view.viewportEndOffset }
            if (!seen && i in now.lines.indices) list.scrollToItem(i, -view.viewportSize.height / 3)
        }
        // Without a match the newest output stays in view, as it does without a search.
        LaunchedEffect(log) { if (following && hits.now == null) list.scrollToItem(log.lines.lastIndex) }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.Bottom) {
            items(log.lines.size) { i ->
                val number = log.first + i
                val line = log.lines[i]; val next = log.lines.getOrNull(i + 1)
                val styled = remember(line, next, links, log.cols) { line(log, i, links) }
                val marks = hits.on(number, number)
                Text(
                    if (marks.isEmpty()) styled else styled.marked(marks), color = Color(TerminalPalette.FOREGROUND), softWrap = true,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace, fontSize = size.sp, lineHeight = (size * 1.35f).sp,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
                    ),
                )
            }
        }
    }
}

/** One line in its colours, with its links. The line under it is looked at too: an address may go on there. */
private fun line(log: OutputLog, i: Int, links: Links): AnnotatedString {
    val both = styledScreen(PreparedScreen(listOfNotNull(log.lines[i], log.lines.getOrNull(i + 1)).map { it.runs }, log.cols))
    return links.mark(both, log.cols, both.hardToSee(Color(TerminalPalette.BACKGROUND))).subSequence(0, log.lines[i].text.length)
}

private fun AnnotatedString.marked(marks: List<Pair<Span, Boolean>>): AnnotatedString = AnnotatedString.Builder(this).apply {
    for ((s, current) in marks) addStyle(if (current) SpanStyle(color = OnAccent, background = Accent) else SpanStyle(background = Accent.copy(alpha = 0.3f)), s.start, s.end)
}.toAnnotatedString()
