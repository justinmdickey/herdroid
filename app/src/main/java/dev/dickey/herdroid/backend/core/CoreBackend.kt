package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.NotRunnable
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.StartCommand
import dev.dickey.herdroid.ssh.ShellQuote
import dev.dickey.herdroid.backend.Unsupported
import dev.dickey.herdroid.backend.Seen
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.SpaceTarget
import dev.dickey.herdroid.backend.Spaces
import dev.dickey.herdroid.backend.CallTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Timings, injectable so tests run in virtual time. The server beats every 15 s; silence for [heartbeatTimeoutMs] means dead. */
data class CoreTiming(
    val heartbeatTimeoutMs: Long = 35_000,
    val pingEveryMs: Long = 30_000,
    val callTimeoutMs: Long = 20_000,
    /** `terminal.send` may be held by the core for up to 60 s while a human is typing at the desk. */
    val sendTimeoutMs: Long = 70_000,
    /** After starting a program, how long to watch for it dying at once (0 = do not look). */
    val startGraceMs: Long = 1_200,
)

private const val LAYOUT_POLL_MS = 20_000L
private const val DOC_TRIES = 4

private val REFUSED = setOf("unsupported_generation", "denied", "usage", "invalid_params", "method_not_found")

/**
 * herdr-core over three connections. A connection that has subscribed to events carries notifications only and ignores
 * input, so requests go over a second one, and the slow `terminal.send` over a third so it never blocks polling or pings.
 * (One framed link with parallel calls would do the same; it comes with terminal.attach.) [machineId] tags the agents so the inbox can tell machines apart.
 */
