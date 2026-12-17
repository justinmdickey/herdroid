package dev.dickey.herdroid.data

/**
 * A quick key the user can add, remove and reorder: a named or single-character key with modifier bits, a short text snippet,
 * or one of the two live-terminal specials (sticky Ctrl, Paste). Pure data, so a JVM test can pin the defaults and the save format.
 *
 * Saved format: one entry per line. `k:<name>[:<mods>]` for a key (mods = the bits below), `s:<text>` for a snippet,
 * `ctrl` and `paste` for the specials. An unreadable line is skipped; a list that cannot be read falls back to the default.
 */
sealed interface QuickKey {
    /** A key. [name] is one of [QuickKeys.NAMED] or a single character; [mods] is any of [QuickKeys.MOD_SHIFT], [QuickKeys.MOD_ALT], [QuickKeys.MOD_CTRL]. */
    data class Key(val name: String, val mods: Int = 0) : QuickKey

    /** A short text snippet (at most [QuickKeys.MAX_TEXT] characters, no control characters or line breaks). Never sent by itself. */
    data class Text(val value: String) : QuickKey

    /** Sticky Ctrl: the next key carries Ctrl, then it clears. Live terminal only. */
    data object StickyCtrl : QuickKey

    /** Paste the clipboard. Live terminal only. */
    data object Paste : QuickKey
}

object QuickKeys {
    const val MAX_ENTRIES = 20
    const val MAX_TEXT = 200

    /** Modifier bits, the values termlib (libvterm) uses: KeyboardHandler.MODIFIER_SHIFT/ALT/CTRL. */
    const val MOD_SHIFT = 1
    const val MOD_ALT = 2
    const val MOD_CTRL = 4

    /** A snippet chip shows at most this many characters, then an ellipsis; the screen reader still gets the whole text. */
    const val MAX_SNIPPET_LABEL = 16

    /** The named keys, spelled the way the Herdr servers spell them (see [wire]). */
    val NAMED = listOf("esc", "tab", "enter", "up", "down", "left", "right", "home", "end", "pageup", "pagedown", "backspace", "delete", "space")

    /** The agent screen's keys as they are today: Esc, Ctrl+C, Tab behind "Keys". The digits of a numbered prompt stay automatic. */
    val DEFAULT_SCREEN: List<QuickKey> = listOf(QuickKey.Key("esc"), QuickKey.Key("c", MOD_CTRL), QuickKey.Key("tab"))

    /** The live terminal's extra keys as they are today, in row order. */
    val DEFAULT_TERMINAL: List<QuickKey> = listOf(
        QuickKey.Key("esc"), QuickKey.Key("tab"), QuickKey.StickyCtrl, QuickKey.Key("left"), QuickKey.Key("down"), QuickKey.Key("up"), QuickKey.Key("right"), QuickKey.Paste,
        QuickKey.Key("1"), QuickKey.Key("2"), QuickKey.Key("3"), QuickKey.Key("enter"),
    )

    /** What the key is called on screen: "Ctrl+C", "Shift+Tab", "Esc", the arrows as glyphs, a snippet as its text.
     * A plain letter is drawn as it is saved ("a") and Shift with it as the capital ("A"), so the two can be told apart; with Ctrl or Alt the capital stays ("Ctrl+C"). */
    fun label(key: QuickKey): String = when (key) {
        QuickKey.StickyCtrl -> "Ctrl"
        QuickKey.Paste -> "Paste"
        is QuickKey.Text -> key.value
        is QuickKey.Key -> {
            val base = when (key.name) {
                "up" -> "\u2191"; "down" -> "\u2193"; "left" -> "\u2190"; "right" -> "\u2192"
                "pageup" -> "PgUp"; "pagedown" -> "PgDn"; "backspace" -> "Bksp"; "delete" -> "Del"; "space" -> "Space"
                else -> if (key.name.length == 1) {
                    // No modifier: "a" or "1". Shift alone: the capital "A". Ctrl or Alt: the capital too ("Ctrl+C").
                    if (key.mods == 0) key.name else key.name.uppercase()
                } else key.name.replaceFirstChar { it.uppercase() }
            }
            // Shift with a single letter is the capital itself, not "Shift+A"; Shift with a named key stays "Shift+Tab".
            val plainLetter = key.name.length == 1
            val mods = listOfNotNull(
                if (key.mods and MOD_SHIFT != 0 && !(plainLetter && key.mods == MOD_SHIFT)) "Shift" else null,
                if (key.mods and MOD_CTRL != 0) "Ctrl" else null,
                if (key.mods and MOD_ALT != 0) "Alt" else null,
            ).joinToString("+")
            if (mods.isEmpty()) base else "$mods+$base"
        }
    }

    /** How a key goes out to a server through sendKeys, spelled as the servers spell it: "esc", "ctrl+c", "shift+tab", "y". Null for the specials and snippets. */
    fun wire(key: QuickKey): String? = (key as? QuickKey.Key)?.let { k ->
        val mods = listOfNotNull(
            if (k.mods and MOD_CTRL != 0) "ctrl" else null,
            if (k.mods and MOD_ALT != 0) "alt" else null,
            if (k.mods and MOD_SHIFT != 0) "shift" else null,
        ).joinToString("+")
        if (mods.isEmpty()) k.name else "$mods+${k.name}"
    }

