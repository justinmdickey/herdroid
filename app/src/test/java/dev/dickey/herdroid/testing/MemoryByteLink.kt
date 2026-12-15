package dev.dickey.herdroid.testing

import dev.dickey.herdroid.backend.ByteLink
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * A client/server pair of byte streams in memory. Like a socket (and unlike a cancellable pipe), the client's read ends only
 * when data arrives or [close] is called; cancelling the caller does not end it. That is what proves close-on-cancel.
 */
class MemoryByteLink {
    private val toClient = Channel<ByteArray>(Channel.UNLIMITED)
    private val toServer = Channel<ByteArray>(Channel.UNLIMITED)
    private var pending: ByteArray? = null
    private var pendingAt = 0

    @Volatile var closed = false
    val resizes = mutableListOf<Pair<Int, Int>>()
    /** Everything the client wrote, in order. */
    val written = ByteArrayOutputStream()

    val client = object : ByteLink {
        override suspend fun read(buf: ByteArray): Int = withContext(NonCancellable) {
            val chunk = pending ?: toClient.receiveCatching().getOrNull() ?: return@withContext -1
            val at = if (pending != null) pendingAt else 0
            val n = minOf(buf.size, chunk.size - at)
            chunk.copyInto(buf, 0, at, at + n)
            if (at + n < chunk.size) { pending = chunk; pendingAt = at + n } else pending = null
            n
        }
        override suspend fun write(data: ByteArray) {
            if (closed) throw dev.dickey.herdroid.backend.LinkLost("closed")
            synchronized(written) { written.write(data) }; toServer.send(data)
        }
        override suspend fun resize(cols: Int, rows: Int) { resizes += cols to rows }
        override fun close() { closed = true; toClient.close(); toServer.close() }
    }

    suspend fun serverRead(): ByteArray? = toServer.receiveCatching().getOrNull()
    fun serverWrite(bytes: ByteArray) { toClient.trySend(bytes) }
    fun closeFromServer() { toClient.close() }
}
