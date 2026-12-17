package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Where alerts end up. The app's is the notification manager; tests use a list. */
interface AlertSink {
    fun blocked(row: AgentRow, token: BlockToken)
    fun finished(row: AgentRow)
    fun cleared(ref: AgentRef)
    fun clearAll()

    /** The grouped summary of everyone who needs you (null = nobody: take it down). Called only when its words change. */
    fun rollUp(summary: RollUp?) {}
}

/**
 * Watches the inbox and feeds [sink]. Lives as long as the process (the foreground service keeps the process, and the
 * connections, alive); gated by the Settings switches. Switching alerts off takes every alert down and forgets state.
 */
class AlertEngine(
    private val scope: CoroutineScope,
    private val rows: Flow<List<AgentRow>>,
    private val alertsOn: Flow<Boolean>,
    private val alertOnDone: Flow<Boolean>,
    private val sink: AlertSink,
    val tracker: AlertTracker = AlertTracker(),
    /** The session on screen, which stays quiet (see [OpenSession]). */
    private val open: Flow<AgentRef?> = flowOf(null),
    /** The agents and machines that make no alerts. The first value is waited for: nothing sounds before the mutes are known. */
    private val quiet: Flow<Quiet> = flowOf(Quiet.NONE),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Now(val rows: List<AgentRow>, val done: Boolean, val open: AgentRef?, val quiet: Quiet)

    private var job: Job? = null
    private var lastRollUp: String? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            alertsOn.collectLatest { on ->
                if (!on) { tracker.reset(); lastRollUp = null; sink.clearAll(); return@collectLatest }
                combine(rows, alertOnDone, open, quiet, ::Now).collect { n ->
                    val at = clock()
                    val hush = { ref: AgentRef -> n.quiet.has(ref, at) }
                    for (e in tracker.observe(n.rows, n.done, n.open, hush)) when (e) {
                        is AlertEvent.Blocked -> sink.blocked(e.row, e.token)
                        is AlertEvent.Finished -> sink.finished(e.row)
                        is AlertEvent.Cleared -> sink.cleared(e.ref)
                    }
                    val summary = RollUp.of(n.rows.filter { it.ref != n.open && !tracker.wasSeen(it.ref) && !hush(it.ref) })
                    if (summary?.key != lastRollUp) { lastRollUp = summary?.key; sink.rollUp(summary) }
                }
            }
        }
    }
}
