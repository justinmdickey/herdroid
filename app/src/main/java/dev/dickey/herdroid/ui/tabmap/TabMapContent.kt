package dev.dickey.herdroid.ui.tabmap

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.ui.components.ScreenHeader
import dev.dickey.herdroid.ui.components.stateColor
import dev.dickey.herdroid.ui.shell.TwoPaneLayout
import dev.dickey.herdroid.ui.theme.Hairline
import dev.dickey.herdroid.ui.theme.Raised
import dev.dickey.herdroid.ui.theme.TerminalPalette
import dev.dickey.herdroid.ui.theme.TextMuted
import dev.dickey.herdroid.ui.theme.TextPrimary

/** What one tile of the tab map shows, as plain data: the agent behind the terminal, its last lines, and whether a read failed. */
data class TabTileUi(
    /** The terminal's agent, null for a pane the document lists but that no longer exists. */
    val ref: AgentRef?,
    val name: String,
    val state: AgentState,
    /** The state in words, as the agent cards say it. Empty for a Gone tile. */
    val stateLabel: String,
    /** The last [dev.dickey.herdroid.backend.TabMap.LINES] lines of the terminal's screen. */
    val lines: List<String>,
    /** The last read failed: [lines] are the last ones that worked. */
    val stale: Boolean,
) {
    val gone: Boolean get() = ref == null
}

/** One tab of a space that has a map to open: which tab, what to call it, how many panes it holds. */
data class TabWayIn(val tabId: String, val name: String, val panes: Int)

/** How many columns the tiles take: two on a phone, a third on a wide window (the app's width rule). */
object TabMapGrid {
    fun columns(width: Dp): Int = if (TwoPaneLayout.isWide(width)) 3 else 2
}

/** How tall a tile's screen box is: the six lines, exactly, so every tile is the same height. */
@Composable
private fun screenBoxHeight(): Dp {
    val linePx = with(LocalDensity.current) { 13.sp.toDp() }
    return linePx * 6 + 12.dp
}

/**
 * The tab map: one tile per terminal of one tab, in the tab's order. A tile shows the agent's name, its state (a dot and the word,
 * like the agent cards) and the last lines of its screen in the terminal font; a terminal the document lists but that no longer
 * exists gets a quiet "Gone" tile. Tapping a tile opens that agent. Stateless: [TabMapRoute] feeds it.
 */
@Composable
fun TabMapContent(
    title: String,
    subtitle: String,
    tiles: List<TabTileUi>,
    onBack: () -> Unit,
    onOpen: (AgentRef) -> Unit,
) = Column(Modifier.fillMaxSize()) {
    ScreenHeader(title, subtitle = subtitle, onBack = onBack)
    if (tiles.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No panes in this tab", color = TextMuted, fontSize = 14.sp)
        }
        return@Column
    }
    val boxHeight = screenBoxHeight()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = TabMapGrid.columns(maxWidth)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tiles.chunked(columns).forEach { rowTiles ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowTiles.forEach { t -> Tile(t, Modifier.weight(1f), boxHeight, onOpen) }
                    // A last row that does not fill the grid keeps its tiles the width of the full ones.
                    repeat(columns - rowTiles.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Tile(t: TabTileUi, modifier: Modifier, boxHeight: Dp, onOpen: (AgentRef) -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Raised)
            .then(if (t.ref != null) Modifier.clickable { onOpen(t.ref) } else Modifier)
            .semantics { contentDescription = t.name; if (t.ref != null) role = Role.Button }
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (t.gone) Hairline else stateColor(t.state)))
            Spacer(Modifier.width(6.dp))
            Text(
                if (t.gone) "Gone" else t.name, color = if (t.gone) TextMuted else TextPrimary,
                fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (t.stale && !t.gone) { Spacer(Modifier.width(6.dp)); Text("Stale", color = TextMuted, fontSize = 11.sp, maxLines = 1, softWrap = false) }
        }
        if (!t.gone) {
            Text(t.stateLabel, color = stateColor(t.state), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
        }
        Box(
            Modifier.fillMaxWidth().padding(top = if (t.gone) 18.dp else 4.dp).height(boxHeight)
                .clip(RoundedCornerShape(8.dp)).background(Color(TerminalPalette.BACKGROUND)).padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            if (!t.gone && t.lines.isNotEmpty()) {
                Text(
                    t.lines.joinToString("\n"), color = Color(TerminalPalette.FOREGROUND),
                    fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp,
                    maxLines = 6, softWrap = false, overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

