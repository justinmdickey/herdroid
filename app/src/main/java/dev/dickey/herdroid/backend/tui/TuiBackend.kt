package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.ssh.ShellQuote
import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.PromptChanged
import dev.dickey.herdroid.backend.answerPrompt
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.SpaceLayout
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.StartWhat
import dev.dickey.herdroid.backend.StartTemplate
import dev.dickey.herdroid.backend.HostProbe
import dev.dickey.herdroid.backend.NotFoundOutput
import dev.dickey.herdroid.backend.NotRunnable
import dev.dickey.herdroid.backend.StartCommand
import dev.dickey.herdroid.backend.Unsupported
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Timings, injectable so tests run in virtual time. The TUI sends no heartbeat, so a ping every [pingEveryMs] is the liveness check. */
data class TuiTiming(
    val callTimeoutMs: Long = 20_000,
    val pingEveryMs: Long = 30_000,
    val resubscribeDelayMs: Long = 500,
    val settleMs: Long = 100,
)

/**
 * The Herdr TUI's JSON API (newline-delimited JSON over its Unix socket). Request/response calls each use a fresh connection;
 * one more carries `events.subscribe`. Events are only a signal: the truth is always a re-read of `session.snapshot`
 * (the docs: "treat incoming events as invalidation signals"). `events_lost` and any pane-set change resubscribe and resync.
 */
