package dev.dickey.herdroid.backend

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One machine that runs both herdr-core and the Herdr TUI: both are connected and their terminals are listed together. Ids are
 * prefixed with the server they came from ([CORE], [TUI]) so every action goes to the right one. Either side failing ends [run],
 * and the connection manager reconnects both.
 */
class CombinedBackend(private val core: HerdrBackend, private val tui: HerdrBackend) : HerdrBackend {
    override val kind = BackendKind.Both

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun tag(prefix: String, list: List<Agent>) = list.map { it.copy(id = prefix + it.id, parentId = it.parentId?.let { p -> prefix + p }) }

    override val agents: StateFlow<List<Agent>> =
        combine(core.agents, tui.agents) { c, t -> tag(CORE, c) + tag(TUI, t) }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Spaces live in herdr-core's document only; its terminal ids get the same prefix the agents have. */
    override val layout: StateFlow<SpaceLayout?> =
        core.layout.map { l -> l?.copy(spaces = l.spaces.map { s -> s.copy(tabs = s.tabs.map { t -> t.copy(terminals = t.terminals.map { CORE + it }) }) }) }
            .stateIn(scope, SharingStarted.Eagerly, null)

    override val ready: StateFlow<Boolean> =
        combine(core.ready, tui.ready) { c, t -> c && t }.stateIn(scope, SharingStarted.Eagerly, false)

    override val serverInfo: StateFlow<ServerInfo?> =
        combine(core.serverInfo, tui.serverInfo) { c, t ->
            if (c == null || t == null) null else ServerInfo("${c.version} + ${t.version}", c.name, c.features, c.keepsRunningAfterLogout, c.lingerUser)
        }.stateIn(scope, SharingStarted.Eagerly, null)

    override val latencyMs: StateFlow<Long?> get() = core.latencyMs

    override suspend fun probe(timeoutMs: Long): Boolean = core.probe(timeoutMs) && tui.probe(timeoutMs)

    override suspend fun run() = coroutineScope {
        launch { core.run() }
        launch { tui.run() }
        Unit
    }

    /** Which server an id belongs to, and the id that server knows. */
    private fun route(id: String): Pair<HerdrBackend, String> = when {
        id.startsWith(CORE) -> core to id.removePrefix(CORE)
        id.startsWith(TUI) -> tui to id.removePrefix(TUI)
        else -> throw RpcFailure("not_found", "No such terminal: $id")
    }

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

    /** New sessions go to the TUI (where the user sees them in Herdr itself); templates and sessions in a space exist only in herdr-core. */
    override suspend fun startAgent(spec: StartSpec): String =
        if (spec.what is StartWhat.Template || spec.space != null) CORE + core.startAgent(spec) else TUI + tui.startAgent(spec)

    override suspend fun moveToSpace(id: String, alsoIds: List<String>, spaceId: String) {
        val (b, i) = route(id)
        b.moveToSpace(i, alsoIds.map { route(it).second }, spaceId)
    }

    override suspend fun templates() = core.templates()

    override val canAttach: Boolean get() = core.canAttach || tui.canAttach
    override suspend fun attach(id: String, cols: Int, rows: Int, control: Boolean) = route(id).let { (b, i) -> b.attach(i, cols, rows, control) }
    override fun canView(id: String) = runCatching { route(id).let { (b, i) -> b.canView(i) } }.getOrDefault(false)

    override fun close() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        runCatching { core.close() }; runCatching { tui.close() }
    }

    companion object {
        const val CORE = "core:"
        const val TUI = "tui:"
    }
}
