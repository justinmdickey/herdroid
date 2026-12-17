package dev.dickey.herdroid.ui.approval

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.Choice
import dev.dickey.herdroid.backend.approval.CommandPreview
import dev.dickey.herdroid.backend.approval.LineKind
import dev.dickey.herdroid.backend.approval.Preview
import dev.dickey.herdroid.backend.approval.PreviewLine
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.ThemeState
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Warning

/** How much room there is for a card: few lines on a small phone or with large text, so the last message stays in view. */
object CardRoom {
    /** The height of the screen in lines of text, more or less: its dp over the text scale. */
    private fun room(heightDp: Int, fontScale: Float) = heightDp / fontScale

    fun lines(heightDp: Int, fontScale: Float): Int = room(heightDp, fontScale).let { if (it < 560) 2 else if (it < 720) 3 else 6 }

    fun tight(heightDp: Int, fontScale: Float): Boolean = room(heightDp, fontScale) < 720

    /** The card never takes more of the screen than this; what does not fit scrolls inside it. */
    fun maxHeightDp(heightDp: Int, fontScale: Float): Int = (heightDp * if (tight(heightDp, fontScale)) 0.53f else 0.56f).toInt()
}

/** True when the card for [a] leaves no use for 1 2 3 under it: every answer is a button with its own words. */
fun answersShown(a: Approval?): Boolean = a?.screenKey != null && (a.pair || a.choices.isNotEmpty())

/**
 * The one place a waiting prompt is answered, docked above the reply box: what the agent wants, why it asks, what exactly runs, and the
 * answers. The answers stay put; the rest scrolls when it does not fit. A tap on the command opens all of it ([ApprovalSheet]).
 */
@Composable
fun ApprovalCard(
    a: Approval, enabled: Boolean, onApprove: () -> Unit, onDeny: () -> Unit, onChoose: (Choice) -> Unit, modifier: Modifier = Modifier,
    maxHeightDp: Int? = null, maxLines: Int? = null,
) {
    val conf = LocalConfiguration.current
    val preview = a.preview(maxLines ?: CardRoom.lines(conf.screenHeightDp, conf.fontScale))
    var open by rememberSaveable(a.screenKey, a.title) { mutableStateOf(false) }
    if (open) ApprovalSheet(a, enabled, onApprove = { open = false; onApprove() }, onDeny = { open = false; onDeny() }, onChoose = { open = false; onChoose(it) }, onClose = { open = false })
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(max = (maxHeightDp ?: CardRoom.maxHeightDp(conf.screenHeightDp, conf.fontScale)).dp)
            .clip(RoundedCornerShape(16.dp)).background(Raised).padding(12.dp),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(a.title, color = TextPrimary, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
            if (a.reason.isNotEmpty()) ReasonLine(a.reason)
            if (preview.lines.isNotEmpty() || a.place.isNotEmpty()) CodeBox(CommandPreview.shortPath(a.place), preview, if (a.more(preview)) ({ open = true }) else null)
            if (!a.certain) Unsure(a.screen.isNotBlank()) { open = true }
            a.choices.forEach { ChoiceButton(it, enabled) { onChoose(it) } }
        }
        if (a.pair) AnswerPair(enabled, onApprove, onDeny, Modifier.padding(top = 10.dp))
    }
}

/** Why it asks: a small sign and the words. */
@Composable
internal fun ReasonLine(text: String, small: Boolean = false, maxLines: Int = Int.MAX_VALUE) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(HerdroidIcons.Alert, "Why it asks", tint = Warning, modifier = Modifier.padding(top = 2.dp).size(if (small) 14.dp else 16.dp))
        Text(text, color = if (small) TextSecondary else TextPrimary, fontSize = if (small) 13.sp else 14.sp, lineHeight = if (small) 18.sp else 20.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** The command or change. [onOpen] null: all of it is here already, so there is nothing to open. */
@Composable
private fun CodeBox(place: String, p: Preview, onOpen: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface)
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen).semantics { role = Role.Button; contentDescription = "Show all of it" } else Modifier).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (place.isNotEmpty()) Text(place, color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
        p.lines.forEach { CodeLine(it) }
        if (onOpen != null) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.cut.isNotEmpty()) Text(p.cut + " · ", color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            Text("Show all", color = AccentText, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** One line of a command or a change, wrapped. A marked one is what the reason names, or risky. */
@Composable
internal fun CodeLine(l: PreviewLine, modifier: Modifier = Modifier) {
    val color = when { l.kind == LineKind.Note -> TextSecondary; l.kind == LineKind.Add -> Success; l.kind == LineKind.Remove -> Error; else -> TextPrimary }
    Text(
        l.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = if (l.mark) FontWeight.SemiBold else FontWeight.Normal,
        modifier = modifier.fillMaxWidth().then(if (l.mark) Modifier.clip(RoundedCornerShape(4.dp)).background(Warning.copy(alpha = 0.22f)).padding(horizontal = 4.dp).semantics { contentDescription = "Look at this line: " + l.text } else Modifier),
    )
}

@Composable
private fun Unsure(canShow: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (canShow) Modifier.clickable(onClick = onOpen) else Modifier).defaultMinSize(minHeight = if (canShow) 40.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Could not check this on its screen", color = Warning, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
        if (canShow) Text("Show screen", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
}

/** One of the prompt's own answers, in its own words, as wide as the card. */
@Composable
internal fun ChoiceButton(c: Choice, enabled: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Track, RoundedCornerShape(12.dp))
            .then(if (enabled) Modifier.clickable { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onClick() } else Modifier)
            .semantics { role = Role.Button }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(c.text, color = if (enabled) TextPrimary else TextMuted, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
        if (c.note.isNotEmpty()) Text(c.note, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** Approve filled green, Deny with a red edge, side by side. Approve gives a confirm tick, Deny a reject tick. */
@Composable
internal fun AnswerPair(enabled: Boolean, onApprove: () -> Unit, onDeny: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    // Light-theme success fills are dark: white text there, black on the bright dark-theme fill.
    val onSolid = if (ThemeState.isDark) Color.Black else Color.White
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) Success else Track)
                .then(if (enabled) Modifier.clickable { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onApprove() } else Modifier)
                .semantics { role = Role.Button; contentDescription = "Approve" },
            contentAlignment = Alignment.Center,
        ) { Text("Approve", color = if (enabled) onSolid else TextMuted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        Box(
            Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, if (enabled) Error else Track, RoundedCornerShape(14.dp))
                .then(if (enabled) Modifier.clickable { haptic.performHapticFeedback(HapticFeedbackType.Reject); onDeny() } else Modifier)
                .semantics { role = Role.Button; contentDescription = "Deny" },
            contentAlignment = Alignment.Center,
        ) { Text("Deny", color = if (enabled) Error else TextMuted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** The same summary inside a card of the Agents list: short, and the card's own tap opens the agent. */
@Composable
fun ApprovalBrief(a: Approval) {
    val p = a.preview(2)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(a.title, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (a.reason.isNotEmpty()) ReasonLine(a.reason, small = true, maxLines = 2)
        if (a.place.isNotEmpty()) Text(CommandPreview.shortPath(a.place), color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        p.lines.forEach { CodeLine(it) }
        if (p.cut.isNotEmpty()) Text(p.cut, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
        if (!a.certain) Text("Could not check this on its screen", color = Warning, fontSize = 12.sp, lineHeight = 16.sp)
    }
}
