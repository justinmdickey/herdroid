package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.Agent
import dev.dickey.herdroid.backend.BackendKind
import dev.dickey.herdroid.backend.HerdrBackend
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.ScreenText
import dev.dickey.herdroid.backend.SendResult
import dev.dickey.herdroid.backend.ServerInfo
import dev.dickey.herdroid.backend.StartSpec
import dev.dickey.herdroid.backend.Unsupported
import kotlinx.coroutines.CompletableDeferred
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

/** Timings, injectable so tests run in virtual time. The server beats every 15 s; silence for [heartbeatTimeoutMs] means dead. */
data class CoreTiming(
    val heartbeatTimeoutMs: Long = 35_000,
    val pingEveryMs: Long = 30_000,
    val callTimeoutMs: Long = 20_000,
)

/**
 * herdr-core over two connections. A connection that has subscribed to events carries notifications only and ignores
 * input, so requests go over a second one. [machineId] tags the agents so the inbox can tell machines apart.
 */
class CoreBackend(
    private val machineId: String,
    private val opener: CoreLinkOpener,
    private val timing: CoreTiming = CoreTiming(),
) : HerdrBackend {
    override val kind = BackendKind.Core

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    override val agents: StateFlow<List<Agent>> = _agents.asStateFlow()
    private val _info = MutableStateFlow<ServerInfo?>(null)
    override val serverInfo: StateFlow<ServerInfo?> = _info.asStateFlow()
    private val _latency = MutableStateFlow<Long?>(null)
    override val latencyMs: StateFlow<Long?> = _latency.asStateFlow()

    private val table = TerminalTable()
    private val requests = CompletableDeferred<CoreClient>()

    override suspend fun run() {
        val reqChannel = opener.open()
        val req = CoreClient(reqChannel, timing.callTimeoutMs)
        var evChannel: LineChannel? = null
        try {
            coroutineScope {
                launch { req.pump() }
                val hello = handshake(req)
                requests.complete(req)
                _info.value = ServerInfo(hello.version, hello.core?.name.orEmpty(), hello.features.toSet())

                val ec = opener.open().also { evChannel = it }
                val ev = CoreClient(ec, timing.callTimeoutMs)
                launch { ev.pump() }
                handshake(ev)
                val snap = ev.callAs<SnapshotDto>("events.subscribe")
                table.reset(snap)
                publish()

                launch { pingLoop(req) }
                eventLoop(ev, req)
            }
        } finally {
            req.close()
            evChannel?.close()
            if (!requests.isCompleted) requests.completeExceptionally(LinkLost("closed"))
        }
    }

    private suspend fun handshake(c: CoreClient): HelloResult {
        val hello = c.callAs<HelloResult>("hello", buildJsonObject { put("generation", 1); put("framed", false) })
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
                "event" -> if (table.apply(n.params)) publish()
                "missed" -> {
                    val seq = (n.params["seq"] as? JsonPrimitive)?.content?.toLongOrNull() ?: table.seq
                    val ts = (n.params["terminals"] as? JsonArray)?.let {
                        CoreJson.decodeFromJsonElement(ListSerializer(TerminalDto.serializer()), it)
                    } ?: emptyList()
                    table.reset(SnapshotDto(seq, ts))
                    publish()
                }
                else -> Unit // heartbeat: its arrival is the signal
            }
        }
    }

    private suspend fun pingLoop(req: CoreClient) {
        while (true) {
            val t0 = System.nanoTime()
            req.call("server.status")
            _latency.value = (System.nanoTime() - t0) / 1_000_000
            delay(timing.pingEveryMs)
        }
    }

    private fun publish() { _agents.value = table.agents(machineId) }

    private suspend fun client(): CoreClient = requests.await()

    override suspend fun readScreen(id: String, historyLines: Int): ScreenText {
        val r = client().callAs<ReadDto>("terminal.read", buildJsonObject {
            put("terminal", id)
            if (historyLines > 0) put("lines", historyLines)
        })
        return ScreenText(r.text, r.complete)
    }

    override suspend fun sendText(id: String, text: String, force: Boolean): SendResult = try {
        client().call("terminal.send", buildJsonObject {
            put("terminal", id); put("text", text)
            if (force) put("force", true)
        })
        SendResult.Sent
    } catch (e: RpcFailure) {
        if (e.kind == "blocked") SendResult.Refused(e.hint.ifBlank { e.message.orEmpty() }) else throw e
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

    override suspend fun startAgent(spec: StartSpec): String {
        val r = client().callAs<RunDto>("terminal.run", buildJsonObject {
            put("line", spec.command)
            spec.name?.let { put("name", it) }
            spec.cwd?.let { put("cwd", it) }
        })
        return r.address
    }

    override suspend fun kill(id: String) {
        client().call("terminal.kill", buildJsonObject { put("terminal", id) })
    }
}
