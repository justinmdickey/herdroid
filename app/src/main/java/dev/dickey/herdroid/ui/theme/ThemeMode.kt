package dev.dickey.herdroid.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Settings > Appearance > Theme. Dark is the default; an unknown saved name means Dark. */
enum class ThemeMode(val label: String) {
    System("System"), Light("Light"), Dark("Dark");

    companion object {
        fun byName(name: String?): ThemeMode = entries.firstOrNull { it.label == name } ?: Dark
    }
}

/**
 * The live theme. Every colour token in Color.kt reads [isDark], so changing [mode] repaints the whole app without a restart.
 * [systemDark] follows the phone's day/night setting and only matters while the mode is System.
 */
object ThemeState {
    var mode: ThemeMode by mutableStateOf(ThemeMode.Dark)
        private set
    var systemDark: Boolean by mutableStateOf(true)
        private set

    val isDark: Boolean get() = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }

    fun set(value: ThemeMode) { mode = value }
    fun followSystem(value: Boolean) { systemDark = value }
}

