package dev.dickey.herdroid.backend.core

/** One bidirectional stream of text lines: an SSH exec channel in the app, in-memory pipes in tests. */
interface LineChannel {
    /** The next line without its newline, or null at end of stream. Throws when the link breaks. */
    suspend fun readLine(): String?

    suspend fun writeLine(line: String)

    fun close()
}

/** Opens a fresh connection to the server's core. The backend opens two: one for requests, one for events. */
fun interface CoreLinkOpener {
    suspend fun open(): LineChannel
}
