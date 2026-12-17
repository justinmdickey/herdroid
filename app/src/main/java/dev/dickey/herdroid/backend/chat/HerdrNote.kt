package dev.dickey.herdroid.backend.chat

/**
 * Text Herdr typed into a session for someone else: its own notices about helpers (`<hc>t3 build is blocked (permission). See: ...</hc>`)
 * and messages from other agents (`<hc from="t7 review">...</hc>`). Every program records it as if the user typed it.
 */
object HerdrNote {
    /** [line] is the one line shown; [detail] the whole text when the line does not say it all. */
    data class Line(val line: String, val detail: String? = null)

    private val OPEN = Regex("^<hc(\\s[^>]*)?>")
    private val TAG = Regex("<hc(?:\\s[^>]*)?>|</hc>")
    private val FROM = Regex("\\sfrom=\"([^\"]*)\"")
    private val NOTICE = Regex("^(\\S+)(?: (\\S+))? (is blocked|hit an error|exited)(?: \\(([^)]*)\\))?(.*)$", RegexOption.DOT_MATCHES_ALL)
    private val HINT = Regex("\\s*(?:See|Read): hc read \\S+\\s*$")
    private val SPACE = Regex("\\s+")
    private const val MAX_LINE = 200

    /** Null unless the whole of [text] is one `hc` element: a message that only mentions one is the user's. */
    fun of(text: String): Line? {
        val t = text.trim()
        val open = OPEN.find(t) ?: return null
        if (!t.endsWith("</hc>") || closesEarly(t)) return null
        val body = t.substring(open.range.last + 1, t.length - "</hc>".length).trim()
        if (body.isEmpty()) return null
        val from = FROM.find(open.value)?.groupValues?.get(1)
        return if (from != null) Line(name(from) + ": " + oneLine(body), body) else notice(body)
    }

    /** True when the first element ends before the end of the text: something else follows it. A tag quoted inside a message does not count. */
    private fun closesEarly(t: String): Boolean {
        var depth = 0
        for (m in TAG.findAll(t)) {
            depth += if (m.value == "</hc>") -1 else 1
            if (depth == 0) return m.range.last != t.lastIndex
        }
        return false
    }

    /** "t7 review" is the terminal's address and its name: people know the name. */
    private fun name(who: String): String = who.trim().substringAfter(' ').ifEmpty { "Another agent" }

    private fun oneLine(s: String): String = s.replace(SPACE, " ").let { if (it.length > MAX_LINE) it.take(MAX_LINE).trimEnd() + "…" else it }

    private fun notice(body: String): Line {
        val said = body.replace(HINT, "")
        val m = NOTICE.find(said) ?: return Line(oneLine(said), said)
        val (address, name, what, why, rest) = m.destructured
        val who = name.ifEmpty { address }
        val more = said.takeIf { rest.trim('.', ' ', '\n').isNotEmpty() }
        return when (what) {
            "is blocked" -> Line(who + when (why) { "permission" -> " needs approval"; "question" -> " has a question"; else -> " is waiting for you" }, more)
            "hit an error" -> Line(oneLine("$who hit an error$rest".trimEnd('.')), more)
            else -> Line(who + when { why == "exit 0" -> " finished"; why.startsWith("signal") -> " was stopped"; else -> " failed" + if (why.isEmpty()) "" else " ($why)" }, more)
        }
    }
}
