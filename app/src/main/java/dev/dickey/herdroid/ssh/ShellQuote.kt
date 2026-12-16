package dev.dickey.herdroid.ssh

/**
 * Quotes text so a shell reads it back as exactly one word. The same text must mean the same in sh, bash, zsh and fish, because the
 * server's login shell may be any of them. Fish also treats a backslash inside single quotes as an escape, so a backslash and a single
 * quote are never left inside '...': they are written as "\\" and "'" (double quotes) between the quoted runs.
 */
object ShellQuote {
    private val SAFE = Regex("[A-Za-z0-9_./:=@%+,-]+")

    fun single(s: String): String {
        if (s.isEmpty()) return "''"
        val out = StringBuilder()
        val run = StringBuilder()
        fun flush() { if (run.isNotEmpty()) { out.append('\'').append(run).append('\''); run.clear() } }
        for (c in s) when (c) {
            '\'' -> { flush(); out.append("\"'\"") }
            '\\' -> { flush(); out.append("\"\\\\\"") }
            else -> run.append(c)
        }
        flush()
        return out.toString()
    }

    /** Plain words stay readable; anything else is quoted. */
    fun word(s: String): String = if (SAFE.matches(s)) s else single(s)

    fun join(argv: List<String>): String = argv.joinToString(" ") { word(it) }
}
