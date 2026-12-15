package dev.dickey.herdroid.data

import dev.dickey.herdroid.ui.theme.AccentColor
import dev.dickey.herdroid.ui.theme.AccentState
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

const val TERM_FONT_MIN = 8
const val TERM_FONT_MAX = 24
const val TERM_FONT_DEFAULT = 12

/** App settings, saved at once. Theme and accent are applied live through [ThemeState] and [AccentState]. */
class Settings(private val kv: KeyValueStore) {
    val showAll: Flow<Boolean> = kv.flow(SHOW_ALL).map { it == "1" }

    /** Live terminal text size in sp (pinching in the terminal changes it for that visit only). */
    val terminalFontSp: Flow<Int> = kv.flow(TERM_FONT).map { it?.toIntOrNull()?.coerceIn(TERM_FONT_MIN, TERM_FONT_MAX) ?: TERM_FONT_DEFAULT }

    suspend fun setTerminalFontSp(sp: Int) = kv.put(TERM_FONT, sp.coerceIn(TERM_FONT_MIN, TERM_FONT_MAX).toString())

    suspend fun setShowAll(on: Boolean) = kv.put(SHOW_ALL, if (on) "1" else null)

    /** Called once at startup, before the first frame, so the saved theme and accent are already live. */
    suspend fun restore() {
        ThemeState.set(ThemeMode.byName(kv.get(THEME)))
        AccentState.set(AccentColor.byName(kv.get(ACCENT)))
    }

    suspend fun saveTheme(mode: ThemeMode) {
        kv.put(THEME, mode.label)
        ThemeState.set(mode)
    }

    suspend fun saveAccent(argb: Int) {
        kv.put(ACCENT, AccentColor.nameOf(argb))
        AccentState.set(argb)
    }

    private companion object {
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val SHOW_ALL = "show_all"
        const val TERM_FONT = "terminal_font_sp"
    }
}
