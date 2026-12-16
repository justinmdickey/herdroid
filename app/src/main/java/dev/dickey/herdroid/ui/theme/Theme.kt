package dev.dickey.herdroid.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.dickey.herdroid.R

/** Inter, bundled (SIL OFL, licenses/Inter-OFL.txt). Weight 700 uses the bold file. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Symbols Nerd Font Mono (MIT, licenses/SymbolsNerdFont-MIT.txt): Powerline and Nerd Font icons, used only for private-use code points. */
val SymbolsFont = FontFamily(Font(R.font.symbols_nerd_font_mono))

private fun herdroidColorScheme(): ColorScheme = (if (ThemeState.isDark) darkColorScheme() else lightColorScheme()).copy(
    primary = Accent,
    onPrimary = OnAccent,
    primaryContainer = AccentDim,
    onPrimaryContainer = TextPrimary,
    secondary = TextSecondary,
    onSecondary = Background,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = Raised,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = Raised,
    surfaceContainerHigh = Track,
    error = Error,
    onError = if (ThemeState.isDark) TextPrimary else Raised,
    outline = Hairline,
    outlineVariant = Hairline,
    inverseSurface = TextPrimary,
    inverseOnSurface = Background,
    scrim = ScrimBase,
).let { if (ThemeState.isDark) it else it.lightNeutrals() }

/** Material's light defaults are lavender-tinted; pin the remaining neutral roles to the tokens. */
private fun ColorScheme.lightNeutrals() = copy(
    surfaceContainerLowest = Background, surfaceContainerLow = Surface, surfaceContainerHighest = Track,
    surfaceDim = Background, surfaceBright = Raised, surfaceTint = Accent,
    secondaryContainer = Track, onSecondaryContainer = TextPrimary,
    tertiary = TextSecondary, onTertiary = Background, tertiaryContainer = Track, onTertiaryContainer = TextPrimary,
    errorContainer = Raised, onErrorContainer = Error,
)

/** Material's scale in Inter, with the small body text raised from 12 to 14 sp. */
private val HerdroidTypography = Typography().let { t ->
    fun androidx.compose.ui.text.TextStyle.inter() = copy(fontFamily = Inter)
    t.copy(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter(), titleMedium = t.titleMedium.inter(), titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(),
        bodySmall = t.bodySmall.inter().copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(), labelSmall = t.labelSmall.inter(),
    )
}

@Composable
fun HerdroidTheme(content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    SideEffect { ThemeState.followSystem(systemDark) }
    MaterialTheme(colorScheme = herdroidColorScheme(), typography = HerdroidTypography) {
        // No root Surface exists, so LocalContentColor would stay black on black without this.
        CompositionLocalProvider(LocalContentColor provides TextPrimary, content = content)
    }
}
