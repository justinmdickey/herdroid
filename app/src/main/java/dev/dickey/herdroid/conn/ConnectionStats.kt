package dev.dickey.herdroid.conn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the connection to one machine has been doing since the app started: for Settings > Diagnostics. */
data class MachineStats(
    /** SSH logins the app opened to this machine (the link itself, terminals, scans, probes, uploads). */
    val sessionsOpened: Int = 0,
    /** The same count by cause ("link", "terminal", "scan", ...), so a burst of logins can be traced to what asked for them. */
    val openedBy: Map<String, Int> = emptyMap(),
    /** Times the link came up (the first connection counts). */
    val connects: Int = 0,
    /** Times a link that was up (or being made) ended and a new attempt was scheduled. */
    val drops: Int = 0,
    val lastError: String = "",
    /** Epoch ms of the last drop; null if none. */
    val lastDropMs: Long? = null,
)

/** Counts per machine, safe from any thread. Never holds secrets: only counts and the last error text. */
class ConnectionStats(private val clock: () -> Long = System::currentTimeMillis) {
    private val _all = MutableStateFlow<Map<String, MachineStats>>(emptyMap())
    val all: StateFlow<Map<String, MachineStats>> = _all.asStateFlow()

    private fun edit(id: String, f: (MachineStats) -> MachineStats) = _all.update { it + (id to f(it[id] ?: MachineStats())) }

    fun sessionOpened(id: String, reason: String = "other") = edit(id) { it.copy(sessionsOpened = it.sessionsOpened + 1, openedBy = it.openedBy + (reason to (it.openedBy[reason] ?: 0) + 1)) }
    fun connected(id: String) = edit(id) { it.copy(connects = it.connects + 1) }
    fun dropped(id: String, error: String) = edit(id) { it.copy(drops = it.drops + 1, lastError = error.take(200), lastDropMs = clock()) }
    fun forget(id: String) = _all.update { it - id }
}
