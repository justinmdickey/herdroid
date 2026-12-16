package dev.dickey.herdroid.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.AccentText
import dev.dickey.herdroid.ui.theme.OnAccent
import dev.dickey.herdroid.ui.theme.Surface
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary
import dev.dickey.herdroid.ui.theme.Track

/** A machine to filter by: its id and the name shown on the chip. */
data class MachineChip(val id: String, val name: String)

/** The search field and the chips ("Needs you", one per machine) above the Agents list. */
@Composable
fun FilterBar(filter: AgentFilter, machines: List<MachineChip>, onChange: (AgentFilter) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Surface).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (filter.query.isEmpty()) Text("Search agents", color = TextMuted, fontSize = 15.sp)
                BasicTextField(
                    value = filter.query, onValueChange = { onChange(filter.copy(query = it)) }, singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp), cursorBrush = SolidColor(AccentText),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search agents" },
                )
            }
            if (filter.query.isNotEmpty()) Text("Clear", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onChange(filter.copy(query = "")) }.padding(start = 8.dp))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Needs you", filter.needsYouOnly) { onChange(filter.copy(needsYouOnly = !filter.needsYouOnly)) }
            if (machines.size > 1) machines.forEach { m -> Chip(m.name, filter.machineId == m.id) { onChange(filter.copy(machineId = if (filter.machineId == m.id) null else m.id)) } }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minHeight = 36.dp).clip(RoundedCornerShape(18.dp))
            .then(if (on) Modifier.background(Accent) else Modifier.border(1.dp, Track, RoundedCornerShape(18.dp)))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) OnAccent else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}
