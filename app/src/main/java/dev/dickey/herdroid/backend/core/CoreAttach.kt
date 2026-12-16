package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.ByteLink
import dev.dickey.herdroid.backend.ByteLinkOpener
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.TerminalSession
import dev.dickey.herdroid.backend.Unsupported
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `terminal.attach` over a framed herdr-core connection. Sequence, as the schema README describes it:
 * 1. plain mode: `hello` with `framed: true` (one JSON line each way); the connection is framed from the reply on;
 * 2. frame on channel 0 (DATA): the `terminal.attach` request with the viewer's cols/rows; the reply (DATA on channel 0)
 *    carries the stream `channel`;
 * 3. on that channel the core sends the first paint, then raw output; we send keys as DATA, RESIZE (u16 cols, u16 rows),
 *    FOCUS, CREDIT for the bytes consumed, and CLOSE to detach.
 */
object CoreAttach {
    /** herdr-core answers an attach only once the terminal has produced output; a program that never printed would leave the view on "Connecting…" for ever. */
    const val REPLY_TIMEOUT_MS = 12_000L

    suspend fun open(opener: ByteLinkOpener, terminal: String, cols: Int, rows: Int, dispatcher: CoroutineDispatcher = Dispatchers.IO, replyTimeoutMs: Long = REPLY_TIMEOUT_MS): TerminalSession {
        val link = opener.open()
        var ok = false
        try {
            return coroutineScope {
                // A blocked read ignores cancellation; closing the link is what ends it.
                val watcher = launch { try { awaitCancellation() } finally { if (!ok) link.close() } }
                val input = FrameInput(link)
                link.write((Wire.request(1, "hello", buildJsonObject { put("generation", 1); put("framed", true) }) + "\n").toByteArray())
                val helloLine = input.readLine() ?: throw LinkLost("connection closed")
                val hello = Wire.parse(helloLine) as? Incoming.Response ?: throw LinkLost("unexpected answer to hello")
                hello.error?.let { throw if (it.kind in REFUSED || it.code == -32601) Unsupported(it.message.ifBlank { "The server refused this client" }) else RpcFailure(it.kind, it.message, it.hint, it.code) }
                val gen = ((hello.result as? JsonObject)?.get("generation") as? JsonPrimitive)?.content?.toIntOrNull()
                if (gen != 1) throw Unsupported("server speaks protocol generation $gen")
                // A server that ignores `framed` would answer the attach with plain lines and the screen would never come up.
                val framed = ((hello.result as? JsonObject)?.get("framed") as? JsonPrimitive)?.content == "true"
                if (!framed) throw Unsupported("This server cannot stream the terminal")

                link.write(Frames.encode(0, FrameKind.DATA, attachRequest(2, terminal, cols, rows).toByteArray()))
                val early = ArrayList<Frame>()
                var channel = -1
                // A blocked read ignores cancellation: close the link when the time is up so the read ends.
                val timer = launch { delay(replyTimeoutMs); if (channel < 0) link.close() }
                while (channel < 0) {
                    val f = try { input.readFrame() } catch (e: LinkLost) { throw if (timer.isCompleted) silent() else e }
                        ?: throw (if (timer.isCompleted) silent() else LinkLost("connection closed"))
                    if (f.channel != 0 || f.kind != FrameKind.DATA) { early += f; continue }
                    val r = Wire.parse(f.payload.toString(Charsets.UTF_8)) as? Incoming.Response ?: continue
                    if (r.id != 2L) continue
                    r.error?.let { throw RpcFailure(it.kind, it.message, it.hint, it.code) }
                    channel = ((r.result as? JsonObject)?.get("channel") as? JsonPrimitive)?.content?.toIntOrNull() ?: throw LinkLost("attach reply without a channel")
                }
                timer.cancel()
                // Typing and focus claim the grid; say we are here.
                link.write(Frames.encode(channel, FrameKind.FOCUS, Frames.focusPayload(true)))
                ok = true
                watcher.cancel()
                FramedTerminalSession(link, input, channel, early, dispatcher)
            }
        } catch (e: Throwable) {
            if (!ok) link.close()
            throw e
        }
    }

    private fun silent() = RpcFailure("attach_timeout", "This terminal has not printed anything yet, so it cannot be shown. Press Enter in it from another device, or tap Reconnect.")

    /** Scrollback the server replays on attach (`terminal.attach` history, main screen only), so dragging up has more than what streamed since. */
    const val HISTORY_LINES = 2000

    private val REFUSED = setOf("unsupported_generation", "denied", "usage", "invalid_params", "method_not_found")

    /** The `terminal.attach` request line, public so tests pin its shape. */
    fun attachRequest(id: Long, terminal: String, cols: Int, rows: Int): String =
        Wire.request(id, "terminal.attach", buildJsonObject { put("terminal", terminal); put("cols", cols); put("rows", rows); put("history", HISTORY_LINES) })
}

internal class FramedTerminalSession(
    private val link: ByteLink,
    private val input: FrameInput,
    private val channel: Int,
    private val early: List<Frame>,
    dispatcher: CoroutineDispatcher,
) : TerminalSession {
    private val writeLock = Mutex()
    private val closed = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    @Volatile override var endReason: String? = null
        private set

    private suspend fun send(kind: Int, payload: ByteArray) = writeLock.withLock { link.write(Frames.encode(channel, kind, payload)) }

    override val output: Flow<ByteArray> = flow {
        coroutineScope {
            val watcher = launch { try { awaitCancellation() } finally { link.close() } }
            try {
                for (f in early) if (!handle(f) { emit(it) }) return@coroutineScope
                while (true) {
                    val f = input.readFrame() ?: break
                    if (!handle(f) { emit(it) }) break
                }
            } catch (e: LinkLost) {
                if (!closed.get()) throw e
            } finally {
                closed.set(true)
                watcher.cancel()
                link.close()
            }
        }
    }

    /** False when the stream is over. */
    private suspend fun handle(f: Frame, emit: suspend (ByteArray) -> Unit): Boolean {
        if (f.channel != channel) return true
        when (f.kind) {
            FrameKind.DATA -> {
                emit(f.payload)
                if (f.payload.isNotEmpty() && !closed.get()) send(FrameKind.CREDIT, Frames.creditPayload(f.payload.size))
            }
            FrameKind.CLOSE -> {
                endReason = runCatching {
                    CoreJson.parseToJsonElement(f.payload.toString(Charsets.UTF_8)).jsonObject["reason"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: endReason
                return false
            }
            else -> Unit // RESIZE / SIZE_CONTROL are only for observers and negotiated size control, neither of which we ask for
        }
        return true
    }

    override suspend fun write(bytes: ByteArray) {
        if (bytes.isEmpty() || closed.get()) return
        send(FrameKind.DATA, bytes)
    }

    override suspend fun resize(cols: Int, rows: Int) {
        if (closed.get()) return
        send(FrameKind.RESIZE, Frames.resizePayload(cols.coerceIn(1, 65535), rows.coerceIn(1, 65535)))
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) { link.close(); return }
        // Detach politely (CLOSE frame), but never wait long: closing the link is what really frees the channel.
        scope.launch(NonCancellable) {
            try { withTimeoutOrNull(500) { send(FrameKind.CLOSE, ByteArray(0)) } } finally { link.close() }
        }
    }
}
