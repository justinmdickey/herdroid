package dev.dickey.herdroid.ui.theme

/**
 * How the live terminal is coloured: the app's own terminal colours ([TerminalPalette], the default and what it was before this
 * setting existed) or one of four well-known palettes, picked in Settings > Terminal > Terminal colors.
 *
 * The four come straight from their own projects, MIT licensed, and nothing here is invented:
 * - Gruvbox Dark: morhetz/gruvbox (dark0 ground, light1 text, dark2 selection).
 * - Catppuccin Mocha: catppuccin/alacritty (base ground, text; surface2 as the selection, since theirs needs a second text colour).
 * - Nord: nordtheme/alacritty (nord0 ground, nord4 text, nord3 selection).
 * - Solarized Light: altercation/solarized, the same 16 colours in light and dark (base3 ground, base2 selection). The text is base01, one
 *   step darker than the usual base00, which is too pale to read on a phone.
 *
 * Pure ints, so a JVM test can pin the values and check the contrast.
 */
enum class TerminalLook(
    val id: String,
    val label: String,
    /** ANSI 0-7, then bright 8-15. */
    val ansi: IntArray,
    val foreground: Int,
    val background: Int,
    val selection: Int,
) {
    /** The app's own colours, unchanged: OLED black, grey text, the One Dark palette. */
    APP("app", "App theme",
        TerminalPalette.ANSI, TerminalPalette.FOREGROUND, TerminalPalette.BACKGROUND, TerminalPalette.SELECTION),

    GruvboxDark("gruvbox-dark", "Gruvbox Dark",
        intArrayOf(
            0xFF282828.toInt(), 0xFFCC241D.toInt(), 0xFF98971A.toInt(), 0xFFD79921.toInt(),
            0xFF458588.toInt(), 0xFFB16286.toInt(), 0xFF689D6A.toInt(), 0xFFA89984.toInt(),
            0xFF928374.toInt(), 0xFFFB4934.toInt(), 0xFFB8BB26.toInt(), 0xFFFABD2F.toInt(),
            0xFF83A598.toInt(), 0xFFD3869B.toInt(), 0xFF8EC07C.toInt(), 0xFFEBDBB2.toInt(),
        ),
        0xFFEBDBB2.toInt(), 0xFF282828.toInt(), 0xFF504945.toInt()),

    CatppuccinMocha("catppuccin-mocha", "Catppuccin Mocha",
        intArrayOf(
            0xFF45475A.toInt(), 0xFFF38BA8.toInt(), 0xFFA6E3A1.toInt(), 0xFFF9E2AF.toInt(),
            0xFF89B4FA.toInt(), 0xFFF5C2E7.toInt(), 0xFF94E2D5.toInt(), 0xFFA6ADC8.toInt(),
            0xFF585B70.toInt(), 0xFFF37799.toInt(), 0xFF89D88B.toInt(), 0xFFEBD391.toInt(),
            0xFF74A8FC.toInt(), 0xFFF2AEDE.toInt(), 0xFF6BD7CA.toInt(), 0xFFBAC2DE.toInt(),
        ),
        0xFFCDD6F4.toInt(), 0xFF1E1E2E.toInt(), 0xFF585B70.toInt()),

    Nord("nord", "Nord",
        intArrayOf(
            0xFF3B4252.toInt(), 0xFFBF616A.toInt(), 0xFFA3BE8C.toInt(), 0xFFEBCB8B.toInt(),
            0xFF81A1C1.toInt(), 0xFFB48EAD.toInt(), 0xFF88C0D0.toInt(), 0xFFE5E9F0.toInt(),
            0xFF4C566A.toInt(), 0xFFBF616A.toInt(), 0xFFA3BE8C.toInt(), 0xFFEBCB8B.toInt(),
            0xFF81A1C1.toInt(), 0xFFB48EAD.toInt(), 0xFF8FBCBB.toInt(), 0xFFECEFF4.toInt(),
        ),
        0xFFD8DEE9.toInt(), 0xFF2E3440.toInt(), 0xFF4C566A.toInt()),

    /** The one light palette. */
    SolarizedLight("solarized-light", "Solarized Light",
        intArrayOf(
            0xFF073642.toInt(), 0xFFDC322F.toInt(), 0xFF859900.toInt(), 0xFFB58900.toInt(),
            0xFF268BD2.toInt(), 0xFFD33682.toInt(), 0xFF2AA198.toInt(), 0xFFEEE8D5.toInt(),
            0xFF002B36.toInt(), 0xFFCB4B16.toInt(), 0xFF586E75.toInt(), 0xFF657B83.toInt(),
            0xFF839496.toInt(), 0xFF6C71C4.toInt(), 0xFF93A1A1.toInt(), 0xFFFDF6E3.toInt(),
        ),
        0xFF586E75.toInt(), 0xFFFDF6E3.toInt(), 0xFFEEE8D5.toInt()),
    ;

    /** WCAG contrast of this palette's text on its ground. */
    fun textContrast(): Double = AccentColor.contrast(foreground, background)

    companion object {
        /** [id] as saved, or [APP] when nothing was saved or the value is not one of ours. */
        fun byId(id: String?): TerminalLook = entries.firstOrNull { it.id == id } ?: APP
    }
}
