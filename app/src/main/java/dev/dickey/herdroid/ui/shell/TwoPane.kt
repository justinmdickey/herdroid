package dev.dickey.herdroid.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.ui.theme.Hairline
import dev.dickey.herdroid.ui.theme.TextSecondary

/**
 * The width rules of the two-pane layout, pure so a JVM test can pin them. Wide means the window is at least [WIDE] across; below that
 * the app is the one column it always was. The list column is [LIST] wide, or 40 % of the window when that is less.
 */
object TwoPaneLayout {
    const val WIDE_DP = 600
    const val LIST_DP = 360
    val WIDE = WIDE_DP.dp
    val LIST = LIST_DP.dp

    /** The window is wide enough for the list and the open thing side by side. */
    fun isWide(width: Dp): Boolean = width >= WIDE

    /** The list column's width: [LIST], or 40 % of [width] when that is less. */
    fun listWidth(width: Dp): Dp = minOf(LIST, width * 0.4f)

    /** A pushed route that sits beside the list instead of covering it: an agent, its terminal, a space, a tab map. */
    fun isPane(route: String?): Boolean =
        route != null && (route.startsWith("agent:") || route.startsWith("terminal:") || route.startsWith("space:") || route.startsWith("tabmap:"))

    /** TwoPane when the window is wide, the tab has a list (Spaces or Agents) and nothing full-screen is pushed; otherwise the stack. */
    fun mode(width: Dp, listTab: Boolean, route: String?): Boolean = isWide(width) && listTab && (route == null || isPane(route))

    /**
     * Whether [route] covers the window. On a wide window an agent, terminal or space never does: on the Machines or Settings tab
     * it waits, hidden, until a list tab shows it again beside the list, so the bottom bar stays.
     */
    fun covers(width: Dp, route: String?): Boolean = route != null && !(isWide(width) && isPane(route))
}

/** The wide layout: the list at [leftWidth] on the left, a 1 dp divider in the hairline, and [right] filling the rest. */
@Composable
fun TwoPane(leftWidth: Dp, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxHeight().width(leftWidth)) { left() }
        Box(Modifier.fillMaxHeight().width(1.dp).background(Hairline))
        Box(Modifier.fillMaxHeight().weight(1f)) { right() }
    }
}

/** The quiet right pane while nothing is open: one line, nothing else. */
@Composable
fun PickAgentPane() {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text("Pick an agent", color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp)
    }
}