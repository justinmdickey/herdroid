package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.AgentState

/**
 * Identifies one "needs you" episode of one agent: the turn it happened in and a counter that goes up every time the agent
 * *enters* Blocked. A second prompt in the same turn is a new episode (new alert); the same prompt seen again after a
 * reconnect is not. A notification action carries this token and is only honoured while it is still the current one.
 */
data class BlockToken(val turn: Long, val episode: Int, val prompt: Int = 0)

sealed interface AlertEvent {
    /** [row] just became blocked (or was found blocked the first time we looked). */
    data class Blocked(val row: AgentRow, val token: BlockToken) : AlertEvent

    /** [row] finished its turn. Only produced when asked for. */
    data class Finished(val row: AgentRow) : AlertEvent

    /** The agent no longer needs you (answered, state changed, or it is gone): take its notification down. */
    data class Cleared(val ref: AgentRef) : AlertEvent
}

/**
 * Turns successive snapshots of the inbox into alerts. It compares each snapshot with the last one it saw, so only a
 * transition produces an alert: a reconnect (same agents, same states) produces none, even though the backend object, the
 * `sinceMs` stamps and the list instances are all new. Not thread-safe by itself; every method locks.
 */
class AlertTracker {
    private data class Last(val state: AgentState, val turn: Long, val promptKey: String)

    private val last = HashMap<AgentRef, Last>()
    private val episode = HashMap<AgentRef, Int>()
    private val tokens = HashMap<AgentRef, BlockToken>()

    @Synchronized
    fun observe(rows: List<AgentRow>, alertOnDone: Boolean = false): List<AlertEvent> {
        val out = ArrayList<AlertEvent>()
        val seen = HashSet<AgentRef>()
        for (row in rows) {
            val a = row.agent
            val ref = a.ref
            seen += ref
            val prev = last[ref]
            when {
                // Entering Blocked, or still Blocked but on a different prompt (the gap between two prompts may never be observed).
                a.state == AgentState.Blocked -> if (prev?.state != AgentState.Blocked || prev.promptKey != a.promptKey) {
                    val n = (episode[ref] ?: 0) + 1
                    episode[ref] = n
                    val t = BlockToken(a.turn, n, a.promptKey.hashCode())
                    tokens[ref] = t
                    out += AlertEvent.Blocked(row, t)
                }
                else -> {
                    if (prev?.state == AgentState.Blocked) { tokens.remove(ref); out += AlertEvent.Cleared(ref) }
                    // A "done" alert goes away once the agent is read on another client (or moves on).
                    else if (alertOnDone && prev?.state == AgentState.Done && a.state != AgentState.Done) out += AlertEvent.Cleared(ref)
                    // First sight of a Done agent is not news; Done after something else is.
                    if (alertOnDone && a.state == AgentState.Done && prev != null && prev.state != AgentState.Done) out += AlertEvent.Finished(row)
                }
            }
            last[ref] = Last(a.state, a.turn, a.promptKey)
        }
        for (ref in last.keys.toList()) if (ref !in seen) {
            if (last[ref]?.state == AgentState.Blocked) out += AlertEvent.Cleared(ref)
            last.remove(ref); tokens.remove(ref); episode.remove(ref)
        }
        return out
    }

    /** The current episode of [ref], or null when it is not blocked as far as this tracker has seen. */
    @Synchronized
    fun token(ref: AgentRef): BlockToken? = tokens[ref]

    /** Forget everything, e.g. when alerts are switched off. The next [observe] treats every blocked agent as new. */
    @Synchronized
    fun reset() { last.clear(); episode.clear(); tokens.clear() }
}
