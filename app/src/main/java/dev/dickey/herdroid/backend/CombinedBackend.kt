package dev.dickey.herdroid.backend

import dev.dickey.herdroid.ssh.AuthFailed
import dev.dickey.herdroid.ssh.HostKeyChanged
import dev.dickey.herdroid.ssh.HostKeyUnknown
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/** Timings, injectable so tests run in virtual time. */
data class CombinedTiming(
    /** Waits before a failed server is tried again; the last one repeats. */
    val backoffMs: List<Long> = listOf(1_000, 2_000, 5_000, 10_000, 30_000),
    /** A server must stay up this long before its backoff starts over. */
    val stableMs: Long = 30_000,
    /** At the start, how long a working server waits for the other one before the machine counts as ready without it. */
    val firstWaitMs: Long = 5_000,
)

/**
 * One machine that runs both herdr-core and the Herdr TUI: both are connected and their terminals are listed together. Ids are
 * prefixed with the server they came from ([CORE], [TUI]) so every action goes to the right one.
 *
 * Each server fails alone. While the other one works, a failed server is started again on the same SSH login with backoff, its last
 * known agents stay listed and actions on them are refused. [run] ends when both are down, when the login is dead ([loginOpen]), or on an
 * error that retrying cannot fix. A backend runs only once, so [newCore] and [newTui] make a fresh one per attempt.
 */
