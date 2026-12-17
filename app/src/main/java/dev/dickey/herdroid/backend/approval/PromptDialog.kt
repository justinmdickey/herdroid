package dev.dickey.herdroid.backend.approval

import dev.dickey.herdroid.backend.PromptMenu
import dev.dickey.herdroid.backend.tui.PromptShape
import java.security.MessageDigest

/** One answer a prompt offers, in its own words. [note] is the explanation under it; [lasting] = it also allows later requests. */
data class Choice(val number: Int, val text: String, val note: String = "", val lasting: Boolean = false)

/**
 * The prompt at the bottom of an agent's screen, taken apart: what kind it is ([header], "Bash command"), what it shows ([body]), the
 * [question] and the [choices]. [framed] = its first line was found for sure, so [body] is all of it; otherwise [body] may be just a part,
 * or have lines of the conversation in it.
 * Works on the plain text of any program; the headers are Claude Code's.
 */
data class PromptDialog(
    val header: String, val body: List<String>, val question: String, val choices: List<Choice>, val menu: PromptMenu?,
    val framed: Boolean,
    /** There is a line the prompt may start at. Not proof: something printed inside it can look the same. */
    val ruled: Boolean,
    /** Several answers can be ticked: one tap cannot answer it. */
    val multi: Boolean,
    /** Tells this prompt from another one. The same at any terminal width. */
    val key: String,
) {
    companion object {
        /** Lines of screen and history to read, enough for a long command. */
        const val READ_LINES = 200
        private const val MENU_LINES = 28
        private const val LOOSE_LINES = 12

        private val ANSI = Regex("\u001B(\\[[0-9;:?]*[A-Za-z]|\\][^\u0007\u001B]*(\u0007|\u001B\\\\))")
        private val RULE = Regex("^\\s*[╭┌╔]?[─━═]{8,}.*$")
        private val DASHES = Regex("^\\s*[╌┄┈]{4,}\\s*$")
        private val HEADER = Regex("(?i)^(bash command|powershell command|edit file|create file|write file|overwrite file|read file|edit notebook|fetch|web search|tool use|ready to code\\?|accessing workspace:)(\\b.{0,60}|)$")
        private val ASKS_FIRST = Regex("(?i)^\\s*would you like to (run the following command|make the following edits|grant these permissions)")
        private val BOX = Regex("^\\s*[╭┌╔].*$")
        private val OPTION = Regex("^\\s*[❯›>▶●]?\\s*(\\d{1,2})[.)]\\s+(.*)$")
        private val CURSOR = Regex("^\\s*[❯›▶>]\\s+")
        private val KEY_HINT = Regex("(?i)\\s*\\((esc|tab|shift\\+tab|ctrl\\+\\w|[a-z])\\)\\s*$")
        private val TICK = Regex("^(\\[[ xX✓✔]?]|[☐☑☒◯◉])\\s*")
        private val SPACE = Regex("\\s+")

        fun plain(screen: String): String = visible(screen.replace("\r\n", "\n").replace(ANSI, ""))

        private val HIDDEN = Regex("[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F\u00AD\u061C\u180E\u200B-\u200F\u2028-\u202E\u2060-\u2069\uFEFF]")

        /** [s] without characters that do not show or that turn the reading direction: what is drawn must be what is there. */
        fun visible(s: String): String = s.replace('\r', '\n').replace(HIDDEN, "")

        internal fun squash(s: String) = s.replace(SPACE, "")

        private fun unframe(l: String): String {
            val t = l.trimEnd()
            val lead = t.trimStart()
            if (lead.isEmpty() || lead[0] !in "│┃") return t
            return lead.drop(1).trimEnd('│', '┃').trimEnd()
        }

        fun read(screen: String): PromptDialog? {
            val drawn = plain(screen).lines()
            val lines = drawn.map(::unframe).dropLastWhile { it.isBlank() }
            if (lines.isEmpty()) return null
            val text = lines.joinToString("\n")
            val yesNo = PromptShape.classify(text) as? PromptShape.YesNo
            val menu = if (yesNo == null) PromptMenu.read(text, MENU_LINES) else null
            if (yesNo == null && menu == null) return null
            val at = if (menu != null) optionLines(lines, menu) ?: return null else emptyList()
            val first = at.firstOrNull() ?: lines.indexOfLast { yesNo!!.question.take(60) in it }.takeIf { it >= 0 } ?: return null
            if (at.isNotEmpty()) {
                val end = (at.last() + 1 until lines.size).firstOrNull { lines[it].isBlank() } ?: lines.size
                if (lines.drop(end).count { it.isNotBlank() } > 8) return null   // a lot was printed after it: an old prompt
            }
            // Codex asks first and shows the command under the question. The first such line: a command can repeat it, but only further down.
            val asksFirst = (0 until first).firstOrNull { ASKS_FIRST.containsMatchIn(lines[it]) }
            val asked = asksFirst ?: if (menu == null) first else question(lines, -1, first)
            val start = if (asksFirst != null) null else start(drawn, lines, asked ?: first)
            val from = start?.line ?: -1
            val qFrom = if (asked == null) first else if (asksFirst != null) asked else wrapStart(lines, asked, from)
            val question = if (asked == null) "" else (qFrom..asked).joinToString(" ") { lines[it].trim() }
            val above = if (start != null) lines.subList(from + 1, maxOf(from + 1, qFrom)) else lines.subList(0, qFrom).takeLast(LOOSE_LINES)
            val below = if (asked != null && asked + 1 < first) lines.subList(asked + 1, first) else emptyList()
            val body = dedent((if (asksFirst != null) below else above + below).filterNot { DASHES.matches(it) })
            val framed = asksFirst != null || start?.sure == true
            val header = start?.let { lines[it.line].trim() }?.takeIf { HEADER.matches(it) }.orEmpty()
            val raw = if (menu != null) choices(lines, at, menu) else emptyList()
            val multi = raw.any { TICK.containsMatchIn(it.text) }
            val id = listOf(header, body.joinToString(""), question, raw.joinToString("|") { it.text }).joinToString("\u0000", transform = ::squash)
            return PromptDialog(header, body, question, raw, menu, framed, start != null || asksFirst != null, multi, digest(id))
        }

        private fun digest(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

        /** The line of each option of [menu], found from the bottom up. */
        private fun optionLines(lines: List<String>, menu: PromptMenu): List<Int>? {
            val out = IntArray(menu.options.size)
            var below = lines.size
            for (i in menu.options.indices.reversed()) {
                val o = menu.options[i]
                val n = (below - 1 downTo 0).firstOrNull { k ->
                    val m = OPTION.find(lines[k])
                    if (m != null) m.groupValues[1].toInt() == o.number && m.groupValues[2].trim().startsWith(o.text) else lines[k].replace(CURSOR, "").trim() == o.text
                } ?: return null
                out[i] = n; below = n
            }
            return out.toList()
        }

        private class Start(val line: Int, val sure: Boolean)

        private fun indent(l: String) = l.length - l.trimStart().length

        /**
         * The line the prompt starts with: its header, else the rule or box edge above it. Null when it has neither. What a prompt shows is
         * drawn further right than its question, or inside its box. So a line that far right is never the start, whatever it says: a command
         * can contain a header and a rule of its own. Of several headers the first counts, for the same reason.
         */
        private fun start(drawn: List<String>, lines: List<String>, asked: Int): Start? {
            val edge = indent(lines[asked])
            fun rule(i: Int) = RULE.matches(drawn[i]) && indent(drawn[i]) <= edge
            val heads = (0 until asked).filter { HEADER.matches(lines[it].trim()) && indent(lines[it]) <= edge }
            (heads.firstOrNull { h -> (h - 1 downTo 0).firstOrNull { lines[it].isNotBlank() }?.let(::rule) == true } ?: heads.firstOrNull())?.let { return Start(it, true) }
            val r = (asked - 1 downTo maxOf(0, asked - 60)).firstOrNull(::rule) ?: return null
            return Start(r, BOX.matches(drawn[r]) || indent(drawn[r]) < edge)
        }

        private fun question(lines: List<String>, from: Int, first: Int): Int? {
            val range = (first - 1 downTo maxOf(from + 1, first - 40, 0))
            return range.firstOrNull { lines[it].trim().endsWith("?") } ?: range.firstOrNull { '?' in lines[it] && !lines[it].trim().startsWith("http") }
                ?: range.firstOrNull { lines[it].isNotBlank() }
        }

        /** A question wrapped over several lines starts where a line no longer begins in the middle of a sentence. */
        private fun wrapStart(lines: List<String>, asked: Int, from: Int): Int {
            var i = asked
            while (i - 1 > from && asked - i < 3 && lines[i].trim().firstOrNull()?.isLowerCase() == true && lines[i - 1].isNotBlank()) i--
            return i
        }

        private fun choices(lines: List<String>, at: List<Int>, menu: PromptMenu): List<Choice> {
            val permission = menu.options.any { PromptMenu.lasts(it.text) } || menu.yes != null || menu.no != null
            return menu.options.mapIndexed { i, o ->
                val end = at.getOrNull(i + 1) ?: lines.size
                val col = lines[at[i]].indexOf(o.text.take(12)).coerceAtLeast(1)
                // A plain menu's options are its lines; only numbered ones can wrap.
                val more = (at[i] + 1 until end).map { lines[it] }.takeWhile { l -> l.isNotBlank() && !RULE.matches(l) && l.length - l.trimStart().length >= col - 1 }.map { it.trim() }
                val text = if (permission) (listOf(o.text) + more).joinToString(" ") else o.text
                Choice(o.number, text.replace(KEY_HINT, "").trim(), if (permission) "" else more.joinToString(" "), PromptMenu.lasts(text))
            }
        }

        private fun dedent(lines: List<String>): List<String> {
            val l = lines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            val pad = l.filter { it.isNotBlank() }.minOfOrNull { it.length - it.trimStart().length } ?: 0
            return l.map { if (it.isBlank()) "" else it.drop(pad) }
        }
    }
}
