package dev.dickey.herdroid.ui.agent.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.chat.AgentMsg
import dev.dickey.herdroid.backend.chat.Notice
import dev.dickey.herdroid.backend.chat.Unsupported
import dev.dickey.herdroid.backend.chat.UserMsg
import dev.dickey.herdroid.ui.logo.AgentLogo
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary

/** The user's message: right-aligned, accent-tinted, at most 85% of the width, with a small tail corner. */
@Composable
fun UserBubble(m: UserMsg, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier.fillMaxWidth(0.85f).wrapContentWidth(Alignment.End)
                .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(Accent.copy(alpha = 0.18f)).padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            androidx.compose.foundation.layout.Column {
                if (m.text.isNotBlank()) SelectionContainer { Text(dev.dickey.herdroid.ui.links.rememberLinked(m.text), style = ChatBody) }
                if (m.images.isNotEmpty()) ImageStrip(m.images, Modifier.padding(top = if (m.text.isBlank()) 0.dp else 8.dp))
                val labels = if (m.images.isEmpty()) m.attachments else m.attachments.filter { it != "Image" }
                if (labels.isNotEmpty()) Text(
                    labels.joinToString(" · "), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = if (m.text.isBlank()) 0.dp else 6.dp),
                )
            }
        }
    }
}

/** A message on its way: the shape of the real one, grey, with the word for it. The real bubble takes its place. */
@Composable
fun PendingBubble(p: dev.dickey.herdroid.backend.chat.PendingSend, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxWidth(0.85f).wrapContentWidth(Alignment.End)
                .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(Raised).padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(p.text, style = ChatBody, color = TextSecondary)
            Text(if (p.sentAtMs == null) "Sending" else "Sent", color = TextMuted, fontSize = 12.sp, modifier = Modifier.align(Alignment.End).padding(top = 4.dp))
        }
    }
}

/** The agent's message: no fill, full width, markdown; the logo marks the first one of a run. */
@Composable
fun AgentBubble(m: AgentMsg, agent: Agent?, first: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Box(Modifier.width(26.dp).padding(top = 2.dp)) { if (first && agent != null) AgentLogo(agent, size = 22.dp, stateDot = false) }
        Spacer(Modifier.width(10.dp))
        SelectionContainer(Modifier.weight(1f)) { ChatMarkdown(m.markdown) }
    }
}

@Composable
fun NoticeLine(n: Notice, modifier: Modifier = Modifier) {
    val detail = n.detail ?: return Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(n.text, color = TextMuted, fontSize = 12.sp, maxLines = 2) }
    var open by rememberSaveable(n.id) { mutableStateOf(false) }
    var cut by remember(n.id) { mutableStateOf(false) }
    // Nothing to open when the line already shows every word.
    val more = open || cut || '\n' in detail
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(if (more) Modifier.clickable { open = !open }.defaultMinSize(minHeight = 48.dp).semantics { role = Role.Button; contentDescription = if (open) "Show less" else "Show all of it" } else Modifier),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(n.text, color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) cut = true }, modifier = Modifier.weight(1f, fill = false))
            if (more) Chevron(open)
        }
        if (open) SelectionContainer { Text(detail, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) }
    }
}

@Composable
fun TimeLine(label: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) { Text(label, color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun UnsupportedChip(u: Unsupported, modifier: Modifier = Modifier) {
    Box(modifier.padding(start = 36.dp)) {
        Text("Unsupported: " + u.kind, color = TextMuted, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Raised).padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** Thumbnails stacked with a small gap. */
@Composable
fun ImageStrip(images: List<dev.dickey.herdroid.backend.chat.ImageRef>, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { images.forEach { ImageThumb(it) } }
}
