package dev.dickey.herdroid.backend.tui

import dev.dickey.herdroid.backend.PromptMenu

/** What the tail of a blocked agent's screen asks for. The TUI reports no reason for "blocked", so this is read off the text. */
sealed interface PromptShape {
    /** "(y/n)", "[Y/n]": answer with y or n. */
    data class YesNo(val question: String) : PromptShape

    /** "1. Yes  2. No": option 1 reads as a yes and an option reads as a no, so "1" approves and Esc backs out. */
    data class Numbered(val question: String) : PromptShape

    /** A numbered menu that is not a permission prompt (pick a branch, a file, a model): only the reply box applies. */
    data class Menu(val question: String) : PromptShape

    /** Anything else: a free-form question or a screen this client does not recognise. Only the reply box applies. */
    data object Free : PromptShape

    companion object {
        private val YES_NO = Regex("""(?i)(\[\s*y\s*/\s*n\s*]|\(\s*y\s*/\s*n\s*\)|\[\s*yes\s*/\s*no\s*]|\(\s*yes\s*/\s*no\s*\))""")
        private val OPTION = Regex("""^\s*[❯>›●▶*)-]?\s*(\d{1,2})[.)]\s+\S""")
        private val OPTION_TEXT = Regex("""^\s*[❯>›●▶*)-]?\s*(\d{1,2})[.)]\s+(.*)$""")
        private val YES_WORDS = Regex("""(?i)^(yes|allow|approve|proceed|accept|ok\b|okay|trust)""")
        private val NO_WORDS = Regex("""(?i)\b(no|deny|reject|cancel|don'?t|do not|exit|decline)\b""")

        /** Reads the last lines of [screen]. Looks at the tail only, so old output above a finished prompt cannot match. */
        fun classify(screen: String): PromptShape {
            val tail = screen.lines().map { it.trimEnd() }.filter { it.isNotBlank() }.takeLast(14)
            if (tail.isEmpty()) return Free
            val last = tail.takeLast(4)
            last.lastOrNull { YES_NO.containsMatchIn(it) }?.let { return YesNo(clean(it)) }
            val options = tail.filter { OPTION.containsMatchIn(it) }
            val numbers = options.mapNotNull { OPTION.find(it)?.groupValues?.get(1)?.toIntOrNull() }
            // A real menu: option 1 and 2 both present, and the menu is at the bottom (the last line is an option or a hint).
            if (1 in numbers && 2 in numbers) {
                val firstOption = tail.indexOfFirst { OPTION.containsMatchIn(it) }
                val question = tail.take(firstOption).lastOrNull { it.contains('?') } ?: tail.take(firstOption).lastOrNull().orEmpty()
                val afterMenu = tail.drop(tail.indexOfLast { OPTION.containsMatchIn(it) } + 1)
                if (afterMenu.size <= 3) {
                    val texts = options.mapNotNull { OPTION_TEXT.find(it)?.let { m -> m.groupValues[1].toInt() to m.groupValues[2].trim().trimEnd('│', '┃', '|', ' ') } }
                    val first = texts.firstOrNull { it.first == 1 }?.second.orEmpty()
                    val permission = YES_WORDS.containsMatchIn(first) && texts.any { it.first != 1 && NO_WORDS.containsMatchIn(it.second) }
                    return if (permission) Numbered(clean(question)) else Menu(clean(question))
                }
            }
            // Unnumbered select menu with a cursor (Claude Code's folder-trust screen): answerable by walking the arrows.
            PromptMenu.read(screen)?.takeIf { it.yes != null && it.no != null }?.let { m ->
                val q = tail.take(tail.indexOfFirst { l -> m.options.first().text.let { l.contains(it) } }.coerceAtLeast(0))
                return Numbered(clean(q.lastOrNull { it.contains('?') } ?: q.lastOrNull().orEmpty()))
            }
            return Free
        }

        private fun clean(line: String): String = line.trim().trimStart('│', '┃', '|', ' ').trimEnd('│', '┃', '|', ' ').take(200)
    }
}
