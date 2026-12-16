package dev.dickey.herdroid.widget

import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.BlockedKind
import dev.dickey.herdroid.ui.Format
import kotlinx.serialization.Serializable

/** One agent that needs you, as the home-screen widget draws it. [ref] is the encoded agent ref the tap opens. */
@Serializable
data class WidgetItem(val ref: String, val name: String, val machine: String, val line: String, val error: Boolean = false)

/** Everything the widget shows: the agents that need you (most urgent first, at most [MAX_ITEMS]) and the counts. */
@Serializable
data class WidgetState(
    val needs: Int = 0,
    val working: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val items: List<WidgetItem> = emptyList(),
    /** False until the app has read its machines at least once, so a cold widget says "Open Herdroid", not "All clear". */
    val known: Boolean = false,
) {
    companion object {
        const val MAX_ITEMS = 4
        val EMPTY = WidgetState()
    }
}

/** Builds the widget's state from the list rows (demo machines already left out). Blocked agents first, oldest wait first, then failures. */
fun widgetState(rows: List<AgentRow>): WidgetState {
    val live = rows.filter { it.agent.live }
    val blocked = live.filter { it.agent.state == AgentState.Blocked }.sortedBy { it.agent.sinceMs ?: Long.MAX_VALUE }
    val failed = live.filter { it.agent.state == AgentState.Error }
    fun item(r: AgentRow, error: Boolean): WidgetItem {
        val a = r.agent
        val text = when {
            error -> a.message.ifBlank { a.task }
            a.kind == BlockedKind.Permission -> a.task.ifBlank { a.message }
            else -> a.message.ifBlank { a.task }
        }
        return WidgetItem(r.ref.encode(), Format.displayName(a), r.machineName, Format.taskLine(text).trim().replace(Regex("\\s+"), " ").take(120), error)
    }
    return WidgetState(
        needs = blocked.size,
        working = live.count { it.agent.state == AgentState.Working },
        done = live.count { it.agent.state == AgentState.Done },
        failed = failed.size,
        items = (blocked.map { item(it, false) } + failed.map { item(it, true) }).take(WidgetState.MAX_ITEMS),
        known = true,
    )
}

/** "3 need you", "1 needs you", "All clear". */
fun needsText(s: WidgetState): String = when {
    s.needs == 1 -> "1 needs you"
    s.needs > 1 -> "${s.needs} need you"
    s.failed > 0 -> if (s.failed == 1) "1 failed" else "${s.failed} failed"
    else -> "All clear"
}

/** "1 working · 2 done", empty when both are 0. */
fun countsText(s: WidgetState): String = listOfNotNull(
    s.working.takeIf { it > 0 }?.let { "$it working" },
    s.done.takeIf { it > 0 }?.let { "$it done" },
    s.failed.takeIf { it > 0 && s.needs > 0 }?.let { "$it failed" },
).joinToString(" · ")
