package dev.dickey.herdroid.testing

import dev.dickey.herdroid.backend.core.CoreJson
import dev.dickey.herdroid.backend.core.CoreLinkOpener
import dev.dickey.herdroid.backend.core.LineChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A client/server pair of line streams in memory: what an SSH exec channel is in the app. */
class MemoryPipe {
    private val toClient = Channel<String>(Channel.UNLIMITED)
    private val toServer = Channel<String>(Channel.UNLIMITED)

    @Volatile var closed = false

    /**
     * Like a socket read: it ends only when data arrives or the channel is closed, and cancelling the caller does NOT end it.
     * (A cancellable in-memory pipe hid the bug where a cancelled backend never closed its SSH channels.)
     */
    val client = object : LineChannel {
        override suspend fun readLine(): String? = withContext(NonCancellable) { toClient.receiveCatching().getOrNull() }
        override suspend fun writeLine(line: String) { toServer.send(line) }
        override fun close() { closed = true; toClient.close(); toServer.close() }
    }
    suspend fun serverRead(): String? = toServer.receiveCatching().getOrNull()
    fun serverWrite(line: String) { toClient.trySend(line) }
    fun closeFromServer() { toClient.close() }
}

/**
 * A herdr-core stand-in speaking JSON-RPC 2.0 lines, driven by fixtures taken from the schema README (hello, events.subscribe,
 * terminal.list/read/send/keys, the event, heartbeat and missed notifications). Like the real core, a connection that has
 * subscribed carries notifications only and ignores input.
 */
class FakeCoreServer(private val scope: CoroutineScope) {
    val terminals = LinkedHashMap<String, JsonObject>()
    var seq = 0L
    /** The real core refuses a hello for another generation with an error (kind unsupported_generation), it does not answer. */
    var refuseHello: String? = null
    /** When set, `terminal.send` is held until this completes, like a core waiting out a desk draft. */
    var holdSend: CompletableDeferred<Unit>? = null
    /** Every request received: method to params, in order. */
    val calls = mutableListOf<Pair<String, JsonObject>>()
    var opens = 0
    val pipes = mutableListOf<MemoryPipe>()
    private val subscribers = mutableListOf<MemoryPipe>()
    var screen = "screen text"

    val opener = CoreLinkOpener {
        opens++
        val p = MemoryPipe(); pipes += p
        scope.launch { serve(p) }
        p.client
    }

    private suspend fun serve(p: MemoryPipe) {
        while (true) {
            val line = p.serverRead() ?: return
            if (p in subscribers) continue // notifications only: input is ignored
            val req = CoreJson.parseToJsonElement(line).jsonObject
            val id = req["id"]!!
            val method = req["method"]!!.jsonPrimitive.content
            val params = req["params"] as? JsonObject ?: JsonObject(emptyMap())
            calls += method to params
            if (method == "terminal.send") holdSend?.await()
            p.serverWrite(respond(p, id, method, params))
        }
    }

    private fun respond(p: MemoryPipe, id: JsonElement, method: String, params: JsonObject): String {
        fun ok(result: JsonElement) = buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) }.toString()
        fun err(kind: String, msg: String, code: Int = -32000) = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id)
            put("error", buildJsonObject { put("code", code); put("message", msg); put("data", buildJsonObject { put("kind", kind); put("hint", "hint for $kind") }) })
        }.toString()
        return when (method) {
            "hello" -> if (refuseHello != null) err(refuseHello!!, "protocol generation not supported") else ok(buildJsonObject {
                put("generation", 1); put("version", "0.4.0"); put("framed", false)
                put("features", JsonArray(listOf(JsonPrimitive("size_control"))))
                put("core", buildJsonObject { put("id", "core1"); put("name", "box") })
            })
            "events.subscribe" -> { subscribers += p; ok(buildJsonObject { put("seq", seq); put("terminals", JsonArray(terminals.values.toList())) }) }
            "terminal.list" -> ok(buildJsonObject { put("terminals", JsonArray(terminals.values.toList())); put("hidden_finished", 0) })
            "server.status" -> ok(buildJsonObject { })
            "terminal.read" -> ok(buildJsonObject { put("text", screen); put("complete", true); put("how", "screen") })
            "terminal.send" -> {
                val t = terminals[params["terminal"]!!.jsonPrimitive.content] ?: return err("not_found", "no terminal")
                val blocked = t["status"]?.jsonObject?.get("state")?.jsonPrimitive?.contentOrNull == "blocked"
                val force = params["force"]?.jsonPrimitive?.boolean == true
                if (blocked && !force) err("blocked", "terminal is blocked on a prompt") else ok(buildJsonObject { put("turn", 1) })
            }
            "terminal.keys" -> ok(buildJsonObject { put("turn", 1) })
            "terminal.interrupt" -> ok(buildJsonObject { put("key", "ctrl+c"); put("outcome", "sent") })
            "terminal.kill" -> ok(terminals.remove(params["terminal"]!!.jsonPrimitive.content) ?: JsonObject(emptyMap()))
            else -> err("invalid_params", "unknown method $method", -32601)
        }
    }

    fun add(terminal: JsonObject) { terminals[terminal["address"]!!.jsonPrimitive.content] = terminal }

    private fun notify(method: String, params: JsonObject) {
        val line = buildJsonObject { put("jsonrpc", "2.0"); put("method", method); put("params", params) }.toString()
        subscribers.forEach { it.serverWrite(line) }
    }

    /** Pushes an event to subscribers with the next seq (or [atSeq] to send a stale one on purpose). */
    fun event(type: String, terminal: String?, data: JsonObject, atSeq: Long? = null) {
        val s = atSeq ?: ++seq
        notify("event", buildJsonObject { put("seq", s); put("type", type); terminal?.let { put("terminal", it) }; put("data", data) })
    }

    fun heartbeat() = notify("heartbeat", buildJsonObject { put("seq", seq) })

    /** The server fell behind for this subscriber: a fresh snapshot instead of the events. */
    fun missed(newSeq: Long, list: List<JsonObject>) {
        seq = newSeq
        notify("missed", buildJsonObject { put("seq", newSeq); put("terminals", JsonArray(list)) })
    }

    fun dropAll() { pipes.forEach { it.closeFromServer() } }
}
