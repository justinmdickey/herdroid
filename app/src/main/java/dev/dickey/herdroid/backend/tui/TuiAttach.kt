package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.ByteLink
import dev.dickey.herdroid.backend.LinkLost
import dev.dickey.herdroid.backend.PtyOpener
import dev.dickey.herdroid.backend.TerminalSession
import dev.dickey.herdroid.backend.Unsupported
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Herdr TUI has no raw-stream API, so a live terminal is the TUI's own client: `herdr agent attach <target>` on an SSH
 * pseudo-terminal sized to the view. The PTY carries keys in, screen bytes out, and the SSH window-change request is the
 * resize. Detach is closing the channel (the client gets a hangup; its own key is prefix then q), the agent keeps running.
 */
object TuiAttach {
    /** Pane ids look like `w1:p2`, names like `reviewer`. Nothing else goes into a shell command line. */
    private val SAFE_TARGET = Regex("[A-Za-z0-9][A-Za-z0-9:_.-]{0,63}")

    fun command(target: String): String {
        if (!SAFE_TARGET.matches(target)) throw Unsupported("Cannot attach to \"$target\"")
        return "sh -c 'PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; exec herdr agent attach $target --takeover'"
    }

    suspend fun open(opener: PtyOpener, target: String, cols: Int, rows: Int): TerminalSession =
        PtyTerminalSession(opener.open(command(target), cols, rows))
}

/** A byte link used as a terminal as-is: everything read is output, everything written is input. */
class PtyTerminalSession(private val link: ByteLink) : TerminalSession {
    private val closed = AtomicBoolean(false)
    override val endReason: String? get() = null

    override val output: Flow<ByteArray> = flow {
        coroutineScope {
            val watcher = launch { try { awaitCancellation() } finally { link.close() } }
            val buf = ByteArray(16 * 1024)
            try {
                while (true) {
                    val n = link.read(buf)
                    if (n < 0) break
                    if (n > 0) emit(buf.copyOf(n))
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

    override suspend fun write(bytes: ByteArray) { if (bytes.isNotEmpty() && !closed.get()) link.write(bytes) }

    override suspend fun resize(cols: Int, rows: Int) { if (!closed.get()) link.resize(cols, rows) }

    override fun close() { closed.set(true); link.close() }
}
