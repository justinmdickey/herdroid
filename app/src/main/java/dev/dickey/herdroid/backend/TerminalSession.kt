package dev.dickey.herdroid.backend

import kotlinx.coroutines.flow.Flow

/**
 * A raw byte stream to a remote program (an SSH exec channel in the app, in-memory pipes in tests).
 * Contract: [close] must make a blocked [read] return (-1 or throw) at once, and cancelling a caller must not leave a read
 * stuck: callers also close the link when they are cancelled.
 */
interface ByteLink {
    /** Reads up to [buf].size bytes; returns the count, or -1 at end of stream. Throws [LinkLost] when the link breaks. */
    suspend fun read(buf: ByteArray): Int

    suspend fun write(data: ByteArray)

    /** Ends what we send: the program on the machine sees end of input on its stdin. Links without a stdin ignore it. */
    fun endInput() {}

    /** Tells a pseudo-terminal behind the link its new size. Links without one ignore it. */
    suspend fun resize(cols: Int, rows: Int) {}

    fun close()
}

/** Opens a byte stream to `herdr-core connect` (no pseudo-terminal: framed mode is binary). */
fun interface ByteLinkOpener {
    suspend fun open(): ByteLink
}

/** Opens [command] on a pseudo-terminal of the given size. */
fun interface PtyOpener {
    suspend fun open(command: String, cols: Int, rows: Int): ByteLink
}

/**
 * A live view of one agent's terminal.
 *
 * [output] is the program's raw output (escape sequences included), first paint first. Collect it once: collecting starts the
 * read loop, cancelling the collector closes the stream. It completes when the program ends or [close] is called, and throws
 * [LinkLost] when the link breaks. [write] sends typed bytes; [resize] reports the viewer's size in cells.
 */
interface TerminalSession {
    val output: Flow<ByteArray>

    /** Why the stream ended when the server said so ("exited", "killed", ...); null while running or when we closed it. */
    val endReason: String?

    suspend fun write(bytes: ByteArray)

    suspend fun resize(cols: Int, rows: Int)

    /** Detaches. The agent keeps running. Safe to call twice and from any thread. */
    fun close()
}
