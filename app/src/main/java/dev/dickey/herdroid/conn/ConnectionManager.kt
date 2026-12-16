package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.data.Machine
import dev.dickey.herdroid.data.MachineStore
import dev.dickey.herdroid.ssh.AuthFailed
import dev.dickey.herdroid.ssh.HostKeyChanged
import dev.dickey.herdroid.ssh.HostKeyUnknown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted

enum class LinkState { Connecting, Connected, Reconnecting, NeedsTrust, KeyChanged, AuthFailed, Failed }

/** What the UI shows for one machine. [agents] keeps the last list while reconnecting, so the inbox never blanks on a blip. */
data class MachineStatus(
    val state: LinkState = LinkState.Connecting,
    val detail: String = "",
    val latencyMs: Long? = null,
    val version: String = "",
    /** The command to fix "stops at logout" (herdr-core only); null when nothing is wrong or unknown. */
    val logoutFix: String? = null,
    /** Which Herdr the machine turned out to run (detected or chosen); null until first connected. */
    val kind: BackendKind? = null,
    val agents: List<Agent> = emptyList(),
    /** For [LinkState.NeedsTrust] and [LinkState.KeyChanged]: what the host showed. */
    val fingerprint: String = "",
    val offeredHostKey: String = "",
)

/**
 * Owns one connection loop per saved machine: connect, run, and on a drop reconnect with backoff. It lives for the process
 * ([scope] is the app scope today); a foreground service can own the same object later without changing a screen.
 */
