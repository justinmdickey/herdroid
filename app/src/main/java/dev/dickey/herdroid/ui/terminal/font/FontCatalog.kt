package dev.dickey.herdroid.ui.terminal.font

/** One file of a font: where to get it and the sha256 it must have. */
class FontFile(val name: String, val url: String, val sha256: String)

/** Where a font comes from. */
sealed interface FontSource {
    /** Shipped inside the app (assets/fonts). */
    class Bundled(val regular: String, val bold: String) : FontSource
    /** Fetched on demand from the project's official release and cached on the phone. */
    class Download(val regular: FontFile, val bold: FontFile) : FontSource
    /** Imported by the user from a .ttf/.otf. */
    data object Custom : FontSource
    /** Android's own monospace. */
    data object System : FontSource
}

class TerminalFont(val id: String, val name: String, val source: FontSource, val licence: String, val note: String = "")

/**
 * The fonts the terminal can use. Every one is a Nerd Font (the patched, monospaced "Mono" build) so the icons agent CLIs and prompts
 * print draw as icons. Only SIL OFL, MIT and Apache licences are offered: Ubuntu Mono (Ubuntu Font Licence) is left out. Downloads come
 * from the Nerd Fonts release v3.4.0 and are checked against the sha256 below before they are kept.
 */
object FontCatalog {
    const val DEFAULT_ID = "jetbrains-mono"
    const val SYSTEM_ID = "system"
    const val CUSTOM_ID = "custom"
    const val RELEASE_BASE = "https://github.com/ryanoasis/nerd-fonts/raw/v3.4.0/patched-fonts/"

    private fun download(id: String, name: String, licence: String, regular: String, regularSha: String, bold: String, boldSha: String, note: String) =
        TerminalFont(id, name, FontSource.Download(
            FontFile(id + "-regular.ttf", RELEASE_BASE + regular, regularSha), FontFile(id + "-bold.ttf", RELEASE_BASE + bold, boldSha),
        ), licence, note)

    val all: List<TerminalFont> = listOf(
        TerminalFont("jetbrains-mono", "JetBrains Mono", FontSource.Bundled("fonts/jbmono-regular.ttf", "fonts/jbmono-bold.ttf"), "SIL OFL 1.1", "Nerd Font, ligatures"),
        TerminalFont("iosevka-term", "Iosevka Term", FontSource.Bundled("fonts/iosevkaterm-regular.ttf", "fonts/iosevkaterm-bold.ttf"), "SIL OFL 1.1", "Nerd Font, narrow"),
        download("fira-code", "Fira Code", "SIL OFL 1.1", "FiraCode/Regular/FiraCodeNerdFontMono-Regular.ttf", "ad88c69cb6a497db9f2714e4b414817aabbee621484a1560bfdb3fd73abdd564", "FiraCode/Bold/FiraCodeNerdFontMono-Bold.ttf", "bd014a21f3cd64203dd0850437091d716e929a4518b0e5848d6d3ad6af12b21d", "Nerd Font, ligatures"),
        download("cascadia-code", "Cascadia Code", "SIL OFL 1.1", "CascadiaCode/CaskaydiaCoveNerdFontMono-Regular.ttf", "32aa528c1d9be2240ceac90aa05f4e554679cabeb11b93684eb24ec4930bd0ea", "CascadiaCode/CaskaydiaCoveNerdFontMono-Bold.ttf", "3b7960d16d56bc3e0fd109c3f0e18b0ef547c863144dbf79e2ec71ab6ff3dd1e", "Nerd Font, ligatures"),
        download("hack", "Hack", "MIT / Bitstream Vera", "Hack/Regular/HackNerdFontMono-Regular.ttf", "03e60d3c1a9f8bef4e1f78836f80aacb9ec005260a6b094f5bfc10043bb115ab", "Hack/Bold/HackNerdFontMono-Bold.ttf", "711084fdea9f9eb4e5dbca372a19e6a5af996fc88bfce55918eeef560f0f6722", "Nerd Font"),
        download("source-code-pro", "Source Code Pro", "SIL OFL 1.1", "SourceCodePro/SauceCodeProNerdFontMono-Regular.ttf", "6d687bfc41b42de0984ff58c43bf98115472027337a2e0980e8b1ecabe466099", "SourceCodePro/SauceCodeProNerdFontMono-Bold.ttf", "8cd3f451c85b9d656b4e4c47ca9f8a9704ee0f4e711c8b399fa29494865cf678", "Nerd Font"),
        download("meslo-lg", "Meslo LG", "Apache 2.0", "Meslo/M/Regular/MesloLGMNerdFontMono-Regular.ttf", "a440f036bcb21a13b9c0b6852d2e53a5df4752d5be4de318046fab4c52d7ce55", "Meslo/M/Bold/MesloLGMNerdFontMono-Bold.ttf", "c76da4d9fca24be442437f4f7cbae99acad21971f81543588c7f9da14e8ce8ec", "Nerd Font, medium line gap"),
        download("ibm-plex-mono", "IBM Plex Mono", "SIL OFL 1.1", "IBMPlexMono/Mono/BlexMonoNerdFontMono-Regular.ttf", "f9892505b7cd6e9d29f9ba0924da73df023714adf6dbe6d8f920d47b8930fcef", "IBMPlexMono/Mono/BlexMonoNerdFontMono-Bold.ttf", "565b42d837b5121627d57cfd57338be32254c58a1b770468c3380b1f78de2aa4", "Nerd Font"),
        download("victor-mono", "Victor Mono", "SIL OFL 1.1", "VictorMono/Regular/VictorMonoNerdFontMono-Regular.ttf", "bad3a8b6a85f6e4843864248e257af39645d5ca73ce06a73f0485e33d8569a86", "VictorMono/Bold/VictorMonoNerdFontMono-Bold.ttf", "6d0087b7c25d3fefd504d6e9a276cb32f7d67ce11e0b07fe403c1c5bc541f54b", "Nerd Font, italic-leaning"),
        TerminalFont(SYSTEM_ID, "System monospace", FontSource.System, "Android", "Plus Nerd icons"),
    )

    /** The font the user imported. Listed in the picker only once a file is there. */
    val custom = TerminalFont(CUSTOM_ID, "Imported font", FontSource.Custom, "from your own file")

    fun byId(id: String?): TerminalFont? = all.firstOrNull { it.id == id } ?: custom.takeIf { id == CUSTOM_ID }
}
