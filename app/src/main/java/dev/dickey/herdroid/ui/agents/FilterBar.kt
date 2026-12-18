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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.height
import dev.dickey.herdroid.ui.components.IconAction
import dev.dickey.herdroid.ui.theme.HerdroidIcons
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
import dev.dickey.herdroid.ui.theme.TextSecondary
import dev.dickey.herdroid.ui.theme.Track

/** A machine to filter by: its id and the name shown on the chip. */
data class MachineChip(val id: String, val name: String)

/** The search field that replaces the Agents title while searching: close at the left, the field, and a clear icon. 56 dp like the header. */
@Composable
fun SearchHeader(query: String, onQuery: (String) -> Unit, onClose: () -> Unit, placeholder: String = "Search agents") {
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(HerdroidIcons.Back, "Close search", onClick = onClose)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, color = TextMuted, fontSize = 16.sp)
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 16.sp), cursorBrush = SolidColor(AccentText),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = placeholder },
            )
        }
        if (query.isNotEmpty()) IconAction(HerdroidIcons.Close, "Clear search", tint = TextSecondary) { onQuery("") }
    }
}

/** The chips ("Needs you 4", one per machine). They are the first item of the list, so they scroll away with it. */
@Composable
fun FilterChips(filter: AgentFilter, machines: List<MachineChip>, needsYou: Int, onChange: (AgentFilter) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(if (needsYou > 0) "Needs you $needsYou" else "Needs you", filter.needsYouOnly) { onChange(filter.copy(needsYouOnly = !filter.needsYouOnly)) }
        if (machines.size > 1) machines.forEach { m -> Chip(m.name, filter.machineId == m.id) { onChange(filter.copy(machineId = if (filter.machineId == m.id) null else m.id)) } }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minHeight = 40.dp).clip(RoundedCornerShape(18.dp))
            .then(if (on) Modifier.background(Accent) else Modifier.border(1.dp, Track, RoundedCornerShape(18.dp)))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (on) OnAccent else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}
