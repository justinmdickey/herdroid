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
    /** `hello.keeps_running_after_logout` / `logout_linger_user`; null = the fields are left out. */
    var keepsRunning: Boolean? = null
    var lingerUser: String? = null
    /** What the framed-mode hello answers for `framed`. */
    var helloFramed: Boolean = true
    /** When set, `terminal.send` is held until this completes, like a core waiting out a desk draft. */
    var holdSend: CompletableDeferred<Unit>? = null
    /** When set, every request is held until it completes: a core that answers nothing. */
    var holdAll: CompletableDeferred<Unit>? = null
    /** `server.status` reports this as `pid` and `uptime_ms`; a `server.restart` gives the new core a different pid and no uptime. */
    var pid = 1000L
    var uptimeMs = 500L
    /** When set, `server.restart` answers with this error kind instead of stopping the core. */
    var restartRefused: String? = null
    /** When set, `server.restart` is held until it completes: the answer is lost or never comes. */
    var holdRestart: CompletableDeferred<Unit>? = null
    /** When true, the core goes away right after answering `server.restart` (its streams close). */
    var restartEnds = false
    /** Every request received: method to params, in order. */
    val calls = mutableListOf<Pair<String, JsonObject>>()
    var opens = 0
    val pipes = mutableListOf<MemoryPipe>()
    private val subscribers = mutableListOf<MemoryPipe>()
    var screen = "screen text"
    /** When set, `terminal.keys` answers the prompt: the screen becomes this. */
    var afterKeys: String? = null
    /** `templates.list` answers with these ({name, description, command}). */
    val templates = mutableListOf<JsonObject>()
    /** The machines `machine.list` reports (the shape `hc machine ls --json` prints); empty until one is added. */
    val machines = mutableListOf<JsonObject>()
    /** When set, `machine.list` answers with this error kind (an older core that has no machines). */
    var machineListError: String? = null
    /** When set, `terminal.run` answers with this error kind. */
    var runFailure: String? = null
    /** When set, `terminal.keep` answers with this error kind (the server refuses). */
    var keepError: String? = null
    /** When set, a terminal started by `terminal.run` is already finished with this exit code (a program that died at once). */
    var runExitCode: Int? = null
    private var nextAddress = 50

    /** The `herdr-app` document: its value (null = never written), version, and how often it was written. A write of an old version is a `conflict`, like the real core. */
    var doc: JsonElement? = null
    var docVersion = 0L
    var docWrites = 0
    /** When set, the next `doc.set` finds another client wrote first: [concurrentDoc] becomes the value at version + 1, and the write is refused as a conflict. */
    var concurrentDoc: JsonElement? = null
    /** Every `doc.set` is refused as a conflict: somebody else always writes first. */
    var alwaysConflict = false
    /** `doc.get` / `doc.set` answer this error kind (an older core: `needs_update`). */
    var docError: String? = null

    // ---- framed mode (terminal.attach) ----
    /** The error kind `terminal.attach` answers with, or null for success. */
    var attachError: String? = null
    /** Channel number the attach reply hands out. */
    var attachChannel = 7
    /** The first paint sent right after the reply. */
    var firstPaint = "PAINT".toByteArray()
    /** When true the server answers hello but never the attach request. */
    var stallAttach = false
    val byteLinks = mutableListOf<MemoryByteLink>()
    /** Plain-mode request lines received on byte links (hello), then decoded frames from the client. */
    val framedLines = mutableListOf<String>()
    val frames = java.util.Collections.synchronizedList(mutableListOf<dev.dickey.herdroid.backend.core.Frame>())

    val byteOpener = dev.dickey.herdroid.backend.ByteLinkOpener {
        val l = MemoryByteLink(); byteLinks += l
        scope.launch { serveFramed(l) }
        l.client
    }

    private suspend fun serveFramed(l: MemoryByteLink) {
        val inbox = ArrayDeque<Byte>()
        suspend fun fillMore(): Boolean { val c = l.serverRead() ?: return false; c.forEach { inbox.addLast(it) }; return true }
        suspend fun takeLine(): String? {
            while (true) {
                val i = inbox.indexOf('\n'.code.toByte())
                if (i >= 0) { val b = ByteArray(i) { inbox.removeFirst() }; inbox.removeFirst(); return String(b) }
                if (!fillMore()) return null
            }
        }
        suspend fun takeFrame(): dev.dickey.herdroid.backend.core.Frame? {
            while (inbox.size < 9) if (!fillMore()) return null
            val h = ByteArray(9) { inbox.elementAt(it) }
            val len = dev.dickey.herdroid.backend.core.Frames.readU32(h, 5).toInt()
            while (inbox.size < 9 + len) if (!fillMore()) return null
            repeat(9) { inbox.removeFirst() }
            return dev.dickey.herdroid.backend.core.Frame(dev.dickey.herdroid.backend.core.Frames.readU32(h, 0).toInt(), h[4].toInt() and 0xff, ByteArray(len) { inbox.removeFirst() })
        }
        fun reply(id: JsonElement, result: JsonElement?, errKind: String?): String = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id)
            if (errKind != null) put("error", buildJsonObject { put("code", -32000); put("message", errKind); put("data", buildJsonObject { put("kind", errKind); put("hint", "h") }) })
            else put("result", result!!)
        }.toString()
        val hello = takeLine() ?: return
        framedLines += hello
        val hid = CoreJson.parseToJsonElement(hello).jsonObject["id"]!!
        if (refuseHello != null) { l.serverWrite((reply(hid, null, refuseHello) + "\n").toByteArray()); return }
        l.serverWrite((reply(hid, buildJsonObject { put("generation", 1); put("version", "0.4.0"); put("framed", helloFramed); put("features", JsonArray(emptyList())) }, null) + "\n").toByteArray())
        while (true) {
            val f = takeFrame() ?: return
            frames += f
            if (f.channel == 0 && f.kind == 0) {
                val req = CoreJson.parseToJsonElement(f.payload.toString(Charsets.UTF_8)).jsonObject
                calls += req["method"]!!.jsonPrimitive.content to (req["params"] as JsonObject)
                if (stallAttach) continue
                val body = if (attachError != null) reply(req["id"]!!, null, attachError)
                else reply(req["id"]!!, buildJsonObject { put("channel", attachChannel); put("terminal", Fixtures.working()); put("resize_notifications", false); put("automatic_input", false); put("size_control", false) }, null)
                l.serverWrite(dev.dickey.herdroid.backend.core.Frames.encode(0, 0, body.toByteArray()))
                if (attachError == null) l.serverWrite(dev.dickey.herdroid.backend.core.Frames.encode(attachChannel, 0, firstPaint))
            }
            if (f.kind == 2 && f.channel == attachChannel) { l.serverWrite(dev.dickey.herdroid.backend.core.Frames.encode(attachChannel, 2, "{}".toByteArray())); l.closeFromServer(); return }
        }
    }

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
            holdAll?.await()
            p.serverWrite(respond(p, id, method, params))
            if (method == "server.restart" && restartEnds) p.closeFromServer()
        }
    }

    private suspend fun respond(p: MemoryPipe, id: JsonElement, method: String, params: JsonObject): String {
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
                keepsRunning?.let { put("keeps_running_after_logout", it) }
                lingerUser?.let { put("logout_linger_user", it) }
            })
            "events.subscribe" -> { subscribers += p; ok(buildJsonObject { put("seq", seq); put("terminals", JsonArray(terminals.values.toList())) }) }
            "terminal.list" -> ok(buildJsonObject { put("terminals", JsonArray(terminals.values.toList())); put("hidden_finished", 0) })
            "server.status" -> ok(buildJsonObject { put("pid", pid); put("uptime_ms", uptimeMs) })
            "server.restart" -> {
                restartRefused?.let { return err(it, "restart refused: $it") }
                holdRestart?.await()
                pid++; uptimeMs = 0
                ok(buildJsonObject { put("stopped", true) })
            }
            "terminal.read" -> ok(buildJsonObject { put("text", screen); put("complete", true); put("how", "screen") })
            "terminal.send" -> {
                val t = terminals[params["terminal"]!!.jsonPrimitive.content] ?: return err("not_found", "no terminal")
                val blocked = t["status"]?.jsonObject?.get("state")?.jsonPrimitive?.contentOrNull == "blocked"
                val force = params["force"]?.jsonPrimitive?.boolean == true
                if (blocked && !force) err("blocked", "terminal is blocked on a prompt") else ok(buildJsonObject { put("turn", 1) })
            }
            "terminal.keys" -> { afterKeys?.let { screen = it }; ok(buildJsonObject { put("turn", 1) }) }
            "terminal.interrupt" -> ok(buildJsonObject { put("key", "ctrl+c"); put("outcome", "sent") })
            "terminal.run" -> {
                val addr = "t${nextAddress++}"
                runFailure?.let { return err(it, "run refused: $it") }
                val argv = params["argv"] as? JsonArray
                val name = params["name"]?.jsonPrimitive?.contentOrNull
                val rec = buildJsonObject {
                    put("address", addr); name?.let { put("name", it) }; put("state", "live"); put("title", ""); put("cwd", params["cwd"]?.jsonPrimitive?.contentOrNull ?: "/")
                    put("reported", false); put("labels", (params["labels"] as? JsonObject) ?: JsonObject(emptyMap())); put("records", JsonObject(emptyMap()))
                    put("argv", argv ?: JsonArray(emptyList()))
                }
                terminals[addr] = runExitCode?.let { code -> JsonObject(rec.toMutableMap().also { it["state"] = JsonPrimitive("finished"); it["exit_code"] = JsonPrimitive(code) }) } ?: rec
                ok(rec)
            }
            "doc.get" -> docError?.let { err(it, "doc refused: $it") } ?: ok(buildJsonObject { put("value", doc ?: kotlinx.serialization.json.JsonNull); put("version", docVersion) })
            "doc.set" -> {
                if (docError != null) return err(docError!!, "doc refused")
                val sent = params["version"]!!.jsonPrimitive.content.toLong()
                concurrentDoc?.let { doc = it; docVersion++; concurrentDoc = null }
                if (alwaysConflict || sent != docVersion) err("conflict", "version moved")
                else { doc = params["value"]; docVersion++; docWrites++; ok(buildJsonObject { put("version", docVersion) }) }
            }
            "templates.list" -> ok(buildJsonObject { put("templates", JsonArray(templates)) })
            "machine.list" -> machineListError?.let { err(it, "machines refused: $it") } ?: ok(buildJsonObject { put("machines", JsonArray(machines)) })
            "terminal.keep" -> {
                val a = params["terminal"]!!.jsonPrimitive.content
                val t = terminals[a] ?: return err("not_found", "no terminal")
                keepError?.let { return err(it, "keep refused: $it") }
                val want = params["keep"]?.jsonPrimitive?.boolean ?: return err("invalid_params", "keep missing")
                val upd = JsonObject(t.toMutableMap().also { it["keep"] = JsonPrimitive(want) })
                terminals[a] = upd
                ok(upd)
            }
            "terminal.label" -> {
                val a = params["terminal"]!!.jsonPrimitive.content
                val t = terminals[a] ?: return err("not_found", "no terminal")
                val labels = ((t["labels"] as? JsonObject) ?: JsonObject(emptyMap())).toMutableMap()
                (params["labels"] as JsonObject).forEach { (k, v) -> if (v.jsonPrimitive.content.isEmpty()) labels.remove(k) else labels[k] = v }
                val upd = JsonObject(t.toMutableMap().also { it["labels"] = JsonObject(labels) })
                terminals[a] = upd
                ok(upd)
            }
            "terminal.rm" -> {
                val a = params["terminal"]!!.jsonPrimitive.content
                val t = terminals[a] ?: return err("not_found", "no terminal")
                if (t["state"]?.jsonPrimitive?.contentOrNull == "live") err("live", "$a is still running")
                else { terminals.remove(a); ok(buildJsonObject { put("removed", a) }) }
            }
            "terminal.kill" -> {
                val a = params["terminal"]!!.jsonPrimitive.content
                val t = terminals[a] ?: return err("not_found", "no terminal")
                // The real core keeps a killed terminal as `finished` until it is removed.
                val dead = JsonObject(t.toMutableMap().also { it["state"] = JsonPrimitive("finished") })
                terminals[a] = dead; ok(dead)
            }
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
