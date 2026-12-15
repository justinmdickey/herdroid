package dev.dickey.herdroid.ssh

import com.jcraft.jsch.Channel
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.core.LineChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.OutputStream

/** Lines over an SSH stream-local channel. A blocked [readLine] returns (null) as soon as [close] disconnects the channel. */
internal class SocketLines(private val ch: Channel, private val reader: BufferedReader, private val out: OutputStream) : LineChannel {
    private val writeLock = Any()

    override suspend fun readLine(): String? = withContext(Dispatchers.IO) {
        try { reader.readLine() } catch (e: Exception) { if (ch.isClosed) null else throw LinkLost(e.message ?: "read failed", e) }
    }

    override suspend fun writeLine(line: String) = withContext(Dispatchers.IO) {
        try {
            synchronized(writeLock) { out.write((line + "\n").toByteArray(Charsets.UTF_8)); out.flush() }
        } catch (e: Exception) {
            throw LinkLost(e.message ?: "write failed", e)
        }
    }

    override fun close() { runCatching { ch.disconnect() } }
}
