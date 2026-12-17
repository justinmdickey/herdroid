package dev.dickey.herdroid.ui.links

import dev.dickey.herdroid.backend.AgentRef
import dev.dickey.herdroid.backend.AgentRow
import dev.dickey.herdroid.backend.CombinedBackend

/** Something in a text that can be tapped: the characters from [start] until [end]. */
sealed interface FoundLink {
    val start: Int
    val end: Int

    /** [unsure]: the address may be cut off, or the text around it plays tricks, so ask before opening. */
    data class Web(override val start: Int, override val end: Int, val address: WebAddress, val unsure: Boolean = false) : FoundLink
    data class Terminal(override val start: Int, override val end: Int, val ref: AgentRef) : FoundLink
}

/**
 * The terminal addresses that lead somewhere from one agent's output: `t7` is a terminal of the same machine, `box/t7` one of the machine
 * called box. Only agents in the list are here. Two machines with one name are left out: the name does not say which is meant.
 */
data class AgentAddresses(private val own: Map<String, AgentRef>, private val machines: Map<String, Map<String, AgentRef>>) {
    val isEmpty: Boolean get() = own.isEmpty() && machines.isEmpty()
    val names: Set<String> get() = machines.keys
    fun local(id: String): AgentRef? = own[id]
    fun on(machine: String, id: String): AgentRef? = machines[machine]?.get(id)

    companion object {
        val NONE = AgentAddresses(emptyMap(), emptyMap())
        private val ID = Regex("t[1-9]\\d{0,8}")

        /** [self] is the agent whose output it is; it does not link to itself. */
        fun of(rows: List<AgentRow>, self: AgentRef?): AgentAddresses {
            fun ids(of: List<AgentRow>) = of.filter { it.ref != self }.map { it.agent.id.removePrefix(CombinedBackend.CORE) to it.ref }.filter { ID.matches(it.first) }.toMap()
            return AgentAddresses(
                own = ids(rows.filter { it.ref.machineId == self?.machineId }),
                machines = rows.groupBy { it.machineName }.filter { (name, of) -> name.isNotBlank() && of.distinctBy { it.ref.machineId }.size == 1 }
                    .mapValues { ids(it.value) }.filterValues { it.isNotEmpty() },
            )
        }
    }
}

/**
 * Finds web addresses and terminal addresses in plain text. Every character is looked at a fixed number of times, so a line of any
 * length stays fast. The text comes from programs and may be hostile: what it finds is checked by [WebAddress.parse].
 */
object LinkFinder {
    /** Longer than this is not an address somebody taps. */
    const val MAX_URL = 8192

    private const val IN_URL = "-._~:/?#[]@!$&'()*+,;=%"
    /** Ends a sentence or opens something, so it is not part of an address it comes last in. */
    private const val TRAILING = ".,;:!?'*(["
    /** Right before or after `t7` these make it a part of a longer word, a path or code. */
    private const val JOINS_BEFORE = "_-./\\@:$#=~+%&"
    private const val JOINS_AFTER = "_-/\\@$#=~+%&(["

    fun find(text: String, addresses: AgentAddresses = AgentAddresses.NONE): List<FoundLink> {
        val web = web(text)
        val terminals = if (addresses.isEmpty) emptyList() else terminals(text, addresses, web)
        return if (terminals.isEmpty()) web else (web + terminals).sortedBy { it.start }
    }

    private fun web(text: String): List<FoundLink.Web> {
        val out = ArrayList<FoundLink.Web>()
        val marks = DirectionMarks(text)
        var i = 0
        while (true) {
            i = text.indexOf("http", i, ignoreCase = true)
            if (i < 0) return out
            val from = i
            val body = schemeEnd(text, from)
            if (body < 0 || from > 0 && text[from - 1].let { it.code < 128 && it.isLetterOrDigit() }) { i = from + 4; continue }
            val stop = runEnd(text, from, body)
            i = stop
            var end = stop
            while (end > body && text[end - 1] in TRAILING) end--
            if (end == body || end - from > MAX_URL) continue
            val address = WebAddress.parse(text.substring(from, end)) ?: continue
            val cut = (end until stop - 1).any { text[it] == '.' && text[it + 1] == '.' } || stop < text.length && oddEnd(text[stop])
            out += FoundLink.Web(from, end, address, unsure = cut || marks.onLineOf(from))
        }
    }