class CoreBackend(
    private val machineId: String,
    private val opener: CoreLinkOpener,
    private val timing: CoreTiming = CoreTiming(),
    private val byteOpener: dev.dickey.herdroid.backend.ByteLinkOpener? = null,
) : HerdrBackend {
    override val kind = BackendKind.Core

    override val canAttach: Boolean get() = byteOpener != null

    override suspend fun attach(id: String, cols: Int, rows: Int, control: Boolean): dev.dickey.herdroid.backend.TerminalSession =
        CoreAttach.open(byteOpener ?: throw Unsupported("Live terminal is not available on this server"), id, cols, rows)

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = _agents.asStateFlow()
    private val _info = MutableStateFlow<ServerInfo?>(null)
    override val serverInfo: StateFlow<ServerInfo?> = _info.asStateFlow()
    private val _latency = MutableStateFlow<Long?>(null)
    override val latencyMs: StateFlow<Long?> = _latency.asStateFlow()

    private val _layout = MutableStateFlow<SpaceLayout?>(null)
    override val layout: StateFlow<SpaceLayout?> = _layout.asStateFlow()
    private val _known = MutableStateFlow<List<dev.dickey.herdroid.backend.CoreMachine>>(emptyList())
    override val knownMachines: StateFlow<List<dev.dickey.herdroid.backend.CoreMachine>> = _known.asStateFlow()
    /** Set when the document may have changed (a `doc` event): the layout loop reads it again soon. */
    private val docKick = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private val table = TerminalTable()
    private val links = CompletableDeferred<Links>()
    private val _ready = MutableStateFlow(false)
    override val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val sendLock = Mutex()

    /** [quick] carries everything fast; [slow] only `terminal.send`, which the core may hold for up to a minute (a desk draft). */
    private class Links(val quick: CoreClient, val slow: CoreClient)

    override suspend fun run() {
        var reqChannel: LineChannel? = null
        var evChannel: LineChannel? = null
        var slowChannel: LineChannel? = null
        try {
            coroutineScope {
                // Cancelling (edit, remove, reconnect, heartbeat timeout) must close the streams: a blocked read cannot be
                // interrupted, and this scope waits for its readers. Closing is what unblocks them.
                launch { try { awaitCancellation() } finally { reqChannel?.close(); evChannel?.close(); slowChannel?.close() } }

                val rc = opener.open().also { reqChannel = it }
                val req = CoreClient(rc, timing.callTimeoutMs)
                launch { req.pump() }
                val hello = handshake(req)
                _info.value = ServerInfo(hello.version, hello.core?.name.orEmpty(), hello.features.toSet(), hello.keepsRunningAfterLogout, hello.lingerUser)

                val ec = opener.open().also { evChannel = it }
                val ev = CoreClient(ec, timing.callTimeoutMs)
                launch { ev.pump() }
                handshake(ev)
                val snap = decodeSnapshot(ev.call("events.subscribe"))
                table.reset(snap)
                publish()
                _ready.value = true

                val sc = opener.open().also { slowChannel = it }
                val slow = CoreClient(sc, timing.sendTimeoutMs)
                launch { slow.pump() }
                handshake(slow)
                links.complete(Links(req, slow))

                launch { pingLoop(req) }
                launch { layoutLoop() }
                launch { refreshMachines(req) }
                eventLoop(ev, req)
            }
        } finally {
            reqChannel?.close(); evChannel?.close(); slowChannel?.close()
            if (!links.isCompleted) links.completeExceptionally(LinkLost("closed"))
        }
    }

    private suspend fun handshake(c: CoreClient): HelloResult {
        val hello = try {
            c.callAs<HelloResult>("hello", buildJsonObject { put("generation", 1); put("framed", false) })
        } catch (e: RpcFailure) {
            // The real core answers a wrong generation with an error, not a result. None of these get better by retrying.
            if (e.kind in REFUSED || e.code == -32601) throw Unsupported(e.message.orEmpty().ifBlank { "The server refused this client" })
            throw e
        }
        if (hello.generation != 1) throw Unsupported("server speaks protocol generation ${hello.generation}")
        return hello
    }

    private suspend fun eventLoop(ev: CoreClient, req: CoreClient) {
        while (true) {
            val note = try {
                withTimeout(timing.heartbeatTimeoutMs) { ev.notes.receiveCatching() }
            } catch (e: TimeoutCancellationException) {
                throw LinkLost("no heartbeat")
            }
            val n = note.getOrNull() ?: throw (note.exceptionOrNull() as? LinkLost ?: LinkLost("event stream closed"))
            when (n.method) {
                "event" -> {
                    if ((n.params["type"] as? JsonPrimitive)?.contentOrNull == "doc") docKick.trySend(Unit)
                    if (table.apply(n.params)) publish()
                    if (table.needsResync) resync(req)
                }
                "missed" -> {
                    val seq = (n.params["seq"] as? JsonPrimitive)?.content?.toLongOrNull() ?: table.seq
                    table.reset(SnapshotDto(seq, decodeTerminals(n.params["terminals"])))
                    publish()
                }
                else -> Unit // heartbeat: its arrival is the signal
            }
        }
    }

    /**
     * Keeps [layout] current: read once, then again whenever a `doc` event says the document changed and every [LAYOUT_POLL_MS] regardless
     * (a subscription that names no document may not carry them). A document that cannot be read keeps the last layout; the link is never
     * judged by it.
     */
    private suspend fun layoutLoop() {
        while (true) {
            try { readLayout() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { /* keep the last one */ }
            kotlinx.coroutines.withTimeoutOrNull(LAYOUT_POLL_MS) { docKick.receive(); delay(150) }
        }
    }

    private suspend fun readLayout() {
        val r = client().call("doc.get", buildJsonObject { put("name", SpacesDoc.NAME) }) as? JsonObject ?: return
        _layout.value = SpacesDoc.parse(r["value"], (r["version"] as? JsonPrimitive)?.longOrNull ?: 0)
    }

    /**
     * Reads the document, applies [edit] to it and writes it back with the version it was read at; on a conflict (another client wrote first) it
     * reads and edits again, up to [DOC_TRIES] times. [edit] returns null to write nothing. A document that is not shaped like Herdr's is never
     * overwritten ([DocRefused]). Every field [edit] does not touch is written back exactly as it was read.
     */
    private suspend fun editDoc(edit: (JsonObject) -> JsonObject?) {
        for (attempt in 1..DOC_TRIES) {
            val r = client().call("doc.get", buildJsonObject { put("name", SpacesDoc.NAME) }) as? JsonObject ?: throw RpcFailure("invalid_params", "No answer for the layout")
            val version = (r["version"] as? JsonPrimitive)?.longOrNull ?: 0
            val next = edit(SpacesDoc.asEditable(r["value"])) ?: return
            try {
                val w = client().call("doc.set", buildJsonObject { put("name", SpacesDoc.NAME); put("version", version); put("value", next) }) as? JsonObject
                _layout.value = SpacesDoc.parse(next, (w?.get("version") as? JsonPrimitive)?.longOrNull ?: (version + 1))
                return
            } catch (e: RpcFailure) {
                if (e.kind != "conflict" || attempt == DOC_TRIES) throw if (e.kind == "conflict") DocRefused("The layout keeps changing on that machine. Try again in a moment.") else e
            }
        }
    }

    private suspend fun resync(req: CoreClient) {
        val list = try { req.call("terminal.list") } catch (e: CallTimeout) { throw LinkLost("resync timed out") }
        table.replaceTerminals(decodeTerminals((list as? JsonObject)?.get("terminals")))
        publish()
        refreshMachines(req)
    }

    /**
     * Reads the machines this core has added itself (`machine.list`). An older core refuses the method and the last known list stays:
     * the suggestions are a bonus, never worth failing a link over.
     */
    private suspend fun refreshMachines(req: CoreClient) {
        val r = runCatching { req.call("machine.list") as? JsonObject }.getOrNull() ?: return
        val arr = r["machines"] as? kotlinx.serialization.json.JsonArray ?: return
        val list = runCatching {
            kotlinx.serialization.json.Json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(MachineDto.serializer()), arr)
        }.getOrNull() ?: return
        _known.value = list.map { dev.dickey.herdroid.backend.CoreMachine(it.name, it.target, it.via, it.temporary) }
    }

    private suspend fun pingLoop(req: CoreClient) {
        while (true) {
            val t0 = System.nanoTime()
            try { req.call("server.status") } catch (e: CallTimeout) { throw LinkLost("no answer to the health check") }
            _latency.value = (System.nanoTime() - t0) / 1_000_000
            delay(timing.pingEveryMs)
        }
    }

    private fun publish() { _agents.value = table.agents(machineId) }

    private suspend fun client(): CoreClient = links.await().quick

    override suspend fun probe(timeoutMs: Long): Boolean = try {
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { client().call("server.status"); true } ?: false
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }

    /** The core's pid and uptime from `server.status`; a restart gives the new core a different pid and a small uptime. */
    override suspend fun coreIdentity(timeoutMs: Long): dev.dickey.herdroid.backend.CoreIdentity? = try {
        val r = client().call("server.status", timeoutMs = timeoutMs) as? JsonObject
        r?.let { dev.dickey.herdroid.backend.CoreIdentity((it["pid"] as? JsonPrimitive)?.longOrNull, (it["uptime_ms"] as? JsonPrimitive)?.longOrNull) }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    /** `server.restart`: the programs keep running, the connection drops when the core goes away. A hang or a lost answer is [CoreRestart.NoAnswer]. */
    override suspend fun restartCore(timeoutMs: Long): dev.dickey.herdroid.backend.CoreRestart = try {
        client().call("server.restart", timeoutMs = timeoutMs)
        dev.dickey.herdroid.backend.CoreRestart.Accepted
    } catch (e: CallTimeout) {
        dev.dickey.herdroid.backend.CoreRestart.NoAnswer
    } catch (e: LinkLost) {
        dev.dickey.herdroid.backend.CoreRestart.NoAnswer
    } catch (e: RpcFailure) {
        dev.dickey.herdroid.backend.CoreRestart.Refused(e.message?.ifBlank { "The core refused the restart." } ?: "The core refused the restart.")
    }

    override suspend fun readScreen(id: String, historyLines: Int): ScreenText {
        val r = client().callAs<ReadDto>("terminal.read", buildJsonObject {
            put("terminal", id)
            if (historyLines > 0) put("lines", historyLines)
        })
        return ScreenText(r.text, r.complete)
    }

    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult = try {
        val slow = links.await().slow
        // One send at a time, so the long timeout counts from when this one is on the wire, not while another is held.
        sendLock.withLock {
            slow.call("terminal.send", buildJsonObject {
                put("terminal", id); put("text", text)
                if (force) put("force", true)
            }, timing.sendTimeoutMs)
        }
        SendResult.Sent
    } catch (e: RpcFailure) {
        if (e.kind == "blocked") SendResult.Refused(dev.dickey.herdroid.backend.BLOCKED_NOTICE) else throw e
    }

    override suspend fun sendKeys(id: String, keys: List<String>) {
        client().call("terminal.keys", buildJsonObject {
            put("terminal", id)
            putJsonArray("keys") { keys.forEach { add(JsonPrimitive(it)) } }
        })
    }

    override suspend fun interrupt(id: String) {
        client().call("terminal.interrupt", buildJsonObject { put("terminal", id) })
    }

    /** `terminal.run`: [StartWhat.Shell] sends neither `argv` nor `line` (the machine's shell), a program sends `argv`, text sends `line`, a template sends its name first in `argv`. */
    override suspend fun startAgent(spec: StartSpec): String {
        // In a space: the terminal starts with the labels that place it and is kept, as Herdr's own mobile app does; the document is written after.
        val inSpace = spec.space
        val spaceId = inSpace?.let { it.spaceId ?: SpacesDoc.newId("sp") }
        val tabId = inSpace?.let { SpacesDoc.newId("tb") }
        val r = client().callAs<RunDto>("terminal.run", buildJsonObject {
            when (val w = spec.what) {
                StartWhat.Shell -> Unit
                is StartWhat.Line -> put("line", if (spec.path != null) "export PATH=" + ShellQuote.single(spec.path) + "; " + w.text else w.text)
                is StartWhat.Program -> putJsonArray("argv") { StartCommand.argv(w.argv, spec.path, spec.exe).forEach { add(JsonPrimitive(it)) } }
                is StartWhat.Template -> putJsonArray("argv") { add(JsonPrimitive(w.name)); if (w.task.isNotEmpty()) add(JsonPrimitive(w.task)) }
            }
            spec.name?.let { put("name", it) }
            spec.cwd?.let { put("cwd", it) }
            // A terminal this client starts joins the shared seen state at turn 0 (docs/labels.md).
            // The title follows the foreground process, which is "sh" for a program started from a shebang shim: name it after what the user picked.
            val title = spec.name ?: when (val w = spec.what) {
                is StartWhat.Program -> w.argv.firstOrNull()?.substringAfterLast('/')
                is StartWhat.Template -> w.name
                else -> null
            }
            put("labels", buildJsonObject {
                put(Seen.LABEL, "0"); if (spec.name == null && title != null) put(TerminalTable.NAME_LABEL, title)
                if (spaceId != null && tabId != null) { put(Spaces.SPACE_LABEL, spaceId); put(Spaces.TAB_LABEL, tabId) }
            })
            if (inSpace != null) put("keep", true)
        })
        failIfExitedEarly(r.address, spec)
        if (inSpace != null && spaceId != null && tabId != null) {
            // The terminal runs and carries its labels, so the desktop and this app already place it; the document adds the name and the tab.
            // A failed write leaves it placed by its labels, which is why the start does not fail with it.
            try { editDoc { SpacesDoc.place(it, spaceId, inSpace.name, spec.cwd.orEmpty(), tabId, r.address, SpacesDoc.newId("p")) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { /* placed by its labels */ }
        }
        return r.address
    }

    /**
     * A program that dies right after it starts (not found, a missing runtime) leaves an empty finished pane. Look for up to
     * [timing]'s grace period and, if it exited with a non-zero code, say so with the first lines of what it printed.
     */
    private suspend fun failIfExitedEarly(address: String, spec: StartSpec) {
        var waited = 0L
        while (waited < timing.startGraceMs) {
            delay(300); waited += 300
            val list = runCatching { client().call("terminal.list", buildJsonObject { put("all", true) }) }.getOrNull() ?: return
            val t = decodeTerminals((list as? JsonObject)?.get("terminals")).firstOrNull { it.address == address } ?: return
            if (t.state == "live") continue
            val code = t.exitCode ?: return
            if (code == 0) return
            val out = runCatching { readScreen(address, 0).text }.getOrDefault("")
            val first = out.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString("\n")
            val w = spec.what
            if ((code == 127 || code == 126) && w is StartWhat.Program) {
                throw NotRunnable(w.argv.first(), spec.exe ?: spec.path.orEmpty().let { if (it.isEmpty()) "the server's own PATH" else it }, code, first)
            }
            throw RpcFailure("start_failed", "It exited with code $code right after starting." + if (first.isNotEmpty()) "\n$first" else "")
        }
    }

    override suspend fun templates(): List<StartTemplate> {
        val r = client().call("templates.list")
        return ((r as? JsonObject)?.get("templates") as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            if ((o["error"] as? JsonPrimitive)?.contentOrNull != null) return@mapNotNull null
            StartTemplate(name, (o["description"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }

    override suspend fun moveToSpace(id: String, alsoIds: List<String>, to: SpaceTarget) {
        val all = listOf(id) + alsoIds.filter { it != id }
        val known = _agents.value.associateBy { it.id }
        // Made once, so a write repeated after a conflict is the same move.
        val tabId = SpacesDoc.newId("tb")
        val spaceId = to.spaceId ?: SpacesDoc.newId("sp")
        val fresh = if (to.spaceId == null) SpacesDoc.NewSpace(to.name, known[id]?.cwd.orEmpty()) else null
        val panes = all.filter { t -> t == id || known[t]?.let { it.live && it.spaceId.isNotBlank() } == true }.associateWith { SpacesDoc.newId("p") }
        var moved = emptyList<String>()
        editDoc { doc -> SpacesDoc.move(doc, all, spaceId, tabId, panes, fresh).also { moved = SpacesDoc.terminalsOf(it, spaceId, tabId) } }
        // The document says where the panes are; the labels follow so a restart and `hc ls` agree. A failed label is not worth undoing the move for.
        for (t in moved) {
            try { label(t, mapOf(Spaces.SPACE_LABEL to spaceId, Spaces.TAB_LABEL to tabId)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { /* the document has it */ }
        }
    }

    /**
     * The space [spaceId] leaves the document; every terminal that was in it (by the document, or by its own `herdr.space` label) is relabelled
     * into no space, so a later read of the document does not put it back. Nothing is killed or removed.
     */
    override suspend fun deleteSpace(spaceId: String): List<String> {
        var left = emptyList<String>()
        editDoc { doc ->
            val l = SpacesDoc.parse(doc)
            left = ((l.spaces.firstOrNull { it.id == spaceId }?.terminals.orEmpty()) + _agents.value.filter { it.live && it.spaceId == spaceId }.map { it.id })
                .distinct()
            SpacesDoc.deleteSpace(doc, spaceId)
        }
        for (t in left) {
            try { label(t, mapOf(Spaces.SPACE_LABEL to "", Spaces.TAB_LABEL to "")) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { /* the document has it */ }
        }
        return left
    }

    override suspend fun rename(id: String, name: String) = label(id, TerminalTable.NAME_LABEL, name)

    override suspend fun setSeen(id: String, turn: Long) = label(id, Seen.LABEL, turn.toString())

    override suspend fun setPinned(id: String, pinned: Boolean) = label(id, TerminalTable.PINNED_LABEL, if (pinned) "1" else "")

    /** `terminal.keep`: the terminal comes back as a shell after a crash or a restart. The answer is the terminal, which goes into the table at once (a `keep` event follows). */
    override suspend fun setKeep(id: String, keep: Boolean) {
        val r = client().call("terminal.keep", buildJsonObject {
            put("terminal", id); put("keep", keep)
        })
        val o = r as? JsonObject
        val rec = if (o?.get("address") != null) o else o?.get("terminal") as? JsonObject
        if (rec != null && table.put(rec)) publish()
    }

    /** `terminal.label` for one label; an empty [value] removes it. The answer is the terminal, which goes into the table at once (the `labels` event follows). */
    private suspend fun label(id: String, key: String, value: String) = label(id, mapOf(key to value))

    private suspend fun label(id: String, labels: Map<String, String>) {
        val r = client().call("terminal.label", buildJsonObject {
            put("terminal", id)
            put("labels", buildJsonObject { labels.forEach { (k, v) -> put(k, v) } })
        })
        val o = r as? JsonObject
        val rec = if (o?.get("address") != null) o else o?.get("terminal") as? JsonObject
        if (rec != null && table.put(rec)) publish()
    }

    override suspend fun remove(id: String) {
        client().call("terminal.rm", buildJsonObject { put("terminal", id) })
        table.drop(id); publish()
    }

    override suspend fun kill(id: String) {
        client().call("terminal.kill", buildJsonObject { put("terminal", id) })
    }
}