class TuiBackend(
    private val machineId: String,
    private val opener: TuiLinkOpener,
    private val timing: TuiTiming = TuiTiming(),
    nowMs: () -> Long = System::currentTimeMillis,
    private val ptyOpener: dev.dickey.herdroid.backend.PtyOpener? = null,
) : HerdrBackend {
    override val kind = BackendKind.Tui

    override val canAttach: Boolean get() = ptyOpener != null

    override suspend fun attach(id: String, cols: Int, rows: Int, control: Boolean): dev.dickey.herdroid.backend.TerminalSession {
        val o = ptyOpener ?: throw Unsupported("Live terminal is not available on this server")
        if (!control) return TuiObserve.open(o, id, cols, rows)
        // A plain shell has no agent identity, so `agent attach` refuses it: attach by terminal id instead.
        val pane = try {
            (client.call("pane.list")["panes"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }.firstOrNull { (it["pane_id"] as? JsonPrimitive)?.contentOrNull == id }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null // cannot tell: try the agent form, which is what every agent pane needs
        }
        val isAgent = (pane?.get("agent") as? JsonPrimitive)?.contentOrNull != null
        val terminalId = (pane?.get("terminal_id") as? JsonPrimitive)?.contentOrNull
        return if (!isAgent && terminalId != null) TuiAttach.open(o, terminalId, cols, rows, terminal = true) else TuiAttach.open(o, id, cols, rows)
    }

    override fun canView(id: String) = ptyOpener != null

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = _agents.asStateFlow()
    private val _layout = MutableStateFlow<SpaceLayout?>(null)

    /** The workspaces as spaces, kept as fresh as the agents: every event or ping re-reads the snapshot they come from ([TuiSpaces]). */
    override val layout: StateFlow<SpaceLayout?> = _layout.asStateFlow()

    /** Workspaces are shown as spaces, but none is written: the TUI keeps no space document, so nothing moves or starts into one. */
    override fun keepsSpaces(id: String) = false

    override val writesSpaces: Boolean get() = false

    private val _info = MutableStateFlow<ServerInfo?>(null)
    override val serverInfo: StateFlow<ServerInfo?> = _info.asStateFlow()
    private val _ready = MutableStateFlow(false)
    override val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val _latency = MutableStateFlow<Long?>(null)
    override val latencyMs: StateFlow<Long?> = _latency.asStateFlow()

    private val client = TuiClient(opener, timing.callTimeoutMs)
    private val mapper = TuiAgents(machineId, nowMs)
    private val refreshLock = Mutex()
    private val prompts = HashMap<String, PromptShape>()
    private val promptKeys = HashMap<String, String>() // pane -> "<seq>" the shape was read at
    /** The detection rule each blocked pane is blocked by (`agent.explain`), which says what it asks more exactly than the screen alone. */
    private val rules = HashMap<String, String>()
    @Volatile private var paneIds: List<String> = emptyList()

    override suspend fun run() {
        // A server that answers but refuses these two calls speaks something this client does not: stop, do not retry forever.
        val version = try {
            val pong = client.call("ping")
            refresh()
            (pong["version"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        } catch (e: CallTimeout) {
            throw LinkLost("Herdr TUI did not answer", e)
        } catch (e: RpcFailure) {
            throw Unsupported("This Herdr version is not supported: ${e.message}")
        }
        _ready.value = true
        _info.value = ServerInfo(version, "Herdr TUI")
        coroutineScope {
            val kick = Channel<Unit>(Channel.CONFLATED)
            launch { pingLoop(kick) }
            launch {
                for (k in kick) {
                    delay(timing.settleMs)
                    // A late or unreadable answer is not a dead link: keep the last list and try again soon.
                    try { refresh() } catch (e: RpcFailure) { delay(timing.resubscribeDelayMs); kick.trySend(Unit) } catch (e: CallTimeout) { delay(timing.resubscribeDelayMs); kick.trySend(Unit) }
                }
            }
            subscribeLoop(kick)
        }
    }

    override suspend fun probe(timeoutMs: Long): Boolean = try {
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { client.call("ping"); true } ?: false
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }

    private suspend fun pingLoop(kick: Channel<Unit>) {
        var missed = 0
        while (true) {
            val t0 = System.nanoTime()
            try {
                client.call("ping")
                missed = 0
                _latency.value = (System.nanoTime() - t0) / 1_000_000
            } catch (e: CallTimeout) {
                // One slow answer is tolerated; two in a row mean the host stopped responding.
                if (++missed >= 2) throw LinkLost("Herdr TUI stopped answering", e)
            } catch (e: RpcFailure) {
                if (++missed >= 2) throw LinkLost("Herdr TUI stopped answering", e)
            }
            delay(timing.pingEveryMs)
            kick.trySend(Unit) // a slow safety net in case an event was never delivered
        }
    }

    /** The action already worked; a failing re-read must not turn it into an error (the events catch the list up). */
    private suspend fun refreshQuietly() { try { refresh() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { } }

    /** Re-reads the snapshot and, for blocked agents, the screen tail (once per state change) to tell what they ask. */
    private suspend fun refresh() = refreshLock.withLock {
        val snap = decodeSnapshot(client.call("session.snapshot")["snapshot"]) ?: return@withLock // unreadable: keep the last list
        paneIds = (snap.panes.map { it.paneId } + snap.agents.map { it.paneId }).distinct()
        val agentIds = snap.agents.map { it.paneId }.toSet()
        prompts.keys.retainAll(agentIds); promptKeys.keys.retainAll(agentIds); rules.keys.retainAll(agentIds)
        for (a in snap.agents) {
            if (a.agentStatus != TuiStatus.BLOCKED) { prompts.remove(a.paneId); promptKeys.remove(a.paneId); rules.remove(a.paneId); continue }
            val key = a.stateChangeSeq.toString()
            if (promptKeys[a.paneId] == key) continue
            val shape = runCatching { PromptShape.classify(read(a.paneId, "recent", 30).text) }.getOrDefault(PromptShape.Free)
            prompts[a.paneId] = shape; promptKeys[a.paneId] = key
            val rule = runCatching { blockedRule(client.call("agent.explain", buildJsonObject { put("target", a.paneId) })) }.getOrNull()
            if (rule != null) rules[a.paneId] = rule else rules.remove(a.paneId)
        }
        _agents.value = mapper.map(snap, prompts, rules)
        _layout.value = TuiSpaces.layout(snap)
    }

    /** The rule `agent.explain` says holds this pane blocked, when one did: its id names what the agent asks (see [TuiAgents.ruleKind]). */
    private fun blockedRule(explain: JsonObject): String? {
        val obj = explain["explain"] as? JsonObject ?: return null
        val matched = (obj["matched_rule"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        val list = (obj["evaluated_rules"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        return list.mapNotNull { it as? JsonObject }.firstOrNull {
            (it["id"] as? JsonPrimitive)?.contentOrNull == matched && (it["state"] as? JsonPrimitive)?.contentOrNull == TuiStatus.BLOCKED
        }?.let { matched }
    }

    /** [refresh] that treats a late answer as "not now" (the next event or ping tries again) instead of an error. */
    private suspend fun softRefresh() { try { refresh() } catch (e: CallTimeout) { /* the next event or ping tries again */ } }

    private suspend fun subscribeLoop(kick: Channel<Unit>) {
        while (true) {
            softRefresh()
            val subscribed = paneIds.toSet()
            val ch = opener.open()
            val subId = client.newId("sub")
            try {
                coroutineScope {
                    // The read below blocks and cannot be cancelled; closing the channel is what ends it.
                    val closer = launch { try { awaitCancellation() } finally { ch.close() } }
                    try {
                        ch.writeLine(TuiWire.subscribe(subId, subscribed))
                        var resubscribe = false
                        while (!resubscribe) {
                            val line = ch.readLine() ?: throw LinkLost("event stream closed")
                            when (val m = TuiWire.parse(line)) {
                                is TuiIncoming.Response -> {
                                    val err = m.error
                                    when {
                                        // Fell behind, or a pane vanished between the snapshot and the subscribe: both end this connection.
                                        err != null && (err.code == "events_lost" || err.code.endsWith("not_found")) -> resubscribe = true // "pane_not_found" on a real Herdr
                                        err != null -> throw RpcFailure(err.code, err.message.ifBlank { err.code })
                                        else -> {
                                            // Acknowledged. Anything that happened before this point is only in a fresh snapshot.
                                            softRefresh()
                                            if (paneIds.toSet() != subscribed) resubscribe = true
                                        }
                                    }
                                }
                                is TuiIncoming.Event -> { kick.trySend(Unit); if (TuiWire.changesPanes(m.name)) resubscribe = true }
                                TuiIncoming.Ignored -> Unit
                            }
                        }
                    } finally {
                        closer.cancel()
                    }
                }
            } finally {
                ch.close()
            }
            delay(timing.resubscribeDelayMs)
        }
    }

    private suspend fun read(paneId: String, source: String, lines: Int, ansi: Boolean = false): TuiRead {
        val r = client.call("pane.read", buildJsonObject {
            put("pane_id", paneId); put("source", source)
            if (lines > 0) put("lines", lines)
            put("format", if (ansi) "ansi" else "text"); put("strip_ansi", !ansi)
        })
        return runCatching { TuiJson.decodeFromJsonElement(TuiRead.serializer(), r["read"] ?: JsonObject(emptyMap())) }.getOrDefault(TuiRead())
    }

    override suspend fun readScreen(id: String, historyLines: Int): ScreenText {
        val r = if (historyLines > 0) read(id, "recent", historyLines) else read(id, "visible", 0)
        return ScreenText(r.text, !r.truncated)
    }

    override suspend fun readScreenStyled(id: String, historyLines: Int): ScreenText {
        val r = if (historyLines > 0) read(id, "recent", historyLines, ansi = true) else read(id, "visible", 0, ansi = true)
        return ScreenText(r.text, !r.truncated)
    }

    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult {
        // pane.send_input pastes the text (bracketed when the program asked for it) and then presses the keys, in one write.
        client.call("pane.send_input", buildJsonObject {
            put("pane_id", id); put("text", text)
            putJsonArray("keys") { add(JsonPrimitive("enter")) }
        })
        return SendResult.Sent
    }

    override suspend fun sendKeys(id: String, keys: List<String>) {
        client.call("pane.send_keys", buildJsonObject {
            put("pane_id", id)
            putJsonArray("keys") { keys.forEach { add(JsonPrimitive(it)) } }
        })
    }

    /**
     * The stop key, chosen the way herdr-core's `terminal.interrupt` does ("esc if it reports status, else ctrl+c"): an agent
     * that reports a status is stopped with Esc (Claude Code and Pi stop a turn on Esc), a plain shell gets Ctrl+C.
     */
    override suspend fun interrupt(id: String) {
        val reports = _agents.value.firstOrNull { it.id == id }?.let { it.app.isNotEmpty() || it.state != dev.dickey.herdroid.backend.AgentState.None } ?: false
        sendKeys(id, listOf(if (reports) "esc" else "ctrl+c"))
    }

    /** Reads the screen again at the moment of the tap, so the keys match the prompt that is there now (menus are walked with arrows, see [answerPrompt]). */
    override suspend fun approve(id: String) = answerPrompt(id, yes = true, strict = true)

    override suspend fun deny(id: String) = answerPrompt(id, yes = false, strict = true)

    /**
     * A new workspace (not focused) makes the pane. Then: a supported agent CLI goes through `agent.start` (args as a JSON list),
     * anything else is typed into the pane with every word quoted ([ShellQuote]); a shell is just the empty pane.
     */
    override suspend fun startAgent(spec: StartSpec): String {
        val w = spec.what
        if (w is StartWhat.Template) throw Unsupported("Templates are a herdr-core feature")
        val ws = client.call("workspace.create", buildJsonObject {
            put("focus", false)
            spec.cwd?.let { put("cwd", it) }
            spec.name?.let { put("label", it) }
        })
        val pane = ((ws["root_pane"] as? JsonObject)?.get("pane_id") as? JsonPrimitive)?.contentOrNull
            ?: throw RpcFailure("bad_response", "workspace.create returned no pane")
        try {
            when (w) {
                StartWhat.Shell, is StartWhat.Template -> Unit
                is StartWhat.Line -> type(pane, if (spec.path != null) "export PATH=" + ShellQuote.single(spec.path) + "; " + w.text else w.text)
                is StartWhat.Program ->
                    if (w.argv.firstOrNull() in TuiNames.KINDS) {
                        // agent.start takes no PATH: the pane's shell must already have the user's (node, bun, nvm), or "pi" is not found.
                        if (spec.path != null) type(pane, "export PATH=" + ShellQuote.single(spec.path))
                        client.call("agent.start", buildJsonObject {
                            put("name", spec.name?.takeIf(TuiNames::valid) ?: TuiNames.forKind(w.argv.first(), kotlin.random.Random.nextLong()))
                            put("kind", w.argv.first()); put("pane_id", pane)
                            putJsonArray("args") { w.argv.drop(1).forEach { add(JsonPrimitive(it)) } }
                        })
                    } else type(pane, ShellQuote.join(StartCommand.argv(w.argv, spec.path, spec.exe)))
            }
            if (w is StartWhat.Program) failIfNotFound(pane, w, spec)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { client.call("pane.close", buildJsonObject { put("pane_id", pane) }) } // do not leave an empty workspace behind
            throw e
        }
        return pane
    }

    /**
     * The pane's shell runs the program, so a missing one only shows as a line on the screen ("hermes: command not found"). Look
     * once, shortly after starting, so the person gets a clear message and the empty workspace is closed.
     */
    private suspend fun failIfNotFound(pane: String, w: StartWhat.Program, spec: StartSpec) {
        delay(1_500)
        val screen = runCatching { read(pane, "visible", 0).text }.getOrDefault("")
        val line = NotFoundOutput.find(screen, w.argv.first()) ?: return
        throw NotRunnable(w.argv.first(), spec.exe ?: spec.path.orEmpty().ifEmpty { "the shell's own PATH" }, 127, line)
    }

    private suspend fun type(pane: String, text: String) {
        client.call("pane.send_input", buildJsonObject {
            put("pane_id", pane); put("text", text)
            putJsonArray("keys") { add(JsonPrimitive("enter")) }
        })
    }

    /**
     * The name you type is the pane's label (free text: spaces, capitals, punctuation), which is what the list shows. For an agent the
     * TUI's own name is set too, in its strict form (`[a-z][a-z0-9_-]{0,31}`), so Herdr itself shows something close; that part is
     * best effort and never makes the rename fail.
     */
    override suspend fun rename(id: String, name: String) {
        client.call("pane.rename", buildJsonObject { put("pane_id", id); put("label", name) })
        val strict = dev.dickey.herdroid.backend.RenameRules.check(name, strict = true)
        val isAgent = _agents.value.firstOrNull { it.id == id }?.let { it.app.isNotEmpty() || it.state != dev.dickey.herdroid.backend.AgentState.None } ?: false
        if (isAgent && strict is dev.dickey.herdroid.backend.RenameRules.Result.Ok) {
            try { client.call("agent.rename", buildJsonObject { put("target", id); put("name", strict.name) }) } catch (e: RpcFailure) { /* best effort */ }
        }
        refreshQuietly()
    }

    /** A TUI pane that is closed is gone: removing is closing, and a pane already gone is not an error. */
    override suspend fun remove(id: String) {
        try { client.call("pane.close", buildJsonObject { put("pane_id", id) }) } catch (e: RpcFailure) { if (!e.kind.endsWith("not_found")) throw e }   // the real Herdr says "pane_not_found"
        refreshQuietly()
    }

    override suspend fun kill(id: String) {
        client.call("pane.close", buildJsonObject { put("pane_id", id) })
    }
}

/** Decodes a snapshot entry by entry: one agent with a shape this client does not know is skipped, not fatal. Null when unreadable as a whole. */
internal fun decodeSnapshot(el: JsonElement?): TuiSnapshot? {
    val obj = el as? JsonObject ?: return null
    fun <T> list(key: String, ser: kotlinx.serialization.KSerializer<T>): List<T> =
        (obj[key] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { runCatching { TuiJson.decodeFromJsonElement(ser, it) }.getOrNull() }
    return TuiSnapshot(
        version = (obj["version"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        workspaces = list("workspaces", TuiWorkspaceInfo.serializer()),
        tabs = list("tabs", TuiTabInfo.serializer()),
        panes = list("panes", TuiPaneInfo.serializer()),
        agents = list("agents", TuiAgentInfo.serializer()),
    )
}
