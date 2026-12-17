package dev.dickey.herdroid.ui.agent.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.chat.Thinking
import dev.dickey.herdroid.backend.chat.ToolCall
import dev.dickey.herdroid.backend.chat.ToolStatus
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Warning

private val Indent = 36.dp

/** "Thinking", one muted line with a chevron; open it for the text. */
@Composable
fun ThinkingRow(t: Thinking, modifier: Modifier = Modifier) {
    var open by rememberSaveable(t.id) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(start = Indent).animateContentSize()) {
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = !open }.defaultMinSize(minHeight = 40.dp).padding(end = 8.dp).semantics { role = Role.Button; contentDescription = if (open) "Hide thinking" else "Show thinking" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Thinking", color = TextMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Chevron(open)
        }
        if (open) Text(t.text, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp, fontStyle = FontStyle.Italic, modifier = Modifier.padding(bottom = 6.dp))
    }
}

@Composable
internal fun Chevron(open: Boolean) =
    Icon(HerdroidIcons.ChevronDown, null, tint = TextMuted, modifier = Modifier.padding(start = 2.dp).size(16.dp).rotate(if (open) 180f else 0f))

@Composable
private fun StatusGlyph(s: ToolStatus, waiting: Boolean) {
    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        when {
            s == ToolStatus.Error -> Icon(HerdroidIcons.Close, "Failed", tint = Error, modifier = Modifier.size(14.dp))
            s == ToolStatus.Ok -> Icon(HerdroidIcons.Check, "Done", tint = Success, modifier = Modifier.size(14.dp))
            waiting -> Icon(HerdroidIcons.Alert, "Waiting for you", tint = Warning, modifier = Modifier.size(15.dp))
            else -> CircularProgressIndicator(Modifier.size(13.dp), color = AccentText, strokeWidth = 1.6.dp)
        }
    }
}

/**
 * One or several tool calls as a card. One call: a row you can open for its input and output. Several: "N steps" with the latest
 * one named, collapsed; open it for the rows. [waiting] marks a running call as waiting for the user (Herdr says it is blocked).
 */
@Composable
fun ToolsCard(calls: List<ToolCall>, waiting: Boolean, modifier: Modifier = Modifier) {
    val key = calls.first().id
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val running = calls.lastOrNull { it.status == ToolStatus.Running }
    val failed = calls.any { it.status == ToolStatus.Error }
    Column(modifier.fillMaxWidth().padding(start = Indent).clip(RoundedCornerShape(14.dp)).background(Surface).animateContentSize()) {
        if (calls.size == 1) {
            ToolRow(calls[0], waiting && calls[0].status == ToolStatus.Running)
        } else {
            val shown = running ?: calls.last()
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.defaultMinSize(minHeight = 48.dp).padding(horizontal = 12.dp).semantics { role = Role.Button; contentDescription = (if (open) "Hide " else "Show ") + calls.size + " steps" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusGlyph(if (running != null) ToolStatus.Running else if (failed) ToolStatus.Error else ToolStatus.Ok, waiting && running != null)
                Spacer(Modifier.width(10.dp))
                Text(calls.size.toString() + " steps", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (!open) Text("  " + shown.summary, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
                Chevron(open)
            }
            if (open) calls.forEach { ToolRow(it, waiting && it.status == ToolStatus.Running) }
        }
    }
}

@Composable
private fun ToolRow(c: ToolCall, waiting: Boolean) {
    var open by rememberSaveable(c.id) { mutableStateOf(false) }
    val canOpen = c.input != null || c.output != null
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(if (canOpen) Modifier.clickable { open = !open } else Modifier).defaultMinSize(minHeight = 48.dp).padding(horizontal = 12.dp)
                .semantics { if (canOpen) { role = Role.Button; contentDescription = (if (open) "Hide " else "Show ") + c.name } },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusGlyph(c.status, waiting)
            Spacer(Modifier.width(10.dp))
            Text(c.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (c.summary.isNotBlank()) Text("  " + c.summary, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            else Spacer(Modifier.weight(1f))
            if (canOpen) Chevron(open)
        }
        if (open) Column(Modifier.padding(start = 40.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            c.input?.let { Snippet(it, maxLines = 6) }
            c.output?.let { Snippet(it, maxLines = 12, error = c.status == ToolStatus.Error) }
        }
    }
}

/** Monospace text in a raised box: a few lines, then "Show more". */
@Composable
private fun Snippet(text: String, maxLines: Int, error: Boolean = false) {
    var all by rememberSaveable(text.hashCode()) { mutableStateOf(false) }
    val long = text.lineSequence().count() > maxLines
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Raised).padding(10.dp)) {
        Text(
            dev.dickey.herdroid.ui.links.rememberLinked(text.trimEnd()), style = ChatMono.copy(fontSize = 12.sp, lineHeight = 17.sp, color = if (error) Error else TextSecondary),
            maxLines = if (all) Int.MAX_VALUE else maxLines, overflow = TextOverflow.Clip,
            modifier = Modifier.horizontalScroll(rememberScrollState()), softWrap = false,
        )
        if (long) Text(
            if (all) "Show less" else "Show more", color = AccentText, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable { all = !all }.padding(top = 8.dp, bottom = 2.dp).semantics { role = Role.Button },
        )
    }
}
