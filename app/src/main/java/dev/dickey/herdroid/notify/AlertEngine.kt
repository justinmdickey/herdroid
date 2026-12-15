package dev.dickey.herdroid.notify

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Where alerts end up. The app's is the notification manager; tests use a list. */
interface AlertSink {
    fun blocked(row: AgentRow, token: BlockToken)
    fun finished(row: AgentRow)
    fun cleared(ref: AgentRef)
    fun clearAll()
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
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            alertsOn.collectLatest { on ->
                if (!on) { tracker.reset(); sink.clearAll(); return@collectLatest }
                combine(rows, alertOnDone) { r, d -> r to d }.collect { (r, d) ->
                    for (e in tracker.observe(r, d)) when (e) {
                        is AlertEvent.Blocked -> sink.blocked(e.row, e.token)
                        is AlertEvent.Finished -> sink.finished(e.row)
                        is AlertEvent.Cleared -> sink.cleared(e.ref)
                    }
                }
            }
        }
    }
}
