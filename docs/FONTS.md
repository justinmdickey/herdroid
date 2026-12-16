# Terminal fonts

Settings > Terminal font. Every font is a Nerd Font (patched, monospaced build) so prompts and agent tools can draw their icons; Symbols Nerd Font Mono and the system monospace sit behind each one as fallbacks. Only SIL OFL, MIT and Apache licensed fonts are offered. Ubuntu Mono (Ubuntu Font Licence) and fonts without a Nerd Font build in the pinned release (Geist Mono, Commit Mono, Maple Mono, Monaspace) are not offered yet; any of them can be imported as a file.

| Font | Licence | How | Source file and sha256 (start) |
|---|---|---|---|
| JetBrains Mono | SIL OFL 1.1 | bundled | Nerd Fonts v3.4.0 JetBrainsMono/Ligatures |
| Iosevka Term | SIL OFL 1.1 | bundled, subset to Latin, symbols, box drawing and the full Nerd Font private-use ranges (13 MB to 4 MB per weight) | Nerd Fonts v3.4.0 IosevkaTerm |
| Fira Code | SIL OFL 1.1 | download on demand | `FiraCode/Regular/FiraCodeNerdFontMono-Regular.ttf` `ad88c69cb6a4…` |
| Cascadia Code | SIL OFL 1.1 | download on demand | `CascadiaCode/CaskaydiaCoveNerdFontMono-Regular.ttf` `32aa528c1d9b…` |
| Hack | MIT / Bitstream Vera | download on demand | `Hack/Regular/HackNerdFontMono-Regular.ttf` `03e60d3c1a9f…` |
| Source Code Pro | SIL OFL 1.1 | download on demand | `SourceCodePro/SauceCodeProNerdFontMono-Regular.ttf` `6d687bfc41b4…` |
| Meslo LG | Apache 2.0 | download on demand | `Meslo/M/Regular/MesloLGMNerdFontMono-Regular.ttf` `a440f036bcb2…` |
| IBM Plex Mono | SIL OFL 1.1 | download on demand | `IBMPlexMono/Mono/BlexMonoNerdFontMono-Regular.ttf` `f9892505b7cd…` |
| Victor Mono | SIL OFL 1.1 | download on demand | `VictorMono/Regular/VictorMonoNerdFontMono-Regular.ttf` `bad3a8b6a85f…` |
| System monospace | Android | built in | none |
| Imported font | your own file | Import a font file (.ttf/.otf) | copied to the app's private storage |

Downloads come from `https://github.com/ryanoasis/nerd-fonts/raw/v3.4.0/patched-fonts/`, are written to a temporary file, checked against the sha256 in the catalog and only then moved into place. A font whose files are missing or fail to load falls back to the bundled JetBrains Mono. Tests: `FontStoreTest` (fake server, wrong checksum, 404, fallback, import).

The cell-based terminal draws one character per cell, so programming ligatures are not drawn in the live terminal; fonts with ligatures are still fine to use.