    /** The key is one we can save and draw: a named key, or a single lowercase letter or digit, with only the three known modifier bits. */
    fun valid(key: QuickKey.Key): Boolean =
        (key.name in NAMED || (key.name.length == 1 && (key.name[0] in 'a'..'z' || key.name[0] in '0'..'9'))) && key.mods and 7 == key.mods

    /** A snippet: not blank, no control character (C0, C1, DEL) and no line separator, so it stays one line on every screen. */
    fun valid(text: QuickKey.Text): Boolean =
        text.value.isNotBlank() && text.value.length in 1..MAX_TEXT && text.value.none { it.isISOControl() || it == '\u2028' || it == '\u2029' }

    /** What a chip shows: the label, a snippet cut to [MAX_SNIPPET_LABEL] characters with an ellipsis. */
    fun chipLabel(key: QuickKey): String =
        if (key is QuickKey.Text && key.value.length > MAX_SNIPPET_LABEL) key.value.take(MAX_SNIPPET_LABEL).trimEnd { it.isHighSurrogate() } + "\u2026" else label(key)

    /** What a chip says to a screen reader: the whole snippet, the arrows as words. */
    fun chipSpeech(key: QuickKey): String = when (key) {
        is QuickKey.Text -> key.value
        is QuickKey.Key -> when (key.name) {
            "up" -> "Up"; "down" -> "Down"; "left" -> "Left"; "right" -> "Right"
            else -> label(key)
        }
        else -> label(key)
    }

    /** [list] with [entry] moved to index [to]. The list the entry is not in, or a move onto its own spot, changes nothing. */
    fun moved(list: List<QuickKey>, entry: QuickKey, to: Int): List<QuickKey> {
        val i = list.indexOf(entry)
        if (i < 0 || to == i || to !in list.indices) return list
        val l = list.toMutableList()
        l.add(to, l.removeAt(i))
        return l
    }

    /** [list] without [entry]; the list the entry is not in changes nothing (a fast second tap removes no second copy). */
    fun removed(list: List<QuickKey>, entry: QuickKey): List<QuickKey> {
        val i = list.indexOf(entry)
        return if (i < 0) list else list.toMutableList().also { it.removeAt(i) }
    }

    /** [list] with [key] appended. A full list changes nothing, nor does a key that is there already: rows are told apart by their key. */
    fun added(list: List<QuickKey>, key: QuickKey): List<QuickKey> = tidy(key).let { if (list.size < MAX_ENTRIES && it !in list) list + it else list }

    /** Without a Shift that no terminal can tell: on a digit or Space, and next to Ctrl on a letter (herdr-core refuses "ctrl+shift+a"). */
    private fun tidy(key: QuickKey): QuickKey =
        if (key is QuickKey.Key && key.mods and MOD_SHIFT != 0 && (key.name == "space" || key.name.length == 1 && (key.name[0].isDigit() || key.mods and MOD_CTRL != 0))) key.copy(mods = key.mods and MOD_SHIFT.inv()) else key

    /** The draft with [snippet] appended, on its own space when it would glue to the last word. The reply box only knows its cursor
     * inside itself and puts it after the end when the draft changes from outside (as dictation and attachments do), so a snippet lands at the end. */
    fun insertSnippet(draft: String, snippet: String): String = when {
        snippet.isEmpty() -> draft
        draft.isEmpty() -> snippet
        draft.last().isWhitespace() -> draft + snippet
        else -> "$draft $snippet"
    }

    fun encode(list: List<QuickKey>): String = list.take(MAX_ENTRIES).joinToString("\n") {
        when (it) {
            QuickKey.StickyCtrl -> "ctrl"
            QuickKey.Paste -> "paste"
            is QuickKey.Text -> "s:${it.value}"
            is QuickKey.Key -> if (it.mods == 0) "k:${it.name}" else "k:${it.name}:${it.mods}"
        }
    }

    /** [raw] as saved; null (never saved) falls back to [fallback]. An unreadable line or entry is skipped, so a damaged list still shows what reads; a list with nothing readable falls back too. */
    fun decode(raw: String?, fallback: List<QuickKey>): List<QuickKey> {
        raw ?: return fallback
        if (raw.isEmpty()) return emptyList()
        val parsed = raw.lines().mapNotNull { line ->
            when {
                line == "ctrl" -> QuickKey.StickyCtrl
                line == "paste" -> QuickKey.Paste
                line.startsWith("s:") -> QuickKey.Text(line.removePrefix("s:")).takeIf { valid(it) }
                line.startsWith("k:") -> line.removePrefix("k:").split(':', limit = 2).let { p ->
                    val mods = p.getOrNull(1)?.toIntOrNull() ?: 0
                    QuickKey.Key(p[0], mods).takeIf { valid(it) && p[0].isNotEmpty() }
                }
                else -> null
            }
        }.distinct().take(MAX_ENTRIES)
        return parsed.ifEmpty { fallback }
    }
}
