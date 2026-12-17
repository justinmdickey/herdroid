package dev.dickey.herdroid.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.terminal.TerminalSample
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TerminalLook
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.TextSecondary

/**
 * The terminal's colours, with the piece of output above the list redrawn in whatever is picked: a tap changes the preview at once,
 * so nothing is chosen blind. Saving happens on every tap, Done only closes.
 */
@Composable
fun TerminalLookPicker(current: TerminalLook, sizeSp: Int, onPick: (TerminalLook) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised, shape = RoundedCornerShape(12.dp),
        title = { Text("Terminal colours", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                TerminalSample(current, Modifier.fillMaxWidth(), sizeSp)
                Spacer(Modifier.padding(bottom = 4.dp))
                TerminalLook.entries.forEach { look ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(look) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = look == current, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = AccentText))
                        Text(look.label, Modifier.padding(start = 12.dp), color = TextPrimary, fontSize = 16.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (look == TerminalLook.APP) "today's colours" else look.source, color = TextSecondary, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = AccentText) } },
    )
}