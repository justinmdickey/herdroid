package dev.dickey.herdroid.data

import dev.dickey.herdroid.ui.theme.AccentColor
import dev.dickey.herdroid.ui.theme.AccentState
import dev.dickey.herdroid.ui.theme.ThemeMode
import dev.dickey.herdroid.ui.theme.ThemeState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** App settings, saved at once. Theme and accent are applied live through [ThemeState] and [AccentState]. */
class Settings(private val kv: KeyValueStore) {
    val showAll: Flow<Boolean> = kv.flow(SHOW_ALL).map { it == "1" }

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
    }
}
