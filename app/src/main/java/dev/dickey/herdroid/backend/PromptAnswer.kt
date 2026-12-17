package dev.dickey.herdroid.backend

import dev.dickey.herdroid.backend.tui.PromptShape
import kotlinx.coroutines.delay

/**
 * A select-style prompt on screen ("❯ 1. Yes, I trust this folder / 2. No, exit"): the options and where the cursor is. Claude
 * Code's trust screen and permission menus are moved with the arrow keys and confirmed with Enter, so Approve and Deny read the menu
 * and walk to the option by meaning instead of sending a digit that may only be ignored.
 */
data class PromptMenu(val options: List<Option>, val cursor: Int?) {
    data class Option(val number: Int, val text: String)

    /** Index of the option Approve means: the first one that reads as a yes for this once. Null when every yes lasts ([lasts]). */
    val yes: Int? get() = options.indexOfFirst { YES.containsMatchIn(it.text) && !lasts(it.text) }.takeIf { it >= 0 }

    /** Index of the option Deny means: the last one that reads as a no ("No, exit", "No, and tell ..."). */
    val no: Int? get() = options.indexOfLast { !YES.containsMatchIn(it.text) && NO.containsMatchIn(it.text) }.takeIf { it >= 0 }

    /** Arrow keys from the cursor to option [target], then Enter. Null when the cursor is not on screen (then a menu cannot be walked). */
    fun keysTo(target: Int): List<String>? {
        val c = cursor ?: return null
        val d = target - c
        return List(kotlin.math.abs(d)) { if (d > 0) "down" else "up" } + "enter"
    }

    companion object {
        private val OPT = Regex("""^[\s│┃|]*([❯›>▶●])?\s*(\d{1,2})[.)]\s+(.*)$""")
        private val YES = Regex("""(?i)^(yes|allow|approve|proceed|accept|ok\b|okay|trust)""")
        private val NO = Regex("""(?i)\b(no|deny|reject|cancel|don'?t|do not|exit|decline)\b""")

        private val CURSOR = Regex("""^(\s*)[❯›▶>](\s+)(\S.*)$""")
        private val LASTING = Regex("""(?i)don['’]?t ask|do not ask|\balways\b|auto-?\s?(accept|approve|mode)|allow all|all edits|bypass|(this|the|entire|whole) session|remember|every time|from now on""")

        /** The option [text] allows more than this one request: later ones too, without asking. */
        fun lasts(text: String): Boolean = LASTING.containsMatchIn(text)

        private val HINT = Regex("""(?i)enter to (confirm|select|continue)|↑/↓|esc to (cancel|exit)""")

        /** The menu at the bottom of [screen]: numbered (starts at 1) or, as in Claude Code's trust screen, unnumbered with a ❯ cursor and an "enter to confirm" hint. */
        fun read(screen: String, lookBack: Int = 16): PromptMenu? = numbered(screen, lookBack) ?: plain(screen)

        /** Options with no numbers: the lines right around the ❯ line that start in the same column, with a hint line under them. */
        private fun plain(screen: String): PromptMenu? {
            val lines = screen.lines().map { it.trimEnd() }.dropLastWhile { it.isBlank() }.takeLast(24)
            if (lines.takeLast(4).none { HINT.containsMatchIn(it) }) return null
            val ci = lines.indexOfLast { CURSOR.matches(it) }
            if (ci < 0) return null
            val m = CURSOR.find(lines[ci])!!
            val col = m.groupValues[1].length + 1 + m.groupValues[2].length
            fun textOf(l: String): String? = if (l.isNotBlank() && l.length > col && l.take(col).isBlank() && !l[col].isWhitespace()) l.substring(col).trim().trimEnd('│', '┃', '|', ' ') else null
            var a = ci; while (a > 0 && textOf(lines[a - 1]) != null) a--
            var b = ci; while (b + 1 < lines.size && textOf(lines[b + 1]) != null) b++
            if (b == a) return null
            val opts = (a..b).map { i -> Option(i - a + 1, if (i == ci) m.groupValues[3].trim() else textOf(lines[i])!!) }
            return PromptMenu(opts, ci - a)
        }

        private fun numbered(screen: String, lookBack: Int): PromptMenu? {
            val tail = screen.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.takeLast(lookBack)
            val found = tail.mapIndexedNotNull { i, l -> OPT.find(l)?.let { Triple(i, it.groupValues[2].toInt(), it) } }
            val start = found.indexOfLast { it.second == 1 }
            if (start < 0) return null
            val run = ArrayList<Triple<Int, Int, MatchResult>>()
            for (t in found.drop(start)) { if (t.second == run.size + 1) run.add(t) }
            if (run.size < 2) return null
            val options = run.map { Option(it.second, it.third.groupValues[3].trim().trimEnd('│', '┃', '|', ' ')) }
            val cursor = run.indexOfFirst { it.third.groupValues[1].isNotEmpty() }.takeIf { it >= 0 }
            return PromptMenu(options, cursor)
        }
    }
}

/**
 * Answers the permission prompt on screen the way a person would. [yes] = Approve, else Deny. Reads the screen fresh, then:
 * a y/n question gets y or n; a menu with a visible cursor gets arrow keys to the yes/no option and Enter; a numbered menu with
 * no cursor gets its digit (Deny: Esc). Afterwards the screen is read again and an unchanged prompt is an error, never a silent no-op.
 * [expect] looks at the screen the keys are chosen from; when it says no, [PromptChanged] is thrown and nothing is sent.
 * [strict] (the Herdr TUI): anything else throws [PromptChanged]; otherwise the old keys ("1" / Esc) go out.
 */
suspend fun HerdrBackend.answerPrompt(id: String, yes: Boolean, strict: Boolean = false, settleMs: Long = 600, expect: ((String) -> Boolean)? = null) {
    val history = if (expect == null) 30 else 0   // [expect] compares with a plain screen read
    val before = readScreen(id, history).text
    if (expect != null && !expect(before)) throw PromptChanged("The prompt changed. Check it before answering.")
    val shape = PromptShape.classify(before)
    val menu = PromptMenu.read(before)
    val keys: List<String> = when {
        shape is PromptShape.YesNo -> listOf(if (yes) "y" else "n")
        menu != null && (if (yes) menu.yes else menu.no) != null ->
            menu.keysTo((if (yes) menu.yes else menu.no)!!) ?: listOf(if (yes) menu.options[menu.yes!!].number.toString() else "esc")
        // A menu without a plain yes: "1" would pick a lasting permission, or an answer nobody chose.
        menu != null && yes -> throw PromptChanged("There is no plain yes here. Pick one of the answers.")
        strict -> throw PromptChanged("The agent is no longer asking a yes or no question")
        else -> listOf(if (yes) "1" else "esc")
    }
    sendKeys(id, keys)
    if (shape is PromptShape.Free && !strict) return // nothing recognisable to compare: the plain keys went out
    delay(settleMs)
    val after = readScreen(id, history).text
    if (norm(after) == norm(before)) throw PromptChanged("The prompt did not react. Answer it in the terminal.")
}

private fun norm(s: String) = s.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.takeLast(30).joinToString("\n")
