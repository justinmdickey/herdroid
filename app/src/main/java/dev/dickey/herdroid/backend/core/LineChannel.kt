package dev.dickey.herdroid.backend.core

/** One bidirectional stream of text lines: an SSH exec channel in the app, in-memory pipes in tests. */
interface LineChannel {
    /**
     * The next line without its newline, or null at end of stream. Throws when the link breaks.
     * Contract: [close] must make a blocked read return (null or throw) at once, and cancelling the caller must not leave a
     * read stuck forever. Callers also close the channel when they are cancelled.
     */
    suspend fun readLine(): String?

    suspend fun writeLine(line: String)

    fun close()
}

/** Opens a fresh connection to the server's core. The backend opens two: one for requests, one for events. */
fun interface CoreLinkOpener {
    suspend fun open(): LineChannel
}
