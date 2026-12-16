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
 * The Herdr TUI has no raw-stream API, so a live terminal is the TUI's own client: `herdr agent attach <target>` (or `terminal attach <terminal id>` for a plain shell) on an SSH
 * pseudo-terminal sized to the view. The PTY carries keys in, screen bytes out, and the SSH window-change request is the
 * resize. Detach is closing the channel (the client gets a hangup; its own key is prefix then q), the agent keeps running.
 */
object TuiAttach {
    /** Pane ids look like `w1:p2`, names like `reviewer`. Nothing else goes into a shell command line. */
    internal val SAFE_TARGET = Regex("[A-Za-z0-9][A-Za-z0-9:_.-]{0,63}")

    /** `agent attach` takes a pane or agent name but refuses a pane with no agent; `terminal attach` takes a terminal id (`term_…`). */
    fun command(target: String, terminal: Boolean = false): String {
        if (!SAFE_TARGET.matches(target) && !(terminal && SAFE_TERMINAL.matches(target))) throw Unsupported("Cannot attach to \"$target\"")
        return "sh -c 'PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; exec herdr ${if (terminal) "terminal" else "agent"} attach $target --takeover'"
    }

    internal val SAFE_TERMINAL = Regex("[A-Za-z0-9_-]{1,64}")

    suspend fun open(opener: PtyOpener, target: String, cols: Int, rows: Int, terminal: Boolean = false): TerminalSession =
        PtyTerminalSession(opener.open(command(target, terminal), cols, rows))
}

/**
 * The view-only live terminal: `herdr terminal session observe <pane> --cols N --rows M` (persistence-remote docs: observers
 * "watch the same terminal without taking input, resize, scroll, or takeover ownership"). The pane keeps the size the desktop
 * client gave it; the server paints it for this viewport. Output is newline-delimited JSON: `terminal.frame` records carry the ANSI
 * bytes base64 encoded (`bytes`), a `terminal.closed` record (with a `reason`) ends it.
 */
object TuiObserve {
    fun command(target: String, cols: Int, rows: Int): String {
        if (!TuiAttach.SAFE_TARGET.matches(target)) throw Unsupported("Cannot watch \"$target\"")
        return "sh -c 'PATH=\"\$HOME/.local/bin:\$HOME/.cargo/bin:/usr/local/bin:\$PATH\"; exec herdr terminal session observe $target --cols $cols --rows $rows'"
    }

    suspend fun open(opener: PtyOpener, target: String, cols: Int, rows: Int): TerminalSession = ObserveSession(opener, target, cols, rows)
}

/**
 * Observer stream as a [TerminalSession]. It cannot be resized, so [resize] starts a new observer at the new size (the first frame
 * of each is a full repaint). Typing is ignored: it is view only.
 */
class ObserveSession(private val opener: PtyOpener, private val target: String, cols: Int, rows: Int) : TerminalSession {
    @Volatile private var size = cols to rows
    @Volatile private var link: ByteLink? = null
    @Volatile private var restart = false
    private val closed = AtomicBoolean(false)
    @Volatile override var endReason: String? = null
        private set

    override val output: Flow<ByteArray> = flow {
        coroutineScope {
            val watcher = launch { try { awaitCancellation() } finally { closed.set(true); link?.close() } }
            try {
                while (!closed.get()) {
                    restart = false
                    val (c, r) = size
                    val l = opener.open(TuiObserve.command(target, c, r), c, r)
                    link = l
                    try {
                        val lines = JsonLines()
                        val buf = ByteArray(16 * 1024)
                        read@ while (true) {
                            val n = try { l.read(buf) } catch (e: LinkLost) { if (restart || closed.get()) -1 else throw e }
                            if (n < 0) break
                            for (rec in lines.feed(buf, n)) when (val ev = ObserveRecord.parse(rec)) {
                                is ObserveRecord.Frame -> emit(ev.bytes)
                                is ObserveRecord.Closed -> { endReason = ev.reason; return@coroutineScope }
                                null -> Unit
                            }
                        }
                    } finally { l.close(); if (link === l) link = null }
                    if (!restart) return@coroutineScope // the stream ended by itself
                }
            } finally { watcher.cancel() }
        }
    }

    override suspend fun write(bytes: ByteArray) {}

    override suspend fun resize(cols: Int, rows: Int) {
        if (closed.get() || size == cols to rows) return
        size = cols to rows; restart = true; link?.close()
    }

    override fun close() { closed.set(true); link?.close() }
}

/** Splits a byte stream into UTF-8 lines. */
internal class JsonLines {
    private val acc = java.io.ByteArrayOutputStream()
    fun feed(buf: ByteArray, n: Int): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until n) {
            if (buf[i] == '\n'.code.toByte()) { out += acc.toString(Charsets.UTF_8); acc.reset() } else acc.write(buf[i].toInt())
        }
        return out
    }
}

internal sealed interface ObserveRecord {
    class Frame(val bytes: ByteArray) : ObserveRecord
    class Closed(val reason: String?) : ObserveRecord

    companion object {
        fun parse(line: String): ObserveRecord? {
            val o = runCatching { TuiJson.parseToJsonElement(line) as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
            fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            return when (str("type")) {
                "terminal.frame" -> str("bytes")?.let { b -> runCatching { java.util.Base64.getDecoder().decode(b) }.getOrNull()?.let(::Frame) }
                "terminal.closed" -> Closed(str("reason"))
                else -> null
            }
        }
    }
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
