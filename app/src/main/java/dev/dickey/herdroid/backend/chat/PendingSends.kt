package dev.dickey.herdroid.backend.chat

import dev.dickey.herdroid.attach.Attachment

/** A message sent from this phone that the transcript does not have yet. [known] = the user messages the chat already had when it was sent. */
data class PendingSend(val id: Int, val text: String, internal val known: Set<String>, /** Sent into a question ("Send anyway"): most programs do not keep such an answer as a message, so it is not waited for long. */ val answer: Boolean = false, /** When the server took it; null while the send is in flight. */ val sentAtMs: Long? = null)

/**
 * The messages on their way into the transcript, oldest first. Each real message replaces at most one of them and each of them at most one
 * real message, so a text sent twice shows twice and never three times. Pure: every change gives a new value.
 */
data class PendingSends(
    val list: List<PendingSend> = emptyList(),
    /** Real messages that already replaced one. */
    private val used: Set<String> = emptySet(),
    private val nextId: Int = 1,
    /** Since when the agent is not busy, null while it is. */
    private val quietSinceMs: Long? = null,
) {
    /** Adds [text] as being sent; its id is the last one in the [list]. */
    fun start(text: String, items: List<ChatItem>, answer: Boolean = false): PendingSends =
        copy(list = list + PendingSend(nextId, text, items.filterIsInstance<UserMsg>().mapTo(HashSet()) { it.id }, answer), nextId = nextId + 1)

    /** The server took it. */
    fun sent(id: Int, nowMs: Long): PendingSends = copy(list = list.map { if (it.id == id) it.copy(sentAtMs = nowMs) else it })

    /** The send failed: the reply box still holds the text and says why, so the bubble goes. */
    fun failed(id: Int): PendingSends = copy(list = list.filterNot { it.id == id })

    /**
     * What is left after a read of the transcript: those with a real message now are gone, and so are those it never showed. A [busy]
     * agent (working, or waiting on you) queues a message until it has time, so the clock of [LINGER_MS] runs only while it is not; [MAX_MS] is
     * the end in any case.
     */
    fun settle(items: List<ChatItem>, nowMs: Long, busy: Boolean): PendingSends {
        val quiet = if (busy) null else quietSinceMs ?: nowMs
        if (list.isEmpty()) return if (quiet == quietSinceMs && used.isEmpty()) this else copy(used = emptySet(), quietSinceMs = quiet)
        val taken = HashSet(used)
        val users = items.filterIsInstance<UserMsg>()
        val left = list.filter { p ->
            val real = users.firstOrNull { it.id !in p.known && it.id !in taken && same(p.text, it) }
            if (real != null) { taken += real.id; return@filter false }
            val at = p.sentAtMs ?: return@filter true
            val from = if (p.answer) at else quiet?.let { maxOf(at, it) }
            nowMs - at < MAX_MS && (from == null || nowMs - from < LINGER_MS)
        }
        return copy(list = left, used = taken, quietSinceMs = quiet)
    }

    companion object {
        const val LINGER_MS = 30_000L
        const val MAX_MS = 10 * 60_000L

        private val UPLOAD = Regex("\\S*" + Regex.escape(Attachment.DIR) + "/\\S+")
        private val MARK = Regex("\\[Image[^\\]]*]")
        private val PASTED = Regex("\\[Pasted [^\\]]*]")

        /** The words alone: programs change spaces and line ends, and turn the path of an uploaded picture into "[Image #1]". */
        private fun words(s: String): String = s.replace(UPLOAD, "").replace(MARK, "").filterNot { it.isWhitespace() }

        /** True when [m] is the message sent as [text]. A long text can be kept as "[Pasted text #1 +20 lines]": what stands around that must fit. */
        fun same(text: String, m: UserMsg): Boolean {
            val sent = words(text)
            if (sent == words(m.text)) return true
            if (!PASTED.containsMatchIn(m.text)) return false
            val around = m.text.split(PASTED).map(::words)
            return sent.length >= around.sumOf { it.length } && sent.startsWith(around.first()) && sent.endsWith(around.last())
        }
    }
}
