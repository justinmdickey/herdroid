package dev.dickey.herdroid.ui.agent.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.chat.ChatItem
import dev.dickey.herdroid.backend.chat.PendingSend
import dev.dickey.herdroid.ui.Format
import dev.dickey.herdroid.ui.theme.Accent
import dev.dickey.herdroid.ui.theme.HerdroidIcons
import dev.dickey.herdroid.ui.theme.OnAccent
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * The conversation: newest at the bottom, stuck there while you are at the bottom, a "New" pill when something arrives while you
 * are reading above. Stateless: [items] and the agent's Herdr state in, pixels out. Approve and Deny are not here (they are the
 * docked bar, driven by Herdr's state, never by what the transcript says).
 */
@Composable
fun ChatPane(items: List<ChatItem>, agent: Agent?, nowMs: Long, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault(), pending: List<PendingSend> = emptyList()) {
    val rows = remember(items, zone) { ChatRows.build(items, zone) }
    val working = agent != null && agent.state == AgentState.Working
    val waiting = agent?.state == AgentState.Blocked
    val state = rememberLazyListState()
    // Index 0 is the bottom (reverse layout), and the working line, when shown, is index 0.
    val extra = if (working) 1 else 0
    val total = rows.size + pending.size + extra
    var stick by remember { mutableStateOf(true) }
    var seen by remember { mutableIntStateOf(total) }
    LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < 80 }.collect { stick = it; if (it) seen = total } }
    LaunchedEffect(rows.firstOrNull()?.key, rows.lastOrNull()?.key, total, working) {
        if (stick) { state.scrollToItem(0); seen = total }
    }
    // Your own message always comes into view, also when you were reading above.
    LaunchedEffect(pending.lastOrNull()?.id) { if (pending.isNotEmpty()) { state.scrollToItem(0); seen = total } }
    val fresh by remember { derivedStateOf { !stick && total > seen } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = state, reverseLayout = true, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (working) item(key = "working") { WorkingIndicator(Format.ago(nowMs, agent.sinceMs), Format.taskLine(agent.task)) }
            if (rows.isEmpty() && pending.isEmpty() && !working) item(key = "new-conversation") {
                Text("New conversation", color = dev.dickey.herdroid.ui.theme.TextMuted, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            items(pending.asReversed(), key = { "pending-" + it.id }) { PendingBubble(it) }
            val rev = rows.asReversed()
            itemsIndexed(rev, key = { _, r -> r.key }) { i, r ->
                // The last running tool call is what a blocked agent is asking about.
                val lastRow = i == 0
                when (r) {
                    is ChatRow.Time -> TimeLine(r.label)
                    is ChatRow.User -> UserBubble(r.item)
                    is ChatRow.Agent -> AgentBubble(r.item, agent, r.first)
                    is ChatRow.Think -> ThinkingRow(r.item)
                    is ChatRow.Tools -> androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolsCard(r.calls, waiting = waiting && lastRow)
                        val imgs = r.calls.flatMap { it.images }.distinctBy { it.key }.take(dev.dickey.herdroid.backend.chat.ImageRefs.MAX_PER_ITEM)
                        if (imgs.isNotEmpty()) ImageStrip(imgs, Modifier.padding(start = 36.dp))
                    }
                    is ChatRow.Note -> NoticeLine(r.item)
                    is ChatRow.Chip -> UnsupportedChip(r.item)
                }
            }
        }
        if (fresh) Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(50)).background(Accent)
                .clickable { scope.launch { state.animateScrollToItem(0) } }.padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { role = Role.Button; contentDescription = "Jump to the latest message" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(HerdroidIcons.ArrowDown, null, tint = OnAccent, modifier = Modifier.size(16.dp))
            Text("  New", color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}