    /** Where the host starts, or -1 when [at] does not start with `http://` or `https://`. */
    private fun schemeEnd(text: String, at: Int): Int {
        val colon = if (at + 4 < text.length && (text[at + 4] == 's' || text[at + 4] == 'S')) at + 5 else at + 4
        return if (text.startsWith("://", colon)) colon + 3 else -1
    }

    /** The end of the address that starts at [from], trailing punctuation still on it. A bracket or quote opened before it ends it. */
    private fun runEnd(text: String, from: Int, body: Int): Int {
        var round = 0; var square = 0
        val quoted = from > 0 && text[from - 1] == '\''
        var i = body
        while (i < text.length) {
            val c = text[i]
            if (!inUrl(c)) break
            when (c) {
                '(' -> round++
                ')' -> if (--round < 0) return i
                '[' -> square++
                ']' -> if (--square < 0) return i
                '\'' -> if (quoted) return i
                ',', ';' -> if (schemeEnd(text, i + 1) >= 0 && text.startsWith("http", i + 1, ignoreCase = true)) return i
            }
            i++
        }
        return i
    }

    /** Letters of every script belong to it: stopping at a look-alike letter would open some other, shorter address. */
    private fun inUrl(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in IN_URL ||
        c.code > 127 && (c.isLetterOrDigit() || c.isSurrogate() || c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.COMBINING_SPACING_MARK)

    /** The address goes on in a way we do not follow: shortened, a placeholder, an invisible mark, a symbol that looks like a slash. */
    private fun oddEnd(c: Char) = c == '\u2026' || c == '\\' || c == '{' || c.category == CharCategory.FORMAT || c.code > 127 && c.category == CharCategory.MATH_SYMBOL

    /** Which lines have marks that change the reading direction: on those the screen does not show the text in its real order. */
    private class DirectionMarks(private val text: String) {
        private val any = text.any(::turns)
        private var lineEnd = -1
        private var marked = false

        /** Ask with rising positions: each line is read once. */
        fun onLineOf(at: Int): Boolean {
            if (!any) return false
            if (at >= lineEnd) {
                val start = text.lastIndexOf('\n', at) + 1
                lineEnd = text.indexOf('\n', at).let { if (it < 0) text.length else it }
                marked = (start until lineEnd).any { turns(text[it]) }
            }
            return marked
        }

        private fun turns(c: Char) = c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || c == '\u200E' || c == '\u200F' || c == '\u061C'
    }

    private fun terminals(text: String, addresses: AgentAddresses, web: List<FoundLink.Web>): List<FoundLink.Terminal> {
        val out = ArrayList<FoundLink.Terminal>()
        val names = addresses.names.sortedByDescending { it.length }
        var w = 0
        var i = 0
        while (true) {
            i = text.indexOf('t', i)
            if (i < 0) return out
            val at = i
            i++
            while (w < web.size && web[w].end <= at) w++
            if (w < web.size && at >= web[w].start) { i = web[w].end; continue }
            while (i < text.length && text[i] in '0'..'9') i++
            if (i == at + 1 || i - at > 10 || !endsWord(text, i)) continue
            val id = text.substring(at, i)
            if (at > 0 && text[at - 1] == '/') {
                val name = names.firstOrNull { n -> at - 1 - n.length >= 0 && text.startsWith(n, at - 1 - n.length) && startsWord(text, at - 1 - n.length) } ?: continue
                addresses.on(name, id)?.let { out += FoundLink.Terminal(at - 1 - name.length, i, it) }
            } else if (startsWord(text, at)) addresses.local(id)?.let { out += FoundLink.Terminal(at, i, it) }
        }
    }

    private fun startsWord(text: String, at: Int) = at == 0 || text[at - 1].let { !it.isLetterOrDigit() && it !in JOINS_BEFORE }

    private fun endsWord(text: String, end: Int): Boolean {
        val c = text.getOrNull(end) ?: return true
        if (c.isLetterOrDigit() || c in JOINS_AFTER) return false
        // "t7." ends a sentence, "t7.micro" and "t7:3" are something else.
        return c !in ".:," || text.getOrNull(end + 1)?.isLetterOrDigit() != true
    }
}
