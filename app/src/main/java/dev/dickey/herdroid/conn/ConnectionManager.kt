package dev.dickey.herdroid.conn

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.AgentState
import dev.dickey.herdroid.backend.ErrorLine
import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.BackendFactory
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.CoreMachine
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.InferredStatus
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** The machine's spaces (herdr-core's `herdr-app` document); null where it keeps none or they cannot be read. Kept while reconnecting. */
    val layout: dev.dickey.herdroid.backend.SpaceLayout? = null,

    /** The machines this machine's core has added itself (`machine.list`); empty unless a herdr-core knows any. */
    val knownMachines: List<CoreMachine> = emptyList(),
    /** True once the current connection's first snapshot has replaced [agents]; false from the moment a (re)connect starts. Until then a missing agent is not known to be gone. */
    val synced: Boolean = false,
    /** Id prefixes of servers behind the connection that gave no list yet ([HerdrBackend.pending]), as of [agents]: their missing agents are not known to be gone. */
    val pending: Set<String> = emptySet(),
    /** For [LinkState.NeedsTrust] and [LinkState.KeyChanged]: what the host showed. */
    val fingerprint: String = "",
    val offeredHostKey: String = "",
    /** A restart of the machine's core is under way: the card says "Restarting" and the drop it causes counts as no failure. */
    val restarting: Boolean = false,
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
    /** Random extra wait as a fraction of the backoff (0.3 = up to 30% longer), so several phones or machines never retry in step. */
    private val jitter: Double = 0.0,
    /** A link must stay up this long before the backoff starts over; a link that drops at once keeps counting up. */
    private val stableMs: Long = 30_000,
    /**
     * A refused sign-in is tried again by itself after these waits, the last one for ever, so a host with fail2ban does not ban the phone.
     * That is 2, 5 and 10 minutes and a second: a return to the app at the two-minute mark goes first (see [retryAuthFailed]).
     */
    private val refusedMs: List<Long> = listOf(121_000, 301_000, 601_000),
    val stats: ConnectionStats = ConnectionStats(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** The app is on screen: screens of agents that report no status are read more often (see [StatusReader]). */
    foreground: StateFlow<Boolean> = MutableStateFlow(true),
    /** The session on screen: its status is read more often still. */
    open: StateFlow<AgentRef?> = MutableStateFlow(null),
    readTiming: ReadTiming = ReadTiming(),
    uptime: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val _status = MutableStateFlow<Map<String, MachineStatus>>(emptyMap())
    val status: StateFlow<Map<String, MachineStatus>> = _status.asStateFlow()

    val machines: StateFlow<List<Machine>> = store.machines.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _hidden = MutableStateFlow<Set<AgentRef>>(emptySet())
    private val hidden: StateFlow<Set<AgentRef>> = _hidden.asStateFlow()

    /** The last error line read off the screen of each agent in Error that has no message of its own (see [ErrorLine]). Read once per failure. */
    private val errorLines = MutableStateFlow<Map<AgentRef, String>>(emptyMap())
    private val errorKeys = HashMap<AgentRef, Long?>()

    /** The rows as the servers report them, statuses we work out ourselves left out. */
    private val reported: StateFlow<List<AgentRow>> = combine(machines, status, hidden, errorLines) { ms, st, gone, errs ->
        ErrorLine.overlay(ms.flatMap { m ->
            val s = st[m.id]
            val places = dev.dickey.herdroid.backend.Spaces.places(s?.layout, s?.agents.orEmpty())
            s?.agents.orEmpty().map { AgentRow(it, m.name, places[it.id]) }
        }.filter { it.ref !in gone }, errs)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val reader = StatusReader(scope, reported, ::backend, foreground, open, readTiming, uptime)

    /**
     * Every agent on every machine, tagged with the machine name, with a status worked out by [StatusReader] where the server reports none.
     * The one list every screen, alert and widget follows. Unsorted: [dev.dickey.herdroid.backend.AgentSort] orders it.
     */
    val rows: StateFlow<List<AgentRow>> = combine(reported, reader.readings, InferredStatus::overlay).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** [ref]'s prompt was answered from this phone (see [StatusReader.answered]). */
    fun answered(ref: AgentRef) = reader.answered(ref)

    /** Each machine's spaces by machine id (absent or null where it has none). */
    val layouts: StateFlow<Map<String, dev.dickey.herdroid.backend.SpaceLayout?>> =
        status.map { st -> st.mapValues { it.value.layout } }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Takes a row off the list at once, before the server has said it is gone (End was confirmed). Undo with [restoreRow] if it refuses. */
    fun hideRow(ref: AgentRef) { _hidden.update { it + ref } }

    /** Brings back a row [hideRow] took off. */
    fun restoreRow(ref: AgentRef) { _hidden.update { it - ref } }

    /** True while [ref] is hidden by [hideRow]. */
    fun isHidden(ref: AgentRef) = ref in _hidden.value

    init {
        // An agent that failed without saying why: read its screen once for the last error line. Costs one read per failure, none while all is well.
        scope.launch {
            status.collectLatest { st ->
                val failing = st.values.flatMap { it.agents }.filter { it.live && it.state == AgentState.Error && it.message.isBlank() }
                val refs = failing.map { it.ref }.toSet()
                errorKeys.keys.retainAll(refs)
                errorLines.update { m -> m.filterKeys { it in refs } }
                while (true) {
                    var waiting = false
                    for (a in failing) {
                        if (errorKeys.containsKey(a.ref) && errorKeys[a.ref] == a.sinceMs) continue
                        val b = backend(a.machineId)
                        if (b == null) { waiting = true; continue }   // connected but not ready yet: look again shortly
                        errorKeys[a.ref] = a.sinceMs
                        val line = runCatching { ErrorLine.of(b.readScreen(a.id).text) }.getOrDefault("")
                        errorLines.update { it + (a.ref to line) }
                    }
                    if (!waiting) break
                    delay(1_500)
                }
            }
        }
        // A hidden row the server has since dropped needs no hiding any more; once its machine is connected and no longer lists it, forget it.
        scope.launch {
            combine(machines, status) { ms, st -> ms.filter { st[it.id]?.state == LinkState.Connected }.flatMap { m -> st[m.id]?.agents.orEmpty().map { AgentRef(m.id, it.id) } }.toSet() to ms.filter { st[it.id]?.state == LinkState.Connected }.map { it.id }.toSet() }
                .collect { (present, connected) -> _hidden.update { h -> h.filter { it in present || it.machineId !in connected }.toSet() } }
        }
    }

    private val jobs = HashMap<String, Pair<Machine, Job>>()
    private val live = HashMap<String, HerdrBackend>()
    private val kicks = HashMap<String, kotlinx.coroutines.channels.Channel<Unit>>()

    /**
     * One restart of a machine's core, from the tap until a new core answers (or [restartGiveUpMs] pass). [armed] is set once the
     * restart call was sent: a drop from then on is the one the restart causes, so it counts no failure, shows no error and
     * reconnects at once ([consumed]); a drop before it was sent is ordinary. [finished] keeps [onDone] to a single call.
     */
    private class RestartWatch(val startedAt: Long) {
        @Volatile var oldPid: Long? = null
        @Volatile var armed = false
        @Volatile var consumed = false
        @Volatile var finished = false
    }
    private val restarts = java.util.concurrent.ConcurrentHashMap<String, RestartWatch>()

    /**
     * Restarts the core of machine [id] (`server.restart`; a core that does not answer gets the command-line fallback, over the
     * connection or, when there is no live backend, over a login of its own). Runs in [scope], so it survives the screen that
     * asked. [onDone] gets null when a new core answers, or the one line to show. A second tap while one runs does nothing.
     */
    fun restartCore(machineId: String, onDone: (String?) -> Unit) {
        val watch = RestartWatch(clock())
        if (restarts.putIfAbsent(machineId, watch) != null) return
        set(machineId) { it.copy(restarting = true) }
        scope.launch { runRestart(machineId, watch, onDone) }
    }

    private suspend fun runRestart(machineId: String, watch: RestartWatch, onDone: (String?) -> Unit) {
        suspend fun done(message: String?) {
            if (watch.finished) return
            watch.finished = true
            restarts.remove(machineId)
            // The machine may be gone by now: only a machine that is still there gets its status touched.
            _status.update { st -> st[machineId]?.let { st + (machineId to it.copy(restarting = false)) } ?: st }
            onDone(message)
        }
        try {
            val b = awaitBackend(machineId, 5_000)
            if (b == null) {
                // No live backend (the machine shows Reconnecting): the fallback runs over a login of its own.
                val m = machines.value.firstOrNull { it.id == machineId }
                val out = m?.let { runCatching { factory.restartShell(it) }.getOrNull() }
                if (out == null) { done("The machine does not answer"); return }
                when (val r = dev.dickey.herdroid.ssh.coreRestartOf(out)) {
                    is dev.dickey.herdroid.backend.CoreRestart.Refused -> done(r.message)
                    else -> kickChannel(machineId).trySend(Unit)   // the new core comes up on the next try, at once
                }
            } else {
                watch.oldPid = runCatching { b.coreIdentity(restartCallMs) }.getOrNull()?.pid
                watch.armed = true   // from here the drop is the restart's, and only it is free
                val answer = try { b.restartCore(restartCallMs) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    dev.dickey.herdroid.backend.CoreRestart.Refused(e.message ?: "The core refused the restart.")
                }
                if (answer is dev.dickey.herdroid.backend.CoreRestart.Refused) { done(answer.message); return }
            }
            // The answer can get lost with the core going away, so success is the fact: a core that answers again and is a new one.
            // A new pid proves it; when the old pid could not be read, a core whose uptime is younger than the wait does.
            while (clock() - watch.startedAt < restartGiveUpMs) {
                delay(restartPollMs)
                val id = backend(machineId)?.let { runCatching { it.coreIdentity(restartPollMs * 2) }.getOrNull() } ?: continue
                val elapsed = clock() - watch.startedAt
                val old = watch.oldPid
                val isNew = id.pid != null && (old?.let { id.pid != it } ?: (id.uptimeMs != null && id.uptimeMs < elapsed + uptimeSlackMs))
                if (isNew) { done(null); return }
            }
            done("The core did not come back")
        } catch (e: CancellationException) { throw e } catch (e: Exception) { done("The core did not come back") }
    }

    /**
     * How one machine's attempts have gone. It outlives the loop, so a [reconnect] (a probe that failed, a pull-to-refresh, a return to the
     * app) is one try more and not a fresh start: if that fails too, the wait goes on from where it was.
     */
    private class Health {
        /** What the machine signs in with; another address, user or key starts over. */
        @Volatile var key: String? = null
        /** Links that ended in a row without one that stayed up. */
        @Volatile var failures = 0
        /** Sign-ins shown as refused in a row. */
        @Volatile var refused = 0
        /** When the last attempt ended (failed). */
        @Volatile var endedAt: Long? = null
        /** When the link that runs now came up; null while there is none. */
        @Volatile var upAt: Long? = null
    }
    private val health = java.util.concurrent.ConcurrentHashMap<String, Health>()

    /** Forgets the failures of a link that stayed up for [stableMs]. */
    private fun settle(h: Health) {
        val up = h.upAt ?: return
        h.upAt = null
        if (clock() - up >= stableMs) h.failures = 0
    }

    private val lastAuthRetry = HashMap<String, Long>()

    /** A machine that has been up with the sign-in [key] (see [BackendFactory.signInKey]), and how often it was refused in a row since. */
    private class SignedIn(val key: String?) { @Volatile var refusals = 0 }
    /** Kept across [reconnect], so a sign-in the network dropped is not taken for a wrong key; forgotten once the machine is shown as refused. */
    private val signedIn = java.util.concurrent.ConcurrentHashMap<String, SignedIn>()
    private fun kickChannel(id: String) = synchronized(kicks) { kicks.getOrPut(id) { kotlinx.coroutines.channels.Channel(kotlinx.coroutines.channels.Channel.CONFLATED) } }

    /** A nudge the 10 s gap turned away, waiting to ask again once the gap ends (see [nudge]). One per machine. */
    private val nudges = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /** Drops the waiting nudge of [id], if any. A [reconnect], a [stop] or a removed machine leaves none behind to act on the next loop. */
    private fun dropNudge(id: String) = synchronized(nudges) { nudges.remove(id)?.cancel() }

    /** Drops a waiting nudge unless a newer one has taken its place. */
    private fun forgetNudge(id: String, self: Job?) = synchronized(nudges) { if (self != null && nudges[id] === self) nudges.remove(id) }

    /**
     * The network changed: every machine that is waiting out a backoff tries again now, instead of
     * sitting on a wait that was meant for a dead network. A machine whose last attempt failed less than 10 s ago asks again
     * once the gap ends, so a network that flaps cannot make the app open a login per second, and a nudge that came too soon
     * is not forgotten. Called from any thread; a nudge and the ask waiting in its place are one step.
     */
    fun nudge() {
        val now = clock()
        for (id in status.value.filterValues { it.state == LinkState.Reconnecting }.keys) synchronized(nudges) {
            if (now - (health[id]?.endedAt ?: 0L) >= NUDGE_GAP_MS) {
                kickChannel(id).trySend(Unit)
                dropNudge(id)   // this one is due now: the waiting ask is the same request, said again
                continue
            }
            // The last attempt is too fresh: ask again when the gap ends. A new nudge replaces the pending ask, so many
            // nudges inside the gap still mean one extra attempt, not many.
            nudges[id]?.cancel()
            nudges[id] = scope.launch {
                val self = currentCoroutineContext()[Job]
                // endedAt moves on when the loop retries by itself; the gap is measured from the newest failure.
                while (true) {
                    val due = (health[id]?.endedAt ?: 0L) + NUDGE_GAP_MS
                    if (clock() >= due) break
                    delay((due - clock()).coerceAtLeast(0))
                }
                forgetNudge(id, self)
                // The machine connected, was removed, or is in another state by now: there is nothing to ask for.
                if (status.value[id]?.state == LinkState.Reconnecting) kickChannel(id).trySend(Unit)
            }
        }
    }

    /**
     * The user came back to the app: every machine that is down gets one try now, however long its wait was. If that fails the wait goes on
     * from where it was. Two tries are never closer than [OPEN_GAP_MS], so going in and out of the app cannot hammer a machine.
     */
    suspend fun opened() {
        retryAuthFailed()
        for (id in status.value.filterValues { it.state == LinkState.Reconnecting }.keys) kickChannel(id).trySend(Unit)
        probeConnected()
    }

    /**
     * The app came to the front or the network changed: a link that looks connected may be dead (a phone asleep, a Wi-Fi swap). Each
     * connected machine gets one cheap round trip with [timeoutMs] to answer; only a machine that fails it reconnects. A link that
     * answers is never touched, so coming back to the app opens no login at all.
     */
    suspend fun probeConnected(timeoutMs: Long = 4_000) {
        val now = clock()
        if (now - lastProbe < PROBE_GAP_MS) return
        lastProbe = now
        val ids = status.value.filterValues { it.state == LinkState.Connected }.keys
        kotlinx.coroutines.coroutineScope {
            for (id in ids) launch {
                val b = backend(id) ?: return@launch
                if (!b.probe(timeoutMs)) {
                    stats.dropped(id, "no answer after returning to the app")
                    reconnect(id)
                }
            }
        }
    }
    @Volatile private var lastProbe = Long.MIN_VALUE / 2

    /**
     * Pull-to-refresh: the user asked, so try now. A machine that is down (waiting, failed, sign-in refused) starts a fresh attempt
     * at once; a connected one gets one quick round trip and reconnects only if it does not answer. A host key that needs a decision is left for the user.
     */
    suspend fun retryNow(timeoutMs: Long = 4_000) {
        val st = status.value
        for ((id, s) in st) if (s.state == LinkState.Reconnecting || s.state == LinkState.Failed || s.state == LinkState.AuthFailed) reconnect(id)
        kotlinx.coroutines.coroutineScope {
            for ((id, s) in st) if (s.state == LinkState.Connected) launch {
                val b = backend(id) ?: return@launch
                if (!b.probe(timeoutMs)) { stats.dropped(id, "no answer to a pull-to-refresh"); reconnect(id) }
            }
        }
    }
    private var watcher: Job? = null
    private var reading = false

    fun start() {
        if (watcher != null) return
        if (!reading) { reading = true; reader.start() }
        watcher = scope.launch {
            store.machines.collectLatest { list -> sync(list) }
        }
    }

    fun stop() {
        watcher?.cancel(); watcher = null
        jobs.values.forEach { it.second.cancel() }; jobs.clear()
        synchronized(nudges) { nudges.values.forEach { it.cancel() }; nudges.clear() }
    }

    @Synchronized
    private fun sync(list: List<Machine>) {
        val ids = list.map { it.id }.toSet()
        for ((id, entry) in jobs.toMap()) if (id !in ids) { entry.second.cancel(); jobs.remove(id); live.remove(id); signedIn.remove(id); health.remove(id); _status.update { it - id }; stats.forget(id); dropNudge(id); restarts.remove(id) }
        for (m in list) {
            val old = jobs[m.id]
            if (old != null && old.first == m) continue
            old?.second?.cancel()
            jobs[m.id] = m to scope.launch { loop(m) }
        }
    }

    /** Which Herdr servers answer on machine [id] right now (its own SSH connection); null when unknown. Throws when it cannot be reached. */
    suspend fun scanServers(id: String): ServerScan? = machines.value.firstOrNull { it.id == id }?.let { factory.scanServers(it) }

    /** Try again now, once, e.g. after the user trusted a host or fixed a password. The failures so far still count (see [Health]). */
    fun reconnect(id: String) {
        val m = machines.value.firstOrNull { it.id == id } ?: return
        synchronized(this) {
            jobs[id]?.second?.cancel()
            dropNudge(id)   // this try answers the nudge already; one must not add another later
            kickChannel(id).tryReceive()   // this is the try that was asked for
            jobs[id] = m to scope.launch { loop(m) }
        }
    }

    /**
     * Tries again for every machine whose sign-in was refused: the user may just have installed this phone's key on it. The app calls
     * this when it comes back to the front, once per return, so a wrong key is never hammered (a host with fail2ban would ban the phone).
     */
    fun retryAuthFailed() {
        val now = clock()
        // A refused sign-in is tried again at most every 2 minutes: a host with fail2ban would ban a phone that keeps knocking.
        status.value.filterValues { it.state == LinkState.AuthFailed }.keys.filter { id ->
            synchronized(lastAuthRetry) { (now - (lastAuthRetry[id] ?: Long.MIN_VALUE / 2) >= AUTH_RETRY_GAP_MS).also { if (it) lastAuthRetry[id] = now } }
        }.forEach { reconnect(it) }
    }

    private fun set(id: String, f: (MachineStatus) -> MachineStatus) = _status.update { it + (id to f(it[id] ?: MachineStatus())) }

    /** Shows [b]'s agents, and keeps the last known ones of a server behind it that has not answered yet ([HerdrBackend.pending]). */
    private fun takeAgents(id: String, b: HerdrBackend) = set(id) { s ->
        val pending = b.pending.value   // read before the agents: a prefix leaves it only once they are in the list
        val now = b.agents.value
        val kept = if (pending.isEmpty()) emptyList() else s.agents.filter { a -> pending.any { a.id.startsWith(it) } && now.none { it.id == a.id } }
        s.copy(agents = now + kept, synced = true, pending = pending)
    }

    /**
     * Runs [block]; a failure in a loop that was cancelled meanwhile counts as the cancellation. A link that is torn down often ends with
     * "connection closed", and the old loop would write that over the status of the loop that replaced it.
     */
    private suspend fun <T> unlessCancelled(block: suspend () -> T): T =
        try { block() } catch (e: Exception) { currentCoroutineContext().ensureActive(); throw e }

    private suspend fun loop(m: Machine) {
        val h = health.getOrPut(m.id) { Health() }
        val kick = kickChannel(m.id)
        var first = true
        var quiet = false   // a refused sign-in tried again by itself stays shown as refused until it works
        while (true) {
            var up = false
            var expected = false   // this attempt's drop was the core restart: it costs nothing and waits no backoff
            val fresh = first; first = false
            settle(h)   // the link of a loop this one replaced may have been a good one
            if (!quiet) set(m.id) { it.copy(state = if (it.agents.isEmpty() && fresh) LinkState.Connecting else LinkState.Reconnecting, detail = "", synced = false) }
            quiet = false
            var refused = false
            var backend: HerdrBackend? = null
            var key: String? = null
            try {
                key = unlessCancelled { factory.signInKey(m) }
                if (h.key != key) { h.key = key; h.failures = 0; h.refused = 0 }
                val b = unlessCancelled { factory.create(m) }
                backend = b
                val feeder = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    // An empty list before the first snapshot means "not known yet": keep the last agents rather than blank the inbox.
                    launch(start = CoroutineStart.UNDISPATCHED) { b.agents.collect { if (b.ready.value) takeAgents(m.id, b) } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.ready.collect { r -> if (r) takeAgents(m.id, b) } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.pending.collect { if (b.ready.value) takeAgents(m.id, b) } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.layout.collect { l -> if (l != null) set(m.id) { it.copy(layout = l) } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.latencyMs.collect { l -> set(m.id) { it.copy(latencyMs = l) } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.knownMachines.collect { l -> set(m.id) { it.copy(knownMachines = l) } } }
                    // Actions (notification buttons, screens) may only use the backend once it holds a snapshot: before that its rows are stale.
                    launch(start = CoroutineStart.UNDISPATCHED) { combine(b.serverInfo, b.ready) { i, r -> i != null && r }.collect { ok -> if (ok) synchronized(live) { live[m.id] = b } } }
                    launch(start = CoroutineStart.UNDISPATCHED) { b.serverInfo.collect { i -> if (i != null) { if (!up) { up = true; h.upAt = clock(); h.refused = 0; signedIn[m.id] = SignedIn(key); stats.connected(m.id) }; set(m.id) { it.copy(state = LinkState.Connected, version = i.version, logoutFix = i.logoutFix, kind = b.kind, detail = "") } } } }
                }
                try { unlessCancelled { b.run() } } finally { feeder.cancel() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HostKeyUnknown) {
                set(m.id) { it.copy(state = LinkState.NeedsTrust, fingerprint = e.fingerprint, offeredHostKey = e.hostKey, detail = "") }; return
            } catch (e: HostKeyChanged) {
                set(m.id) { it.copy(state = LinkState.KeyChanged, fingerprint = e.fingerprint, offeredHostKey = e.hostKey, detail = "") }; return
            } catch (e: AuthFailed) {
                // A key that worked before is not "refused" because the network flapped mid-handshake: retry twice with backoff before
                // showing Sign-in refused. A machine that never signed in with this address, user and key stops at once.
                val before = signedIn[m.id]?.takeIf { key == null || it.key == key }   // null: the saved key could not be read just now
                if (before == null || ++before.refusals > AUTH_FLAP_RETRIES) {
                    signedIn.remove(m.id)   // the next tries stop at once too
                    refused = true
                    set(m.id) { it.copy(state = LinkState.AuthFailed, detail = e.message.orEmpty(), latencyMs = null, synced = false) }
                } else {
                    stats.dropped(m.id, "sign-in dropped")
                    set(m.id) { it.copy(state = LinkState.Reconnecting, detail = "Sign-in dropped, retrying", latencyMs = null, synced = false) }
                }
            } catch (e: Unsupported) {
                set(m.id) { it.copy(state = LinkState.Failed, detail = e.message.orEmpty()) }; return
            } catch (e: Exception) {
                // A drop the core restart caused is expected: no failure counted, no error shown, and the next attempt comes at once.
                val w = restarts[m.id]
                if (w != null && w.armed && !w.consumed) {
                    w.consumed = true
                    expected = true
                    set(m.id) { it.copy(state = LinkState.Reconnecting, detail = "", latencyMs = null, synced = false) }
                } else {
                    val why = (e as? LinkLost)?.message ?: (e as? RpcFailure)?.message ?: e.message.orEmpty()
                    stats.dropped(m.id, why)
                    set(m.id) { it.copy(state = LinkState.Reconnecting, detail = why, latencyMs = null, synced = false) }
                }
            } finally {
                synchronized(live) { if (live[m.id] === backend) live.remove(m.id) }
                runCatching { backend?.close() }
            }
            currentCoroutineContext().ensureActive()   // a loop that was replaced has no say in the count
            settle(h)
            h.endedAt = clock()
            if (refused) {
                quiet = true
                delay(stretched(refusedMs, h.refused++))
            } else if (expected) {
                delay(restartReconnectMs)   // reconnect at once: the core is coming back on its own
            } else {
                // Waits out the backoff, or ends it early when the network came back or the app returned to the front (see [nudge], [opened]).
                // That never makes the backoff start over: only a link that stayed up does that.
                val wait = stretched(backoffMs, h.failures++)
                if (kotlinx.coroutines.withTimeoutOrNull(wait) { kick.receive() } != null) {
                    val gap = minOf(wait, OPEN_GAP_MS)
                    delay((gap - (clock() - (h.endedAt ?: 0L))).coerceIn(0, gap))
                }
            }
        }
    }

    /** The wait after [n] earlier failures, with the random extra of [jitter]. */
    private fun stretched(waits: List<Long>, n: Int): Long = waits[minOf(n, waits.lastIndex)].let { it + (it * jitter * Math.random()).toLong() }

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

private const val NUDGE_GAP_MS = 10_000L
/** How long the core's answer to a restart may take before the command line does it instead. */
private const val restartCallMs = 5_000L
/** How long a restart waits for a new core to answer before it says so. */
private const val restartGiveUpMs = 30_000L
/** How often the new core is asked for its pid while a restart runs. */
private const val restartPollMs = 500L
/** The pause before the reconnect the restart caused; short, so the phone comes back at once. */
private const val restartReconnectMs = 250L
/** Slack for the uptime comparison when the old pid was unreadable: a core up less than the wait plus this is the new one. */
private const val uptimeSlackMs = 1_000L
private const val OPEN_GAP_MS = 5_000L
private const val PROBE_GAP_MS = 5_000L
private const val AUTH_RETRY_GAP_MS = 120_000L
private const val AUTH_FLAP_RETRIES = 2
