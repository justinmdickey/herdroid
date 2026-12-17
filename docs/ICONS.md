# Agent logos: sources and licences

**Since 2026-12-16 the marks come from upstream's curated set**, not from our own conversions: the Herdr desktop app's `defaults/icons/` (https://github.com/herdrdev/herdr-app, Apache-2.0). Its LICENSES.md names the sources: Simple Icons (CC0), LobeHub icons (MIT), Lucide (ISC), oh-my-pi (MIT). Full notices are in `licenses/THIRD-PARTY-NOTICES-icons.md`. Path text is upstream's as published (viewBox kept for the few that are not 24 x 24; multi-colour icons are drawn in one colour, and Codex's white tile path is left out). From upstream: Claude Code, Codex, Gemini, Cursor, Ollama, OpenCode, Kimi, Copilot, goose, Amp, Hermes, Grok, Pi, oh-my-pi, Crush (heart with eyes and mouth cut out), Qoder, Mastra Code, Muse, Command Code, Node, Python, Vim, Neovim, Helix, tmux. Devin comes from LobeHub icons (`static-svg/icons/devin.svg`, MIT). Not in upstream and kept as below: the rest of this file's tables. Aider has no vector mark anywhere, so its traced favicon "a" stays. Not used: upstream's `prime-agent` (a wordmark, not a mark). Tiles keep our colours except where upstream's file carries one (Kimi 1783FF, Amp F34E3F). Neovim's Simple Icons entry has its own CC-BY-SA-3.0 note; upstream ships it as CC0 and we follow upstream.

The older notes below describe where each mark came from before that change and still apply to marks not listed above.

Where each logo in the app comes from. Rule: a real mark for every program where a published SVG exists; a monogram where none does. Nothing was traced or redrawn: every outline is converted from the owner's published file (background tile dropped, colours reduced to one fill, scaled to 24 x 24 and centred). Marks under a code licence (Apache-2.0, MIT) or with no stated terms are used only to say which program a terminal runs, never as Herdroid's own branding; their owners keep the trademarks.

## Source of the outlines

[Simple Icons](https://github.com/simple-icons/simple-icons) 16.41.0, fetched from the npm package (`icons/<slug>.svg`, `data/simple-icons.json`). Checked on 2026-12-16. This version has `pi`, `claudecode`, `githubcopilot`, `mistralai` and `warp`, which older notes here said it lacked (its `hermes` is a German parcel service, not Nous Hermes, and is never used):

- The repository `LICENSE.md` is **CC0 1.0 Universal**, and the package's `package.json` says `"license": "CC0-1.0"`.
- `data/simple-icons.json` carries a per-icon `license` field for the few icons that have their own. **Icons with one were not used** except GitHub Copilot (MIT, from Primer; its notice is in Settings, Licences): Git (CC-BY-3.0), Neovim (CC-BY-SA-3.0), GNU Emacs (GPL-2.0-or-later), GNU Bash (MIT) get a monogram or the terminal glyph instead.
- The outlines are 24 x 24 single paths, copied into `ui/logo/MarkPaths.kt` (Claude Code, Pi and Copilot are fitted to the full box with the same shape). The tile colour is the icon's published `hex`.
- CC0 covers the drawing, not the brand: each mark is still its owner's trademark. Herdroid shows it only to say which program a terminal runs.

| Program | Simple Icons slug | Tile hex | Licence |
|---|---|---|---|
| Claude Code | `claudecode` | D97757 | CC0 1.0 |
| Pi | `pi` | 000000 (shown neutral) | CC0 1.0 |
| Copilot | `githubcopilot` | 000000 (shown neutral) | MIT (Primer) |
| Gemini | `googlegemini` | 8E75B2 | CC0 1.0 |
| Cursor | `cursor` | 000000 (shown neutral) | CC0 1.0 |
| Ollama | `ollama` | 000000 (shown neutral) | CC0 1.0 |
| OpenCode | `opencode` | 000000 (shown neutral) | CC0 1.0 |
| Cline | `cline` | 18181B (shown neutral) | CC0 1.0 |
| Qwen | `qwen` | 6950EF | CC0 1.0 |
| Kimi | `kimi` | 000000 (shown neutral) | CC0 1.0 |
| Windsurf | `windsurf` | 0B100F (shown neutral) | CC0 1.0 |
| DeepSeek | `deepseek` | 5786FE | CC0 1.0 |
| Vim | `vim` | 019733 | CC0 1.0 |
| Helix | `helix` | 281733 (shown neutral) | CC0 1.0 |
| Python | `python` | 3776AB | CC0 1.0 |
| Node | `nodedotjs` | 5FA04E | CC0 1.0 |
| tmux | `tmux` | 1BB91F | CC0 1.0 |

"Shown neutral": a near-black brand colour would disappear on the dark theme's black ground, so the tile is the app's own neutral grey and the mark takes the text colour (`BrandColors.tile`).

## Converted from the owner's own SVG

Not in Simple Icons. Each was downloaded from the URL below on 2026-12-16 and converted to one silhouette; if the source has several colours only its shape is kept.

| Program | Source | Terms | What was kept |
|---|---|---|---|
| Kilo | https://github.com/Kilo-Org/kilocode `packages/kilo-console/public/kilo-logo.svg` | MIT (repo) | the pixel glyph, without its black square; tile is its yellow FAF74F |
| goose | https://github.com/block/goose `ui/desktop/src/images/icon.svg` | Apache-2.0 (repo) | the goose, without its white tile |
| Amp | https://ampcode.com/press-kit `/logo-light.svg` | none stated | the "amp" wordmark path (wide, so small in its tile) |
| Droid | https://factory.ai/favicon.svg | none stated | the Factory mark (no Droid-specific mark exists), without its dark square |
| Kiro | https://kiro.dev/icon.svg | none stated | the mascot, eyes cut out (even-odd); tile is its purple 9046FF |
| Antigravity | https://antigravity.google/favicon.svg | none stated | the arch of its mask, not the multi-colour glow; tile 3186FF from the file |
| OpenHands | https://github.com/OpenHands/OpenHands `src/assets/branding/openhands-logo.svg` | MIT (repo) | the two hands and rays; the two invisible `transparent` paths dropped |
| Continue | https://github.com/continuedev/continue `extensions/intellij/.../icons/continue.svg` | Apache-2.0 (repo) | the hexagon mark; tile is its grey 6C707E from the file |
| Mistral Vibe | https://github.com/mistralai/mistral-vibe `distribution/zed/icons/mistral_vibe.svg` | Apache-2.0 (repo) | the pixel-block mark; tile is Mistral's orange FA520F (Simple Icons `mistralai`) |
| Auggie | https://www.augmentcode.com/favicon.svg | none stated | the Augment mark (the company's; no Auggie-specific one) |

## Traced from official artwork (2026-12-16)

These have no usable vector mark, so the owner's own artwork was thresholded to one colour and traced with potrace (the one exception to "nothing was traced"). Small specks dropped; each fitted to 24 x 24.

| Program | Source | Terms |
|---|---|---|
| Hermes | NousResearch/hermes-agent `assets/icon-master.svg`, the illustration (white tile dropped) | repo LICENSE is MIT (Copyright 2025 Nous Research; the OAuth-credentials notice does not concern artwork); trademark stays Nous's. Tile bronze CD7F32 from its TUI theme |
| Grok | xAI / SpaceXAI symbol, `media.x.ai/v1/website/spacexai-symbol-black-transparent-*.png` | terms unstated, identification only; neutral tile |
| Aider | aider.chat `assets/icons/android-chrome-192x192.png`, the pixel "a" | Apache-2.0 (Aider-AI/aider site assets) |
| Crush | Charm `charm-crush.png` banner: the pixel heart only (the wordmark does not reduce to a mark) | terms unstated (code is FSL-1.1-MIT); identification only |
| Codex | the OpenAI blossom, Wikimedia Commons `ChatGPT-Logo.svg` (Codex has no mark of its own) | OpenAI trademark; identification only |
| oh-my-pi | can1357/oh-my-pi `assets/icon.svg` (pi with plug) as one silhouette; tile orange F97316 from the file | MIT repo |

"None stated": the page grants no licence either way, so the mark is used only to identify the tool and nobody's endorsement is implied. If an owner objects it comes out for a monogram.

## Monograms

No usable SVG exists for these, or it cannot be reduced to a clean mark, so they get one or two letters on a tile. **The colours are picked by Herdroid, not the brands' own.** Nothing here claims an official colour.

- Codex: OpenAI publishes its logos only as PNG/WebP and asks for permission to use them. Crush (Charm) and Grok Build (SpaceXAI): PNG only. Aider: its logo is a text wordmark with an embedded font, no standalone mark.
- Hermes was a monogram until 2026-12-16; see the traced marks below. Simple Icons' `hermes` is a different company (a parcel service) and is never used.
- oh-my-pi, Devin, Mastra Code, Qoder, Letta, Maki, Muse, Neovim: no mark looked for or none free to use.
- PiG and DeepSeek Harness (`pig`, `dsh-tui`, names from Herdr's program list): monograms chosen by Herdroid; no mark in the app.

## Shells and unknown programs

A plain shell, and any program the app does not recognise, gets the app's own terminal glyph (`HerdroidIcons.Terminal`) on a neutral tile.

## Detection

`AgentProgram.of(app, program)`: the program's name for itself (herdr-core `status.app`, the Herdr TUI's detected agent) first, then the foreground process name (herdr-core `foreground.name`). Whole words only, lower case, folder and `.exe` dropped, so `pip` is never `pi`. The names the Herdr TUI knows are in its `src/detect/mod.rs` (`Agent::ALL`); herdr-core's are whatever the program reports.

## Adding one

1. Find the slug in Simple Icons; read its entry in `data/simple-icons.json`. Use it only if it has no `license` field or a licence that needs no notice. 2. Paste its path into `MarkPaths.kt`, add it to `markPath()` and `BrandColors.MARKED` (marks with holes cut by the even-odd rule go in `evenOddMarks`). 3. Add the row to the table above.
