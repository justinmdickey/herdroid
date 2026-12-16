package dev.dickey.herdroid.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.components.KeyChip
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Background
import dev.dickey.herdroid.ui.theme.Error
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.TerminalPalette
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track

/** The extra keys under the terminal. [Ctrl] is sticky: the next key (typed or tapped here) carries it, then it clears. */
enum class ExtraKey(val label: String) { Esc("Esc"), Tab("Tab"), Ctrl("Ctrl"), Left("←"), Down("↓"), Up("↑"), Right("→"), One("1"), Two("2"), Three("3"), Enter("Enter") }

data class TerminalUi(
    val title: String,
    val subtitle: String?,
    val state: TermState,
    val ctrlOn: Boolean = false,
    val fontSp: Int = 12,
    val canCopy: Boolean = false,
    /** Watching without owning the size: typing is off and the pane keeps the desktop's size. */
    val viewOnly: Boolean = false,
    /** The server can do both: show the switch between "View only" and "Take control". */
    val canSwitch: Boolean = false,
)

class TerminalCallbacks(
    val onBack: () -> Unit = {},
    val onKey: (ExtraKey) -> Unit = {},
    val onCopy: () -> Unit = {},
    val onSmaller: () -> Unit = {},
    val onLarger: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onTakeControl: () -> Unit = {},
    val onViewOnly: () -> Unit = {},
)

/** Stateless layout: header, the terminal view in [terminal], a status line, the extra-keys row. */
@Composable
fun TerminalContent(ui: TerminalUi, cb: TerminalCallbacks, terminal: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Background)) {
        ScreenHeader(ui.title, ui.subtitle, onBack = cb.onBack) {
            Text("A−", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onSmaller).defaultMinSize(minWidth = 40.dp, minHeight = 48.dp).padding(top = 12.dp))
            Text("A+", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = cb.onLarger).defaultMinSize(minWidth = 40.dp, minHeight = 48.dp).padding(top = 12.dp))
            if (ui.canCopy) IconAction(HerdroidIcons.Copy, "Copy selection", onClick = cb.onCopy)
        }
        if (ui.canSwitch) ModeBar(ui.viewOnly, cb)
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(TerminalPalette.BACKGROUND))) {
            terminal()
            when (val s = ui.state) {
                TermState.Connecting -> Status("Connecting…", null, Modifier.align(Alignment.Center))
                TermState.Live -> Unit
                is TermState.Reconnecting -> Status("Connection lost. Reconnecting (${s.attempt})…", null, Modifier.align(Alignment.BottomCenter))
                is TermState.Ended -> Status(if (s.reason.isNullOrBlank()) "Session ended" else "Session ended (${s.reason})", cb.onReconnect, Modifier.align(Alignment.BottomCenter))
                is TermState.Failed -> Status(s.message, cb.onReconnect, Modifier.align(Alignment.BottomCenter), error = true)
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExtraKey.entries.forEach { k ->
                if (k == ExtraKey.Ctrl) CtrlChip(ui.ctrlOn) { cb.onKey(k) } else KeyChip(k.label, enabled = ui.state == TermState.Live && !ui.viewOnly) { cb.onKey(k) }
            }
        }
    }
}

/** Says which mode the live view is in and offers the other one. Taking control resizes the pane to this phone. */
@Composable
private fun ModeBar(viewOnly: Boolean, cb: TerminalCallbacks) {
    Row(Modifier.fillMaxWidth().background(Raised).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (viewOnly) "View only. The session keeps its size on your other screens." else "Controlling. The session is sized to this phone.",
            color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f),
        )
        Text(
            if (viewOnly) "Take control" else "View only", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = if (viewOnly) cb.onTakeControl else cb.onViewOnly).defaultMinSize(minHeight = 40.dp).padding(vertical = 10.dp),
        )
    }
}

@Composable
private fun CtrlChip(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 40.dp).clip(RoundedCornerShape(10.dp))
            .then(if (on) Modifier.background(Accent) else Modifier.border(1.dp, Track, RoundedCornerShape(10.dp)))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text("Ctrl", color = if (on) OnAccent else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun Status(text: String, action: (() -> Unit)?, modifier: Modifier, error: Boolean = false) {
    Row(
        modifier.padding(12.dp).clip(RoundedCornerShape(12.dp)).background(Raised).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = if (error) Error else TextSecondary, fontSize = 14.sp)
        if (action != null) Text("Reconnect", color = AccentText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = action).padding(4.dp))
    }
}
