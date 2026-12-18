package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Info
import dev.dickey.herdroid.ui.theme.Success
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track
import dev.dickey.herdroid.ui.theme.Warning

/** The colour an agent state is drawn in. Blocked is the loud one: it is what the user opens the app for. */
@Composable
fun stateColor(s: AgentState): Color = when (s) {
    AgentState.Blocked -> Warning
    AgentState.Error -> Error
    AgentState.Done -> Success
    AgentState.Working -> Info
    AgentState.Idle, AgentState.None -> TextMuted
}

/** A small rounded label: a dot and the state in words, tinted. */
@Composable
fun StatePill(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** 48 dp tap target holding a 24 dp line icon. */
@Composable
fun IconAction(icon: ImageVector, description: String, tint: Color = TextPrimary, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = description; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (enabled) tint else TextMuted, modifier = Modifier.size(24.dp)) }
}

/** The screen header: 48 dp, title in 18 sp bold, an optional back arrow, actions on the right. [onSubtitleClick] makes the subtitle line tappable. [swipe] adds gestures to the whole header (a pane hop, see [paneSwipe]). */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, leading: (@Composable () -> Unit)? = null, overflow: TextOverflow = TextOverflow.Ellipsis, onSubtitleClick: (() -> Unit)? = null, swipe: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).then(swipe), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconAction(HerdroidIcons.Back, "Back", onClick = onBack) else Spacer(Modifier.width(16.dp))
        if (leading != null) { leading(); Spacer(Modifier.width(10.dp)) }
        // A tappable subtitle makes the whole title block the target (48 dp tall), so the header keeps its height and place.
        Column(Modifier.weight(1f).then(if (onSubtitleClick != null) Modifier.clickable(onClick = onSubtitleClick).semantics { role = Role.Button } else Modifier)) {
            Text(title, color = TextPrimary, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = overflow)
            if (subtitle != null) Text(
                subtitle, color = TextSecondary, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = overflow,
            )
        }
        actions()
    }
}

/** A small outlined key/button: used by the quick keys row. [description] is what a screen reader says; the label is what the chip draws. */
@Composable
fun KeyChip(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, description: String? = null, minHeight: androidx.compose.ui.unit.Dp = 40.dp, onClick: () -> Unit) {
    Box(
        modifier.defaultMinSize(minWidth = 44.dp, minHeight = minHeight).clip(RoundedCornerShape(10.dp)).border(1.dp, Track, RoundedCornerShape(10.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { role = Role.Button; if (description != null) contentDescription = description }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) TextPrimary else TextMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

/** A filled accent button, 40 dp tall; [tint] overrides the fill (Approve green, Deny red). */
@Composable
fun SolidButton(text: String, modifier: Modifier = Modifier, fill: Color, onFill: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (enabled) fill else Track)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier).semantics { role = Role.Button }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) onFill else TextMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

/** Centered empty-state block: a title, one muted line, and what the caller adds below. */
@Composable
fun EmptyState(title: String, line: String, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        // The app mark, 56 dp: the launcher icon's own two layers.
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.dickey.herdroid.R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.dickey.herdroid.R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.5f))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(line, color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        content()
    }
}

/** A text-only action with a 48 dp tap target ("Copy fix", "Change", "Try the demo"). */
@Composable
fun TextAction(label: String, modifier: Modifier = Modifier, color: Color = AccentText, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(12.dp)).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { role = Role.Button }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) color else TextMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false) }
}
