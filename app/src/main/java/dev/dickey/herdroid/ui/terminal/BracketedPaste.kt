package dev.dickey.herdroid.ui.terminal

/**
 * Pasting into the live terminal. A program that asked for bracketed paste (DECSET 2004: shells, editors, agent CLIs) gets the text
 * between ESC[200~ and ESC[201~ so it stays one paste, blank lines and all, and is not run line by line. A program that did not ask
 * gets the plain text with line ends as Enter (CR), which is what a keyboard would have sent.
 */
object BracketedPaste {
    private const val START = "\u001b[200~"
    private const val END = "\u001b[201~"

    fun encode(text: String, bracketed: Boolean): ByteArray {
        val t = text.replace("\r\n", "\n").replace('\r', '\n')
        // Nothing inside may end the paste early.
        val safe = t.replace(END, "").replace(START, "")
        return if (bracketed) (START + safe + END).toByteArray() else safe.replace('\n', '\r').toByteArray()
    }

    /** Follows the program's output to know whether it has bracketed paste switched on. The last switch seen wins; a sequence split across two chunks is still found. */
    class Mode {
        @Volatile var on = false
            private set
        private var tail = ""

        fun feed(bytes: ByteArray) {
            val s = tail + String(bytes, Charsets.ISO_8859_1)
            val h = s.lastIndexOf("\u001b[?2004h"); val l = s.lastIndexOf("\u001b[?2004l")
            if (h >= 0 || l >= 0) on = h > l
            tail = s.takeLast(7)
        }
    }
}
