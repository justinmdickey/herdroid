package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.approval.Approval
import dev.dickey.herdroid.backend.approval.Approvals
import kotlinx.coroutines.flow.Flow

/** Puts what an agent asks for into its alert. */
object ApprovalAlerts {
    /** [row] with its message saying what it asks, where that is known better than the program's own message. */
    fun name(row: AgentRow, asks: Approval?): AgentRow =
        if (asks == null || row.agent.state != AgentState.Blocked || asks.title == Approvals.UNKNOWN) row else row.copy(agent = row.agent.copy(message = asks.title))

    fun nameAll(rows: List<AgentRow>, asks: Map<AgentRef, Approval>): List<AgentRow> = rows.map { name(it, asks[it.ref]) }

    /** Calls [update] for every agent whose summary is new or changed. */
    suspend fun follow(asks: Flow<Map<AgentRef, Approval>>, rows: () -> List<AgentRow>, token: (AgentRef) -> BlockToken?, update: (AgentRow, BlockToken) -> Unit) {
        var last = emptyMap<AgentRef, Approval>()
        asks.collect { now ->
            for ((ref, a) in now) if (last[ref]?.copy(screen = "") != a.copy(screen = "")) {
                val row = rows().firstOrNull { it.ref == ref && it.agent.state == AgentState.Blocked } ?: continue
                update(row, token(ref) ?: continue)
            }
            last = now
        }
    }
}
