package dev.dickey.herdroid.backend.core

import dev.dickey.herdroid.backend.CallTimeout
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * One JSON-RPC connection. [pump] reads lines for the life of the connection (run it in a child coroutine);
 * [call] sends a request and waits for its answer. Notifications arrive on [notes]. When the stream ends or breaks,
 * every waiting call fails with [LinkLost] and [notes] closes with it. A call that gets no answer in time fails with
 * [CallTimeout], not [LinkLost]: the link is not proven dead and the request may still be running on the server.
 */
class CoreClient(private val channel: LineChannel, val callTimeoutMs: Long = 20_000) {
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    val notes = Channel<Notification>(Channel.UNLIMITED)

    @Volatile private var dead: LinkLost? = null

    suspend fun pump() {
        val lost: LinkLost = try {
            while (true) {
                val line = channel.readLine() ?: break
                when (val msg = Wire.parse(line)) {
                    is Incoming.Response -> pending.remove(msg.id)?.let { d ->
                        if (msg.error != null) d.completeExceptionally(RpcFailure(msg.error.kind, msg.error.message, msg.error.hint, msg.error.code))
                        else d.complete(msg.result ?: kotlinx.serialization.json.JsonNull)
                    }
                    is Incoming.Note -> notes.trySend(msg.notification)
                    Incoming.Ignored -> Unit
                }
            }
            LinkLost("connection closed")
        } catch (e: CancellationException) {
            fail(LinkLost("cancelled"))
            throw e
        } catch (e: Throwable) {
            LinkLost(e.message ?: "connection broke", e)
        }
        fail(lost)
        throw lost
    }

    private fun fail(lost: LinkLost) {
        dead = lost
        notes.close(lost)
        val all = pending.keys.toList()
        for (id in all) pending.remove(id)?.completeExceptionally(lost)
    }

    suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = callTimeoutMs): JsonElement {
        dead?.let { throw it }
        val id = nextId.getAndIncrement()
        val d = CompletableDeferred<JsonElement>()
        pending[id] = d
        try {
            channel.writeLine(Wire.request(id, method, params))
        } catch (e: CancellationException) {
            pending.remove(id); throw e
        } catch (e: Throwable) {
            pending.remove(id)
            throw LinkLost(e.message ?: "write failed", e)
        }
        return try {
            withTimeout(timeoutMs) { d.await() }
        } catch (e: TimeoutCancellationException) {
            pending.remove(id)
            throw CallTimeout("No answer to $method in ${timeoutMs / 1000} s")
        }
    }

    suspend inline fun <reified T> callAs(method: String, params: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = callTimeoutMs): T =
        CoreJson.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), call(method, params, timeoutMs))

    fun close() = channel.close()
}