class ConnectionManager(
    private val scope: CoroutineScope,
    private val store: MachineStore,
    private val factory: BackendFactory,
    private val backoffMs: List<Long> = listOf(1_000, 2_000, 5_000, 10_000, 30_000),
) {
    private val _status = MutableStateFlow<Map<String, MachineStatus>>(emptyMap())
    val status: StateFlow<Map<String, MachineStatus>> = _status.asStateFlow()

    val machines: StateFlow<List<Machine>> = store.machines.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _hidden = MutableStateFlow<Set<AgentRef>>(emptySet())
    private val hidden: StateFlow<Set<AgentRef>> = _hidden.asStateFlow()

    /** Every agent on every machine, tagged with the machine name. Unsorted: [dev.dickey.herdroid.backend.AgentSort] orders it. */
    val rows: StateFlow<List<AgentRow>> = combine(machines, status, hidden) { ms, st, gone ->
        ms.flatMap { m -> st[m.id]?.agents.orEmpty().map { AgentRow(it, m.name) } }.filter { it.ref !in gone }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Takes a row off the list at once, before the server has said it is gone (End was confirmed). Undo with [restoreRow] if it refuses. */
    fun hideRow(ref: AgentRef) { _hidden.update { it + ref } }

    /** Brings back a row [hideRow] took off. */
    fun restoreRow(ref: AgentRef) { _hidden.update { it - ref } }

    /** True while [ref] is hidden by [hideRow]. */
    fun isHidden(ref: AgentRef) = ref in _hidden.value

    init {
        // A hidden row the server has since dropped needs no hiding any more; once its machine is connected and no longer lists it, forget it.
        scope.launch {
            combine(machines, status) { ms, st -> ms.filter { st[it.id]?.state == LinkState.Connected }.flatMap { m -> st[m.id]?.agents.orEmpty().map { AgentRef(m.id, it.id) } }.toSet() to ms.filter { st[it.id]?.state == LinkState.Connected }.map { it.id }.toSet() }
                .collect { (present, connected) -> _hidden.update { h -> h.filter { it in present || it.machineId !in connected }.toSet() } }
        }
    }

    private val jobs = HashMap<String, Pair<Machine, Job>>()
    private val live = HashMap<String, HerdrBackend>()
    private var watcher: Job? = null

    fun start() {
        if (watcher != null) return
        watcher = scope.launch {
            store.machines.collectLatest { list -> sync(list) }
        }
    }

    fun stop() {
        watcher?.cancel(); watcher = null
        jobs.values.forEach { it.second.cancel() }; jobs.clear()
    }

    @Synchronized
    private fun sync(list: List<Machine>) {
        val ids = list.map { it.id }.toSet()
        for ((id, entry) in jobs.toMap()) if (id !in ids) { entry.second.cancel(); jobs.remove(id); live.remove(id); _status.update { it - id } }
        for (m in list) {
            val old = jobs[m.id]
            if (old != null && old.first == m) continue
            old?.second?.cancel()
            jobs[m.id] = m to scope.launch { loop(m) }
        }
    }

    /** Try again now, e.g. after the user trusted a host or fixed a password. */
    fun reconnect(id: String) {
        val m = machines.value.firstOrNull { it.id == id } ?: return
        synchronized(this) {
            jobs[id]?.second?.cancel()
            jobs[id] = m to scope.launch { loop(m) }
        }
    }

    /**
     * Tries again for every machine whose sign-in was refused: the user may just have installed this phone's key on it. The app calls
     * this when it comes back to the front, once per return, so a wrong key is never hammered (a host with fail2ban would ban the phone).
     */
    fun retryAuthFailed() {
        status.value.filterValues { it.state == LinkState.AuthFailed }.keys.forEach { reconnect(it) }
    }

    private fun set(id: String, f: (MachineStatus) -> MachineStatus) = _status.update { it + (id to f(it[id] ?: MachineStatus())) }

    private suspend fun loop(m: Machine) {
        var attempt = 0
        while (true) {
            set(m.id) { it.copy(state = if (it.agents.isEmpty() && attempt == 0) LinkState.Connecting else LinkState.Reconnecting, detail = "") }
            var backend: HerdrBackend? = null
            try {
                val b = factory.create(m)
                backend = b
                val feeder = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    // An empty list before the first snapshot means "not known yet": keep the last agents rather than blank the inbox.
                    launch(start = CoroutineStart.UNDISPATCHED) { b.agents.collect { a -> if (b.ready.value) set(m.id) { it.copy(agents = a) } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.ready.collect { r -> if (r) { val a = b.agents.value; set(m.id) { it.copy(agents = a) } } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.latencyMs.collect { l -> set(m.id) { it.copy(latencyMs = l) } } }
                    // Actions (notification buttons, screens) may only use the backend once it holds a snapshot: before that its rows are stale.
                    launch(start = CoroutineStart.UNDISPATCHED) { combine(b.serverInfo, b.ready) { i, r -> i != null && r }.collect { ok -> if (ok) synchronized(live) { live[m.id] = b } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.serverInfo.collect { i -> if (i != null) { attempt = 0; set(m.id) { it.copy(state = LinkState.Connected, version = i.version, logoutFix = i.logoutFix, kind = b.kind, detail = "") } } } }
                }
                try { b.run() } finally { feeder.cancel() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostKeyUnknown) {
                set(m.id) { it.copy(state = LinkState.NeedsTrust, fingerprint = e.fingerprint, offeredHostKey = e.hostKey, detail = "") }; return
            } catch (e: HostKeyChanged) {
                set(m.id) { it.copy(state = LinkState.KeyChanged, fingerprint = e.fingerprint, offeredHostKey = e.hostKey, detail = "") }; return
            } catch (e: AuthFailed) {
                set(m.id) { it.copy(state = LinkState.AuthFailed, detail = e.message.orEmpty()) }; return
            } catch (e: Unsupported) {
                set(m.id) { it.copy(state = LinkState.Failed, detail = e.message.orEmpty()) }; return
            } catch (e: Exception) {
                set(m.id) { it.copy(state = LinkState.Reconnecting, detail = (e as? LinkLost)?.message ?: (e as? RpcFailure)?.message ?: e.message.orEmpty(), latencyMs = null) }
            } finally {
                synchronized(live) { if (live[m.id] === backend) live.remove(m.id) }
                runCatching { backend?.close() }
            }
            delay(backoffMs[minOf(attempt, backoffMs.lastIndex)])
            attempt++
        }
    }

    /** The live backend for [machineId], or null while it is not connected. */
    fun backend(machineId: String): HerdrBackend? = synchronized(live) { live[machineId] }

    /**
     * The live backend for [machineId], waiting up to [timeoutMs] for it. A machine shows as Connected a moment before its backend takes
     * the first snapshot, so a screen that asked once and got null (the new-session probe) waited forever; this closes that gap.
     */
    suspend fun awaitBackend(machineId: String, timeoutMs: Long = 20_000): HerdrBackend? {
        var waited = 0L
        while (true) {
            backend(machineId)?.let { return it }
            if (waited >= timeoutMs) return null
            delay(100); waited += 100
        }
    }

    fun machineName(machineId: String): String = machines.value.firstOrNull { it.id == machineId }?.name.orEmpty()
}
