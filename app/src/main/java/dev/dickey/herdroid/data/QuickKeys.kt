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

    /** The named keys, spelled the way the Herdr servers spell them (see [wire]). */
    val NAMED = listOf("esc", "tab", "enter", "up", "down", "left", "right", "home", "end", "pageup", "pagedown", "backspace", "delete", "space")

    /** The agent screen's keys as they are today: Esc, Ctrl+C, Tab behind "Keys". The digits of a numbered prompt stay automatic. */
    val DEFAULT_SCREEN: List<QuickKey> = listOf(QuickKey.Key("esc"), QuickKey.Key("c", MOD_CTRL), QuickKey.Key("tab"))

    /** The live terminal's extra keys as they are today, in row order. */
    val DEFAULT_TERMINAL: List<QuickKey> = listOf(
        QuickKey.Key("esc"), QuickKey.Key("tab"), QuickKey.StickyCtrl, QuickKey.Key("left"), QuickKey.Key("down"), QuickKey.Key("up"), QuickKey.Key("right"), QuickKey.Paste,
        QuickKey.Key("1"), QuickKey.Key("2"), QuickKey.Key("3"), QuickKey.Key("enter"),
    )

    /** What the key is called on screen: "Ctrl+C", "Shift+Tab", "Esc", the arrows as glyphs, a snippet as its text. */
    fun label(key: QuickKey): String = when (key) {
        QuickKey.StickyCtrl -> "Ctrl"
        QuickKey.Paste -> "Paste"
        is QuickKey.Text -> key.value
        is QuickKey.Key -> {
            val base = when (key.name) {
                "up" -> "\u2191"; "down" -> "\u2193"; "left" -> "\u2190"; "right" -> "\u2192"
                "pageup" -> "PgUp"; "pagedown" -> "PgDn"; "backspace" -> "Bksp"; "delete" -> "Del"; "space" -> "Space"
                else -> if (key.name.length == 1) key.name.uppercase() else key.name.replaceFirstChar { it.uppercase() }
            }
            val mods = listOfNotNull(
                if (key.mods and MOD_SHIFT != 0) "Shift" else null,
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

    /** The key is one we can save and draw: a named key, or a printable single character, with known modifier bits. */
    fun valid(key: QuickKey.Key): Boolean =
        (key.name in NAMED || (key.name.length == 1 && key.name[0].code >= 0x20)) && key.mods and (MOD_SHIFT or MOD_ALT or MOD_CTRL or 8) == key.mods

    fun valid(text: QuickKey.Text): Boolean = text.value.length in 1..MAX_TEXT && text.value.none { it.code < 0x20 || it.code == 0x7F }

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
        }.take(MAX_ENTRIES)
        return parsed.ifEmpty { fallback }
    }
}