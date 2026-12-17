package dev.dickey.herdroid.ui.agent

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import dev.dickey.herdroid.ui.components.KeyChip
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track

/**
 * One calm row under the screen. 1/2/3 appear only while a numbered prompt is on screen, the arrows are one d-pad control and
 * Enter is the only full-size key; those stay automatic. The keys behind "Keys" are the person's saved quick keys (Settings):
 * a key goes out through [onKey], a snippet goes into the reply box through [onInsert] and is never sent by itself.
 */
@Composable
fun QuickKeyPanel(digits: List<String>, enabled: Boolean, onKey: (String) -> Unit, keys: List<QuickKey> = QuickKeys.DEFAULT_SCREEN, onInsert: (String) -> Unit = {}) {
    var more by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            digits.forEach { d -> KeyChip(d, enabled = enabled) { onKey(d) } }
            DPad(enabled, onKey)
            if (digits.isEmpty()) KeyChip("Enter", enabled = enabled) { onKey("enter") }
            if (keys.isNotEmpty() || digits.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                Text(
                    if (more) "Less" else "Keys", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more }.padding(horizontal = 8.dp, vertical = 10.dp)
                        .semantics { role = Role.Button; contentDescription = if (more) "Hide more keys" else "More keys" },
                )
            }
        }
        if (more && (keys.isNotEmpty() || digits.isNotEmpty())) {
            // A long saved list or a long snippet must not run off the edge: the row scrolls sideways.
            Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (digits.isNotEmpty()) SmallKey("Enter", enabled) { onKey("enter") } // a digit usually answers a numbered prompt; Enter stays one tap away
                keys.forEach { k ->
                    when (k) {
                        is QuickKey.Text -> SmallKey(QuickKeys.chipLabel(k), enabled, QuickKeys.chipSpeech(k)) { onInsert(k.value) }
                        else -> QuickKeys.wire(k)?.let { SmallKey(QuickKeys.chipLabel(k), enabled, QuickKeys.chipSpeech(k)) { onKey(it) } }
                    }
                }
            }
        }
    }
}

/** The four arrows as one outlined control, 40 dp tall like the other keys. */
@Composable
private fun DPad(enabled: Boolean, onKey: (String) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.height(40.dp).clip(shape).border(1.dp, Track, shape), verticalAlignment = Alignment.CenterVertically) {
        listOf("←" to "left", "↑" to "up", "↓" to "down", "→" to "right").forEachIndexed { i, (glyph, key) ->
            if (i > 0) Box(Modifier.width(1.dp).height(20.dp).border(0.5.dp, Track))
            Box(
                Modifier.width(30.dp).height(40.dp).then(if (enabled) Modifier.clickable { onKey(key) } else Modifier)
                    .semantics { role = Role.Button; contentDescription = "Arrow $key" },
                contentAlignment = Alignment.Center,
            ) { Text(glyph, color = if (enabled) TextPrimary else TextMuted, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun SmallKey(label: String, enabled: Boolean, speech: String = label, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 32.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, Track, RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { role = Role.Button; contentDescription = speech }.padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (enabled) TextSecondary else TextMuted, fontSize = 12.sp, maxLines = 1) }
}
