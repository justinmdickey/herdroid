package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        Text("+${g.added}", color = Success, fontSize = fontSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(6.dp))
        Text("-${g.removed}", color = Error, fontSize = fontSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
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
    append(if (g.branch == "detached") "Detached head" else "On branch ${g.branch}")
    if (g.dirty > 0) append(if (g.dirty == 1) ", 1 file changed" else ", ${g.dirty} files changed")
    if (g.added > 0) append(if (g.added == 1) ", 1 line added" else ", ${g.added} lines added")
    if (g.removed > 0) append(if (g.removed == 1) ", 1 line removed" else ", ${g.removed} lines removed")
    latency?.let { append(", $it milliseconds to the machine") }
    append(". Opens the changes.")
}

/**
 * The thin line above the agent's reply box: the branch and the changes of the folder the agent works in
 * ([BranchLine] then [DiffStat], the branch cut at the end while the numbers stay whole), and the round trip to the machine
 * at the right when it is known. Tapping opens the changes. Drawn only when git knows something.
 */
@Composable
fun GitStrip(g: GitInfo, latency: Long?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = stripSpeech(g, latency) }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        // The branch takes what it needs and is cut only when it must; the machine time sits at the far right.
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
            BranchLine(g, Modifier.weight(1f, fill = false))
            if (g.added > 0 || g.removed > 0) {
                Spacer(Modifier.width(6.dp))
                DiffStat(g)
            }
        }
        latency?.let {
            Spacer(Modifier.width(8.dp))
            Text("$it ms", color = TextMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}
