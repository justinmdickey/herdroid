package dev.dickey.herdroid.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.notify.MuteFor
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary

/** The agents muted right now, so a row finds its own without every list handing them on. */
val LocalMuted = compositionLocalOf<Set<AgentRef>> { emptySet() }

/** The small crossed-out bell next to the name of a muted agent; nothing for the others. */
@Composable
fun MutedMark(ref: AgentRef) {
    if (ref in LocalMuted.current) Icon(HerdroidIcons.BellOff, contentDescription = "Muted", tint = TextMuted, modifier = Modifier.padding(start = 8.dp).size(14.dp))
}

/** How long to mute, as a menu on the Mute button. */
@Composable
fun MuteMenu(open: Boolean, onPick: (MuteFor) -> Unit, onDismiss: () -> Unit) {
    DropdownMenu(open, onDismiss, containerColor = Raised) {
        MuteFor.entries.forEach { how -> DropdownMenuItem(text = { Text(how.label, color = TextPrimary) }, onClick = { onDismiss(); onPick(how) }) }
    }
}
