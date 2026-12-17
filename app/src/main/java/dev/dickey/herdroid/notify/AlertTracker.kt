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
 * `sinceMs` stamps and the list instances are all new. The session that is open on screen ([OpenSession]) makes no alerts; what it
 * showed counts as seen, so it makes none after you leave either. A quiet agent ([Quiet]) makes none; when that ends while it still
 * waits on a prompt nobody looked at, the alert comes then. What it finished meanwhile is old news. Not thread-safe by itself; every method locks.
 */
class AlertTracker {
    private data class Last(val state: AgentState, val turn: Long, val promptKey: String)

    private val last = HashMap<AgentRef, Last>()
    private val episode = HashMap<AgentRef, Int>()
    private val tokens = HashMap<AgentRef, BlockToken>()
    private val seenOpen = HashSet<AgentRef>()
    private val wasQuiet = HashSet<AgentRef>()
    /** Waits on a prompt whose alert was held back, or taken down, because the agent is quiet. */
    private val held = HashSet<AgentRef>()
    private var lastOpen: AgentRef? = null

    @Synchronized
    fun observe(rows: List<AgentRow>, alertOnDone: Boolean = false, open: AgentRef? = null, quiet: (AgentRef) -> Boolean = { false }): List<AlertEvent> {
        val out = ArrayList<AlertEvent>()
        // Opening a session takes down whatever alert it has.
        if (open != lastOpen) { lastOpen = open; if (open != null) out += AlertEvent.Cleared(open) }
        val seen = HashSet<AgentRef>()
        for (row in rows) {
            val a = row.agent
            val ref = a.ref
            seen += ref
            val prev = last[ref]
            val hush = quiet(ref)
            // Muted just now: take down what it has up.
            if (!hush) wasQuiet -= ref else if (wasQuiet.add(ref) && (a.state == AgentState.Blocked || a.state == AgentState.Done)) out += AlertEvent.Cleared(ref)
            when {
                // Entering Blocked, or still Blocked but on a different prompt (the gap between two prompts may never be observed).
                a.state == AgentState.Blocked -> if (prev?.state != AgentState.Blocked || prev.promptKey != a.promptKey) {
                    val n = (episode[ref] ?: 0) + 1
                    episode[ref] = n
                    val t = BlockToken(a.turn, n, a.promptKey.hashCode())
                    tokens[ref] = t
                    seenOpen -= ref; held -= ref
                    if (hush) held += ref else if (ref != open) out += AlertEvent.Blocked(row, t)
                } else if (hush) held += ref
                else if (held.remove(ref) && ref != open && ref !in seenOpen) tokens[ref]?.let { out += AlertEvent.Blocked(row, it) }
                else -> {
                    seenOpen -= ref; held -= ref
                    if (prev?.state == AgentState.Blocked) { tokens.remove(ref); out += AlertEvent.Cleared(ref) }
                    // A "done" alert goes away once the agent is read on another client (or moves on).
                    else if (alertOnDone && prev?.state == AgentState.Done && a.state != AgentState.Done) out += AlertEvent.Cleared(ref)
                    // First sight of a Done agent is not news; Done after something else is.
                    if (alertOnDone && a.state == AgentState.Done && prev != null && prev.state != AgentState.Done && ref != open && !hush) out += AlertEvent.Finished(row)
                }
            }
            if (ref == open && a.state == AgentState.Blocked) seenOpen += ref
            last[ref] = Last(a.state, a.turn, a.promptKey)
        }
        for (ref in last.keys.toList()) if (ref !in seen) {
            if (last[ref]?.state == AgentState.Blocked) out += AlertEvent.Cleared(ref)
            last.remove(ref); tokens.remove(ref); episode.remove(ref); seenOpen.remove(ref); held.remove(ref); wasQuiet.remove(ref)
        }
        return out
    }

    /** The current episode of [ref], or null when it is not blocked as far as this tracker has seen. */
    @Synchronized
    fun token(ref: AgentRef): BlockToken? = tokens[ref]

    /** Forget everything, e.g. when alerts are switched off. The next [observe] treats every blocked agent as new. */
    @Synchronized
    fun reset() { last.clear(); episode.clear(); tokens.clear(); seenOpen.clear(); held.clear(); wasQuiet.clear(); lastOpen = null }

    /** Whether [ref] waits on a prompt that was on screen already: it has no alert, so the summary leaves it out. */
    @Synchronized
    fun wasSeen(ref: AgentRef): Boolean = ref in seenOpen
}
