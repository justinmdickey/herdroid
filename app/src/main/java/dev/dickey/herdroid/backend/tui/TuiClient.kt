package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.RpcFailure
import dev.dickey.herdroid.backend.core.LineChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Opens a fresh connection to the Herdr TUI's API socket (through SSH). Each request, and the event stream, gets its own. */
fun interface TuiLinkOpener {
    suspend fun open(): LineChannel
}

/** A request got no answer in time. Not a lost link: each request has its own connection, so the next one may work. */
const val TIMEOUT = "timeout"

/**
 * Request/response over the TUI socket, one connection per request. A blocking read cannot be cancelled, so two helpers close
 * the channel from outside: a watchdog when the answer is late (-> [RpcFailure] "timeout", not [LinkLost]) and a child that
 * closes it when the caller is cancelled (so a cancelled backend never leaks its SSH channel).
 */
class TuiClient(private val opener: TuiLinkOpener, private val callTimeoutMs: Long = 20_000) {
    private val nextId = AtomicLong(1)

    fun newId(prefix: String = "req"): String = "${prefix}_${nextId.getAndIncrement()}"

    /** The `result` object of a successful call. Throws [RpcFailure] for an error response or a timeout, [LinkLost] for a broken link. */
    suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap())): JsonObject {
        val ch = opener.open()
        val id = newId()
        val timedOut = AtomicBoolean(false)
        try {
            return coroutineScope {
                val dog: Job = launch { delay(callTimeoutMs); timedOut.set(true); ch.close() }
                val closer: Job = launch { try { awaitCancellation() } finally { ch.close() } }
                try {
                    ch.writeLine(TuiWire.request(id, method, params))
                    var result: JsonObject? = null
                    while (result == null) {
                        val line = ch.readLine() ?: if (timedOut.get()) throw RpcFailure(TIMEOUT, "No answer to $method") else throw LinkLost("socket closed during $method")
                        val msg = TuiWire.parse(line)
                        if (msg is TuiIncoming.Response && (msg.id == id || msg.id.isEmpty())) {
                            msg.error?.let { throw RpcFailure(it.code, it.message.ifBlank { it.code }) }
                            result = msg.result ?: JsonObject(emptyMap())
                        }
                    }
                    result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkLost) {
                    if (timedOut.get()) throw RpcFailure(TIMEOUT, "No answer to $method") else throw e
                } catch (e: RpcFailure) {
                    throw e
                } catch (e: Exception) {
                    if (timedOut.get()) throw RpcFailure(TIMEOUT, "No answer to $method") else throw LinkLost(e.message ?: "$method failed", e)
                } finally {
                    dog.cancel(); closer.cancel()
                }
            }
        } finally {
            ch.close()
        }
    }
}
