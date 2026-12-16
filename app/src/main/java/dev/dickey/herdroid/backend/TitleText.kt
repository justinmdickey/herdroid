package dev.dickey.herdroid.backend

/**
 * A terminal title as text for people. Agents put a status glyph or spinner in front of their title ("⠋ Fix the login bug",
 * "✳ Claude Code", Codex's "[ ! ] "); [clean] drops that lead-in. A port of `clean()` in the Herdr desktop app's agents mod
 * (`defaults/mods/agents/main.js`, Apache-2.0, see NOTICE): it stops at a letter or digit, an opening bracket or quote, or an
 * emoji ("🔴 login" keeps its dot), except the known status marks (a raised hand, an hourglass).
 */
object TitleText {
    fun clean(title: String): String {
        val s = title
        var i = 0
        while (i < s.length) {
            if (s.startsWith("[ ! ] ", i) || s.startsWith("[ . ] ", i)) { i += 6; continue }
            val cp = s.codePointAt(i)
            val n = Character.charCount(cp)
            if ((cp == 0x270B || cp == 0x23F3)) {
                var j = i + n
                if (j < s.length && s[j] == '️') j++
                if (j < s.length && s[j].isWhitespace()) { i = j; continue }
            }
            if (!strippable(s, i, cp, n)) break
            i += n
        }
        return s.substring(i).trim()
    }

    /** Whether the character at [i] is lead-in noise: not a letter, digit, opening bracket or quote, or emoji. */
    private fun strippable(s: String, i: Int, cp: Int, n: Int): Boolean {
        if (Character.isLetterOrDigit(cp)) return false
        when (Character.getType(cp).toByte()) {
            Character.START_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION -> return false
        }
        val next = i + n
        // An emoji with the picture selector, or a keycap sequence.
        if (next < s.length && s[next] == '️' && (isEmoji(cp))) return false
        if (next < s.length && s[next] == '⃣' && (cp == '#'.code || cp == '*'.code)) return false
        return !isEmojiPresentation(cp)
    }

    private fun isEmoji(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2190..0x2BFF || cp in 0x2600..0x27BF || cp == 0xA9 || cp == 0xAE || cp in 0x203C..0x3299 && Character.getType(cp).toByte() == Character.OTHER_SYMBOL

    private fun isEmojiPresentation(cp: Int): Boolean = cp in 0x1F300..0x1FAFF && cp !in 0x1F3FB..0x1F3FF || cp in EMOJI_BMP

    private val EMOJI_BMP: Set<Int> = buildSet {
        addAll(listOf(0x231A, 0x231B, 0x23E9, 0x23EA, 0x23EB, 0x23EC, 0x23F0, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615, 0x267F, 0x2693, 0x26A1,
            0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26D4, 0x26EA, 0x26F2, 0x26F3, 0x26F5, 0x26FA, 0x26FD, 0x2705, 0x270A,
            0x270B, 0x2728, 0x274C, 0x274E, 0x2753, 0x2754, 0x2755, 0x2757, 0x2795, 0x2796, 0x2797, 0x27B0, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50,
            0x2B55))
        addAll(0x2648..0x2653)
    }
}
