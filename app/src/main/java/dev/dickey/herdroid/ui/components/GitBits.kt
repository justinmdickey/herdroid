package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextSecondary

/** "+142 -38", green and red. Nothing when there are no line changes. */
@Composable
fun DiffStat(g: GitInfo, modifier: Modifier = Modifier, fontSize: TextUnit = 12.sp) {
    if (g.added == 0 && g.removed == 0) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("+${g.added}", color = Success, fontSize = fontSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        Text("-${g.removed}", color = Error, fontSize = fontSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** "main · 3 changed" in one line. */
@Composable
fun BranchLine(g: GitInfo, modifier: Modifier = Modifier, fontSize: TextUnit = 12.sp) {
    Text(
        g.branch + if (g.dirty > 0) " · ${g.dirty} changed" else "",
        color = TextSecondary, fontSize = fontSize, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

/** What the whole git strip says aloud: plain words, only the parts that are shown. */
internal fun stripSpeech(g: GitInfo, latency: Long?): String = buildString {
    append(when {
        g.branch == "detached" -> "Detached head"
        g.branch.startsWith("detached at ") -> "Detached head at ${g.branch.removePrefix("detached at ")}"
        else -> "On branch ${g.branch}"
    })
    if (g.dirty > 0) append(if (g.dirty == 1) ", 1 file changed" else ", ${g.dirty} files changed")
    if (g.added > 0) append(if (g.added == 1) ", 1 line added" else ", ${g.added} lines added")
    if (g.removed > 0) append(if (g.removed == 1) ", 1 line removed" else ", ${g.removed} lines removed")
    latency?.let { append(", $it milliseconds to the machine") }
    append(". Opens the changes.")
}

/** What a strip short of room keeps: the ms goes first, then the word "changed" may be cut. The numbers stay whole. */
internal enum class StripFit { All, NoMs, CutChanged }

internal fun stripFit(avail: Dp, changed: Dp, diff: Dp, ms: Dp): StripFit = when {
    avail >= changed + diff + ms -> StripFit.All
    avail >= changed + diff -> StripFit.NoMs
    else -> StripFit.CutChanged
}

/**
 * The thin line above the agent's reply box: the branch and the changes of the folder the agent works in, and the round
 * trip to the machine at the right when it is known. Only the branch name is ever cut (at the end, and in the last resort
 * the word "changed" with it, see [StripFit]); the numbers stay whole. Tapping opens the changes. Drawn only when git
 * knows something.
 */
@Composable
fun GitStrip(g: GitInfo, latency: Long?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val mono = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    val monoMed = mono.copy(fontWeight = FontWeight.Medium)
    fun widthOf(s: String, style: TextStyle = mono) = with(density) { measurer.measure(s, style).size.width.toDp() }
    val changed = if (g.dirty > 0) " · ${g.dirty} changed" else ""
    val hasDiff = g.added > 0 || g.removed > 0
    // A measured width is not a painted pixel: a little slack keeps the fit honest.
    val wChanged = if (changed.isEmpty()) 0.dp else widthOf(changed) + 2.dp
    val wDiff = if (hasDiff) widthOf("+${g.added}", monoMed) + widthOf("-${g.removed}", monoMed) + 8.dp else 0.dp
    val wMs = latency?.let { 8.dp + widthOf("$it ms") + 2.dp } ?: 0.dp
    BoxWithConstraints(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = stripSpeech(g, latency) }
            .defaultMinSize(minHeight = 48.dp),
    ) {
        val fit = stripFit(maxWidth - 32.dp, wChanged, wDiff, wMs)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            // The machine time sits at the far right when it is there; the numbers and the branch stay left.
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                // Only the branch name is ever cut. In the last resort the word "changed" and its dot go too, so the count
                // and the line numbers all stay whole.
                Text(g.branch, color = TextSecondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (g.dirty > 0) {
                    if (fit == StripFit.CutChanged) {
                        Spacer(Modifier.width(6.dp))
                        Text("${g.dirty}", color = TextSecondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                    } else Text(changed, color = TextSecondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                if (hasDiff) {
                    Spacer(Modifier.width(6.dp))
                    DiffStat(g)
                }
            }
            if (fit == StripFit.All && latency != null) Text("$latency ms", color = TextMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}
