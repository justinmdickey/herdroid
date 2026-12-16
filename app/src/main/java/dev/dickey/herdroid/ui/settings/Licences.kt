package dev.dickey.herdroid.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding

/** An open-source component and the licence it ships under. The app's own licence comes first. */
data class LicenceEntry(val name: String, val licence: String)

object Licences {
    val ALL: List<LicenceEntry> = listOf(
        LicenceEntry("Herdroid", "Apache 2.0"),
        LicenceEntry("Multiplatform Markdown Renderer (Mike Penz) and JetBrains markdown", "Apache 2.0"),
        LicenceEntry("AndroidX and Compose", "Apache 2.0"),
        LicenceEntry("Kotlin and kotlinx", "Apache 2.0"),
        LicenceEntry("OkHttp", "Apache 2.0"),
        LicenceEntry("JSch (mwiede fork)", "BSD"),
        LicenceEntry("Bouncy Castle", "MIT"),
        LicenceEntry("ConnectBot termlib", "Apache 2.0"),
        LicenceEntry("libvterm", "MIT"),
        LicenceEntry("Herdr (agent detection rules, resume flags, program list)", "Apache 2.0"),
        LicenceEntry("Inter typeface", "SIL OFL 1.1"),
        LicenceEntry("Agent logos (Simple Icons)", "CC0 1.0; the marks stay their owners' trademarks"),
        LicenceEntry("Agent and tool icons (Herdr desktop app icon set: Simple Icons CC0, LobeHub icons MIT, Lucide ISC, oh-my-pi MIT)", "Apache 2.0 set; owners' trademarks, shown only to say which program runs"),
        LicenceEntry("GitHub Copilot mark (Primer)", "MIT, Copyright (c) GitHub, Inc."),
        LicenceEntry("Agent logos from their own repositories (goose, Continue, Mistral Vibe: Apache 2.0; Kilo, OpenHands: MIT)", "Owners' trademarks, shown only to say which program runs"),
        LicenceEntry("Agent logos from their own sites (Amp, Droid, Kiro, Antigravity, Augment)", "No licence stated; shown only to identify the program, owners' trademarks"),
        LicenceEntry("JetBrains Mono, Iosevka Term (Nerd Font builds)", "SIL OFL 1.1"),
        LicenceEntry("Downloadable terminal fonts (Fira Code, Cascadia Code, Source Code Pro, IBM Plex Mono, Victor Mono: SIL OFL 1.1; Hack: MIT; Meslo LG: Apache 2.0)", "Nerd Fonts patched builds, fetched on demand"),
        LicenceEntry("Symbols Nerd Font Mono", "MIT (icon sets under their own open licences)"),
    )
}

@Composable
fun LicencesScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SettingsHeader("Licences", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SettingsSection("Open source") {
                Licences.ALL.forEach { InfoRow(it.name, it.licence) }
            }
        }
    }
}