class CombinedBackend(
    newCore: () -> HerdrBackend,
    newTui: () -> HerdrBackend,
    private val loginOpen: () -> Boolean = { true },
    private val timing: CombinedTiming = CombinedTiming(),
) : HerdrBackend {
    override val kind = BackendKind.Both

    /** One of the two servers: the backend of the current attempt, and what is known from this and earlier attempts. Fields change under [lock]. */
    private class Side(val prefix: String, val label: String, val make: () -> HerdrBackend) {
        @Volatile var backend: HerdrBackend = make()
        /** The current attempt has its first snapshot. */
        @Volatile var up = false
        /** Failed, and not up again since. */
        @Volatile var down = false
        /** Some attempt had a snapshot, so [agents] is this server's list (perhaps an old one). */
        var known = false
        var agents: List<Agent> = emptyList()
        var info: ServerInfo? = null
        var layout: SpaceLayout? = null
        var latency: Long? = null
        var machines: List<CoreMachine> = emptyList()

        fun read() {
            if (backend.ready.value) { agents = backend.agents.value; known = true; up = true; down = false }
            backend.serverInfo.value?.let { info = it }
            backend.layout.value?.let { layout = it }
            latency = backend.latencyMs.value
            machines = backend.knownMachines.value
        }
    }

    private val lock = Any()
    private val core = Side(CORE, "herdr-core", newCore)
    private val tui = Side(TUI, "The Herdr TUI", newTui)
    private val sides = listOf(core, tui)
    private var firstWaitOver = false

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = _agents.asStateFlow()
    private val _pending = MutableStateFlow(sides.map { it.prefix }.toSet())
    override val pending: StateFlow<Set<String>> = _pending.asStateFlow()
    private val _ready = MutableStateFlow(false)
    override val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val _layout = MutableStateFlow<SpaceLayout?>(null)
    /** Spaces live in herdr-core's document only; its terminal ids get the same prefix the agents have. */
    override val layout: StateFlow<SpaceLayout?> = _layout.asStateFlow()
    private val _info = MutableStateFlow<ServerInfo?>(null)
    override val serverInfo: StateFlow<ServerInfo?> = _info.asStateFlow()
    private val _latency = MutableStateFlow<Long?>(null)
    override val latencyMs: StateFlow<Long?> = _latency.asStateFlow()
    private val _known = MutableStateFlow<List<CoreMachine>>(emptyList())
    /** Only herdr-core adds machines; the TUI side keeps none. */
    override val knownMachines: StateFlow<List<CoreMachine>> = _known.asStateFlow()

    init { update { sides.forEach { it.read() } } }

    private fun tag(prefix: String, list: List<Agent>) = list.map { it.copy(id = prefix + it.id, parentId = it.parentId?.let { p -> prefix + p }) }

    /** Changes what is known with [change] and publishes it. The order counts: a reader that sees [ready] or a shorter [pending] finds the agents already there. */
    private fun update(change: () -> Unit) = synchronized(lock) {
        change()
        _agents.value = sides.flatMap { tag(it.prefix, it.agents) }
        _layout.value = core.layout?.let { l -> l.copy(spaces = l.spaces.map { s -> s.copy(tabs = s.tabs.map { t -> t.copy(terminals = t.terminals.map { CORE + it }) }) }) }
        _latency.value = core.latency ?: tui.latency
        _known.value = core.machines
        _pending.value = sides.filter { !it.known }.map { it.prefix }.toSet()
        // Wait for both at the start, but not for one that has failed or is slow. Once true these stay true.
        fun settled(has: (Side) -> Boolean) = sides.any(has) && sides.all { has(it) || it.down || firstWaitOver }
        if (settled { it.known }) _ready.value = true
        if (settled { it.info != null }) {
            val c = core.info
            _info.value = ServerInfo(sides.mapNotNull { it.info?.version }.joinToString(" + "), (c ?: tui.info)!!.name, c?.features.orEmpty(), c?.keepsRunningAfterLogout, c?.lingerUser)
        }
    }

    /** True when a server that works answers: one that is down is being retried already and says nothing about the login. */
    override suspend fun probe(timeoutMs: Long): Boolean =
        sides.filter { !it.down }.map { s -> flow { emit(s.backend.probe(timeoutMs)) } }.merge().firstOrNull { it } ?: false

    override suspend fun run(): Unit = coroutineScope {
        launch { delay(timing.firstWaitMs); update { firstWaitOver = true } }
        launch { keepRunning(core, tui) }
        launch { keepRunning(tui, core) }
    }

    private suspend fun keepRunning(side: Side, other: Side) {
        var failures = 0
        while (true) {
            val failure = try {
                runOnce(side) { failures = 0 }
                LinkLost("${side.label} stopped")
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()   // we were cancelled: not a failure of this server
                e
            }
            val bothDown = synchronized(lock) {
                update { side.up = false; side.down = true; side.latency = null }
                other.down
            }
            val final = failure is Unsupported || failure is AuthFailed || failure is HostKeyUnknown || failure is HostKeyChanged
            if (final || bothDown || !loginOpen()) throw failure
            runCatching { side.backend.close() }
            delay(timing.backoffMs[minOf(failures++, timing.backoffMs.lastIndex)])
            side.backend = side.make()
        }
    }

    /** One attempt. The readers end with it, so a late value of a dead backend never counts as up. */
    private suspend fun runOnce(side: Side, onStable: () -> Unit): Unit = coroutineScope {
        val b = side.backend
        val readers = launch {
            launch { combine(b.ready, b.agents, b.serverInfo, b.layout, b.latencyMs) { _, _, _, _, _ -> }.collect { update { side.read() } } }
            launch { b.ready.first { it }; delay(timing.stableMs); onStable() }
        }
        try { b.run() } finally { readers.cancel() }
    }

    private fun Side.running(): HerdrBackend = if (up) backend else throw RpcFailure("server_down", "$label on this machine is not answering. Trying again.")

    private fun sideOf(id: String): Side = sides.firstOrNull { id.startsWith(it.prefix) } ?: throw RpcFailure("not_found", "No such terminal: $id")

    /** Which server an id belongs to, and the id that server knows. Refused while that server is down. */
    private fun route(id: String): Pair<HerdrBackend, String> = sideOf(id).let { it.running() to id.removePrefix(it.prefix) }

    override suspend fun readScreen(id: String, historyLines: Int) = route(id).let { (b, i) -> b.readScreen(i, historyLines) }
    override suspend fun readScreenStyled(id: String, historyLines: Int) = route(id).let { (b, i) -> b.readScreenStyled(i, historyLines) }
    override suspend fun sendText(id: String, text: String, force: Boolean) = route(id).let { (b, i) -> b.sendText(i, text, force) }
    override suspend fun sendKeys(id: String, keys: List<String>) = route(id).let { (b, i) -> b.sendKeys(i, keys) }
    override suspend fun interrupt(id: String) = route(id).let { (b, i) -> b.interrupt(i) }
    override suspend fun approve(id: String) = route(id).let { (b, i) -> b.approve(i) }
    override suspend fun deny(id: String) = route(id).let { (b, i) -> b.deny(i) }
    override suspend fun kill(id: String) = route(id).let { (b, i) -> b.kill(i) }
    override suspend fun remove(id: String) = route(id).let { (b, i) -> b.remove(i) }
    override suspend fun rename(id: String, name: String) = route(id).let { (b, i) -> b.rename(i, name) }
    override suspend fun setSeen(id: String, turn: Long) = route(id).let { (b, i) -> b.setSeen(i, turn) }
    override suspend fun setPinned(id: String, pinned: Boolean) = route(id).let { (b, i) -> b.setPinned(i, pinned) }
    override suspend fun setKeep(id: String, keep: Boolean) = route(id).let { (b, i) -> b.setKeep(i, keep) }

    /** New sessions go to the TUI (where the user sees them in Herdr itself); templates and sessions in a space exist only in herdr-core. */
    override suspend fun startAgent(spec: StartSpec): String =
        if (spec.what is StartWhat.Template || spec.space != null) CORE + core.running().startAgent(spec) else TUI + tui.running().startAgent(spec)

    /** The layout is herdr-core's, so only its side has spaces. */
    override fun keepsSpaces(id: String) = runCatching { route(id).let { (b, i) -> b.keepsSpaces(i) } }.getOrDefault(false)

    override suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget) {
        val (b, i) = route(id)
        b.moveToSpace(i, alsoIds.map { it.removePrefix(sideOf(it).prefix) }, to)
    }

    /** A space is herdr-core's, so only its side has them to delete. */
    override suspend fun deleteSpace(spaceId: String) = core.running().deleteSpace(spaceId)

    override suspend fun templates() = core.running().templates()

    /** A restart belongs to herdr-core alone; the TUI side keeps running through it. */
    override suspend fun coreIdentity(timeoutMs: Long): CoreIdentity? = core.running().coreIdentity(timeoutMs)
    override suspend fun restartCore(timeoutMs: Long): CoreRestart = core.running().restartCore(timeoutMs)

    override val canAttach: Boolean get() = sides.any { it.backend.canAttach }
    override suspend fun attach(id: String, cols: Int, rows: Int, control: Boolean): TerminalSession {
        val side = sideOf(id)
        if (!side.up) throw LinkLost("${side.label} on this machine is not answering")   // a lost link: the terminal view tries again by itself
        return side.backend.attach(id.removePrefix(side.prefix), cols, rows, control)
    }

    override fun canView(id: String) = runCatching { sideOf(id).let { it.backend.canView(id.removePrefix(it.prefix)) } }.getOrDefault(false)

    override fun close() { sides.forEach { runCatching { it.backend.close() } } }

    companion object {
        const val CORE = "core:"
        const val TUI = "tui:"
    }
}
