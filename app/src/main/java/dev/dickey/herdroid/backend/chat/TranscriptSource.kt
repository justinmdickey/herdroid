package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.backend.AgentProgram

/** Why the chat is not showing. */
enum class ChatStatus {
    /** First read not finished. */
    Loading,
    /** Items are good to draw (maybe none yet). */
    Ready,
    /** No parser for this program, no file found, the link failed, or the format drifted: the screen text shows instead. */
    Unavailable,
}

data class ChatSnapshot(
    val status: ChatStatus,
    val items: List<ChatItem> = emptyList(),
    /** Why [status] is Unavailable, in a word, for the parser report. */
    val reason: String? = null,
    val degraded: Boolean = false,
    val report: String = "",
    /** Ready with no items because this terminal's conversation has not written anything yet (older ones exist in the folder). */
    val newConversation: Boolean = false,
) {
    companion object { val LOADING = ChatSnapshot(ChatStatus.Loading) }
}

/**
 * Follows one agent's transcript file: finds it, reads the last couple of MB once, then only the bytes added since (by byte offset).
 * Pure over [exec] (runs a shell command on the machine and returns its output, or null when it cannot), so a fake serves the tests.
 * One instance per open agent screen; memory only, nothing is written to the phone.
 */
class TranscriptSource(
    private val program: AgentProgram?,
    private val cwd: String,
    private val sessionId: String?,
    private val exec: suspend (String) -> ByteArray?,
    /** When the terminal started (epoch ms, the machine's own clock). With no session id, only a transcript written since then is this conversation. */
    private val startedAtMs: Long? = null,
    /** Polls without growth before the file is looked up again (the session may have rotated to a new file). */
    private val relocateAfter: Int = 10,
) {
    private companion object { const val SKEW_SEC = 2L }

    private var ref: TranscriptRef? = null
    private var offset = -1L
    private var dropLeading = false
    private var parser: TranscriptParser? = null
    private val reducer = ChatReducer()
    private val health = ParseHealth()
    private var failures = 0
    private var idle = 0
    private var last: ChatSnapshot = ChatSnapshot.LOADING

    private var lastRows = 0

    private fun reset() { offset = -1; dropLeading = false; parser = null; reducer.clear(); health.reset(); lastRows = 0 }

    /** One round: locate if needed, read what is new, return the picture now. Never throws on a bad link or file. */
    suspend fun poll(): ChatSnapshot {
        if (!TranscriptParsers.supports(program)) return unavailable("no parser")
        var guard = 0
        while (true) {
            if (ref == null || idle >= relocateAfter) {
                val since = if (sessionId == null) startedAtMs?.let { it / 1000 - SKEW_SEC } else null
                val cmd = TranscriptLocator.command(program!!, cwd, sessionId, since) ?: return unavailable("cannot locate")
                val out = exec(cmd) ?: return failed()
                val found = TranscriptLocator.parse(String(out, Charsets.UTF_8).lines())
                idle = 0
                if (found == null) {
                    ref = null; reset()
                    // Older conversations exist here but none since this terminal started: it is a new conversation, not the old one.
                    if (since != null) {
                        val old = TranscriptLocator.command(program, cwd, null)?.let { exec(it) }?.let { TranscriptLocator.parse(String(it, Charsets.UTF_8).lines()) }
                        if (old != null) { last = ChatSnapshot(ChatStatus.Ready, newConversation = true); return last }
                    }
                    return unavailable("no transcript")
                }
                if (found.path != ref?.path || found.key != ref?.key) { reset() }
                ref = found
            }
            val r = ref!!
            val rows = TranscriptLocator.usesRows(program)
            val out = exec(if (rows) TranscriptLocator.rowsCommand(r, offset, program!!) else TranscriptLocator.readCommand(r.path, offset)) ?: return failed()
            failures = 0
            val chunk = TranscriptLocator.parseRead(out)
            if (chunk == null) {
                // "E": the file is gone or unreadable. Look again next time.
                ref = null; reset(); return unavailable("no transcript")
            }
            if (offset >= 0 && chunk.size < offset) { reset(); if (guard++ < 2) continue else return last }
            val grew = if (rows) consumeRows(chunk) else consume(chunk)
            idle = if (grew) 0 else idle + 1
            // A full chunk means more waits behind it: read on at once instead of in 2.5 s.
            if (chunk.bytes.size >= TranscriptLocator.CHUNK && guard++ < 5) continue
            return snapshot()
        }
    }

    private fun failed(): ChatSnapshot {
        failures++
        return if (failures >= 3) unavailable("link") else last
    }

    private fun unavailable(why: String): ChatSnapshot { last = ChatSnapshot(ChatStatus.Unavailable, reason = why); return last }

    /** Parses the complete lines in [c]; true when the file had anything new. */
    private fun consume(c: TranscriptLocator.Chunk): Boolean {
        val bytes = c.bytes
        val base = c.start
        if (offset < 0) { offset = c.start; dropLeading = c.start > 0 }
        if (bytes.isEmpty()) return false
        val lastNl = bytes.lastIndexOf('\n'.code.toByte())
        if (lastNl < 0) {
            // No line end in a full chunk: one line larger than the chunk. Skip it rather than stall.
            if (bytes.size >= TranscriptLocator.CHUNK) { offset = base + bytes.size; dropLeading = true; return true }
            return false   // a line still being written: wait for its end
        }
        var from = 0
        if (dropLeading) {
            from = bytes.indexOf('\n'.code.toByte()) + 1   // the first line is a partial one
            dropLeading = false
        }
        val text = String(bytes, from, lastNl + 1 - from, Charsets.UTF_8)
        var at = base + from
        val lines = text.split('\n')
        val sample = ArrayList<String>()
        val parsed = ArrayList<Pair<String, Long>>()
        for (i in 0 until lines.size - 1) {
            val l = lines[i]
            parsed += l to at
            at += l.toByteArray(Charsets.UTF_8).size + 1
            if (l.isNotBlank() && sample.size < 20) sample += l
        }
        if (parser == null) parser = TranscriptParsers.pick(program, sample)
        val p = parser
        for ((l, pos) in (p?.join(parsed) ?: parsed)) {
            if (l.isBlank()) continue
            if (p == null) continue
            val r = p.parse(l.trimEnd('\r'), pos)
            health.add(r)
            r.events.forEach(reducer::apply)
        }
        offset = base + lastNl + 1
        return true
    }

    /** Row mode: every line is a whole message row; the offset is the id of the last row seen. */
    private fun consumeRows(c: TranscriptLocator.Chunk): Boolean {
        if (offset < 0) offset = 0
        val lines = String(c.bytes, Charsets.UTF_8).lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return false
        // A database that rewrites rows in place (Crush) sends the same tail again until something changes: nothing to do then.
        val digest = lines.hashCode()
        if (digest == lastRows && c.lastRow == offset) return false
        lastRows = digest
        if (parser == null) parser = TranscriptParsers.pick(program, lines.take(20))
        val p = parser
        var at = 0L
        for (l in lines) {
            if (p != null) { val r = p.parse(l.trimEnd('\r'), at); health.add(r); r.events.forEach(reducer::apply) }
            at += l.length + 1
        }
        offset = maxOf(offset, c.lastRow)
        return true
    }

    private fun snapshot(): ChatSnapshot {
        val p = parser
        val rep = report()
        if (health.state() == Health.Degraded) { last = ChatSnapshot(ChatStatus.Unavailable, reason = "format", degraded = true, report = rep); return last }
        last = ChatSnapshot(ChatStatus.Ready, reducer.snapshot(), report = rep)
        return if (p == null && offset < 0) ChatSnapshot.LOADING else last
    }

    /** A line for Settings: parser, counts, and the names of record types it did not know. Never any content. */
    fun report(): String {
        val p = parser
        return (p?.let { it.program.label + " parser v" + it.version + " (" + it.basis.label + ")" } ?: "no parser") +
            ": " + health.lines + " lines, " + health.bad + " unreadable, " + health.conversation + " messages" +
            (if (health.unknownTypes.isNotEmpty()) ", unknown types: " + health.unknownTypes.joinToString(", ") else "") +
            ", " + health.state().name.lowercase()
    }
}

/** The last parser report, for Settings > Diagnostics. Counts and type names only, never content. */
object ChatReport {
    @Volatile var last: String = ""
}
