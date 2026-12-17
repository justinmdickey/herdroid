package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.ThemeState
import dev.dickey.herdroid.ui.theme.Track

/** Sending was held back because the agent is waiting on an answer: one line, two 48 dp buttons. Other notices are plain text. */
@Composable
fun NoticeStrip(notice: String, needsForce: Boolean, onSendAnyway: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp).defaultMinSize(minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (needsForce) "Agent is waiting on an answer" else notice,
            color = if (needsForce) dev.dickey.herdroid.ui.theme.Warning else Error, fontSize = 13.sp, lineHeight = 18.sp,
            maxLines = if (needsForce) 1 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (needsForce) StripButton("Send anyway", AccentText, FontWeight.SemiBold, onSendAnyway)
        StripButton("Dismiss", TextSecondary, FontWeight.Normal, onDismiss)
    }
}

@Composable
private fun StripButton(label: String, color: Color, weight: FontWeight, onClick: () -> Unit) {
    Box(Modifier.defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick).semantics { role = Role.Button }.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = color, fontSize = 13.sp, fontWeight = weight, maxLines = 1, softWrap = false)
    }
}

/** A 32 dp strip with a spinner, above the composer, while the link is down. */
@Composable
fun OfflineStrip(text: String = "Reconnecting…", modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(32.dp).background(Raised).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), color = AccentText, strokeWidth = 2.dp)
        Text(text, color = TextSecondary, fontSize = 13.sp, maxLines = 1)
    }
}

/** The agent waits on an Approve or Deny: its question lives in the approval card, so the top of the screen keeps only the task. */
fun asksPermission(a: dev.dickey.herdroid.backend.Agent): Boolean =
    a.state == dev.dickey.herdroid.backend.AgentState.Blocked && a.kind == dev.dickey.herdroid.backend.BlockedKind.Permission
