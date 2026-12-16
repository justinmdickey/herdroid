package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.GitInfo
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Success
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
