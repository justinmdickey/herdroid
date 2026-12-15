package dev.dickey.herdroid.backend.tui

/** What the tail of a blocked agent's screen asks for. The TUI reports no reason for "blocked", so this is read off the text. */
sealed interface PromptShape {
    /** "(y/n)", "[Y/n]": answer with y or n. */
    data class YesNo(val question: String) : PromptShape

    /** "1. Yes  2. No": option 1 is the yes, Esc backs out. */
    data class Numbered(val question: String) : PromptShape

    /** Anything else: a free-form question or a screen this client does not recognise. Only the reply box applies. */
    data object Free : PromptShape

    companion object {
        private val YES_NO = Regex("""(?i)(\[\s*y\s*/\s*n\s*]|\(\s*y\s*/\s*n\s*\)|\[\s*yes\s*/\s*no\s*]|\(\s*yes\s*/\s*no\s*\))""")
        private val OPTION = Regex("""^\s*[❯>›●▶*)-]?\s*(\d{1,2})[.)]\s+\S""")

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
                if (afterMenu.size <= 3) return Numbered(clean(question))
            }
            return Free
        }

        private fun clean(line: String): String = line.trim().trimStart('│', '┃', '|', ' ').trimEnd('│', '┃', '|', ' ').take(200)
    }
}
