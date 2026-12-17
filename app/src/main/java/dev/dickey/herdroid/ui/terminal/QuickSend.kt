package dev.dickey.herdroid.ui.terminal

import dev.dickey.herdroid.data.QuickKey
import dev.dickey.herdroid.data.QuickKeys
import org.connectbot.terminal.VTermKey

internal const val CTRL_MOD = 4 // libvterm's VTERM_MOD_CTRL (KeyboardHandler.MODIFIER_CTRL)

/** The named keys as termlib's key codes; null for a name it has no key for (then nothing goes out). */
internal fun vtermKey(name: String): Int? = when (name) {
    "esc" -> VTermKey.ESCAPE
    "tab" -> VTermKey.TAB
    "enter" -> VTermKey.ENTER
    "up" -> VTermKey.UP
    "down" -> VTermKey.DOWN
    "left" -> VTermKey.LEFT
    "right" -> VTermKey.RIGHT
    "home" -> VTermKey.HOME
    "end" -> VTermKey.END
    "pageup" -> VTermKey.PAGEUP
    "pagedown" -> VTermKey.PAGEDOWN
    "backspace" -> VTermKey.BACKSPACE
    "delete" -> VTermKey.DEL
    else -> null
}

/**
 * What a tapped quick key asks the live terminal to do. The sticky Ctrl is joined into [Key]/[Char] and cleared by them;
 * [Snippet] and [ToggleCtrl] leave it as it is.
 */
sealed interface QuickSend {
    /** The sticky Ctrl toggles to this value. */
    data class ToggleCtrl(val on: Boolean) : QuickSend
    data object Paste : QuickSend
    /** A snippet: written as UTF-8 text in one go, no Enter and no bracketed paste marks. */
    data class Snippet(val value: String) : QuickSend
    /** One character (emulator dispatchCharacter). Shift with a lone letter types the capital without the shift modifier. */
    data class Char(val mods: Int, val code: Int) : QuickSend
    /** One named key (emulator dispatchKey). */
    data class Key(val mods: Int, val key: Int) : QuickSend
}

/**
 * The one decision "this quick key becomes this call with this modifier", pure so a JVM test pins it before the bytes reach a terminal.
 * [sticky] is whether the sticky Ctrl is on. Null = a name the terminal has no key for: nothing goes out.
 */
fun quickSend(key: QuickKey, sticky: Boolean): QuickSend? = when (key) {
    QuickKey.StickyCtrl -> QuickSend.ToggleCtrl(!sticky)
    QuickKey.Paste -> QuickSend.Paste
    is QuickKey.Text -> QuickSend.Snippet(key.value)
    is QuickKey.Key -> {
        val ctrlBit = if (sticky) CTRL_MOD else 0
        val name = key.name
        // Shift alone with a single letter or space is that character in its plain form: 'A', not shift + 'a'.
        // After the sticky Ctrl it is the small letter: Ctrl with 'A' comes out as CSI 65;5u, which few programs read as Ctrl+A.
        // A named key keeps its shift (that is how "Shift+Tab" reaches the program).
        val shiftAlone = key.mods == QuickKeys.MOD_SHIFT
        when {
            name.length == 1 -> QuickSend.Char(ctrlBit or (if (shiftAlone) 0 else key.mods), if (shiftAlone && !sticky && name[0] in 'a'..'z') name[0].code - 32 else name[0].code)
            name == "space" -> QuickSend.Char(ctrlBit or (if (shiftAlone) 0 else key.mods), ' '.code)
            else -> vtermKey(name)?.let { QuickSend.Key(ctrlBit or key.mods, it) }
        }
    }
}
