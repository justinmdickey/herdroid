# Agent logos: sources and licences

Where each logo in the app comes from. Rule: a published outline only from a source with a permissive licence that was read, otherwise a monogram. Nothing was traced, redrawn or taken from a program's own repository.

## Source of the outlines

[Simple Icons](https://github.com/simple-icons/simple-icons) 16.41.0, fetched from the npm package (`icons/<slug>.svg`, `data/simple-icons.json`). Checked on 2026-12-16:

- The repository `LICENSE.md` is **CC0 1.0 Universal**, and the package's `package.json` says `"license": "CC0-1.0"`.
- `data/simple-icons.json` carries a per-icon `license` field for the few icons that have their own. **Icons with one were not used**: Git (CC-BY-3.0), Neovim (CC-BY-SA-3.0), GNU Emacs (GPL-2.0-or-later), GitHub Copilot (MIT), GNU Bash (MIT). Those programs get a monogram or the terminal glyph instead.
- The outlines are 24 x 24 single paths, copied into `ui/logo/MarkPaths.kt` unchanged. The tile colour is the icon's published `hex`.
- CC0 covers the drawing, not the brand: each mark is still its owner's trademark. Herdroid shows it only to say which program a terminal runs.

| Program | Simple Icons slug | Tile hex | Licence |
|---|---|---|---|
| Claude Code | `claude` | D97757 | CC0 1.0 |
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

## Monograms

No Simple Icons mark exists for these (checked: the slugs `openai`, `aider`, `goose`, `hermes`, `xai`/`grok` and `ampcode` do not exist in 16.41.0). The slug `amp` exists but is Google's AMP, not the coding agent, so it was not used. They get one or two letters on a tile. **The colours are picked by Herdroid, not the brands' own**, except the tile colours in the table above. Nothing here claims an official colour.

Codex, Pi, oh-my-pi, Copilot, Hermes, Aider, goose, Amp, Droid, Grok, Kiro, Kilo, Devin, Antigravity, Mastra Code, Qoder, Letta, Maki, Muse, Neovim.

## Shells and unknown programs

A plain shell, and any program the app does not recognise, gets the app's own terminal glyph (`HerdroidIcons.Terminal`) on a neutral tile.

## Detection

`AgentProgram.of(app, program)`: the program's name for itself (herdr-core `status.app`, the Herdr TUI's detected agent) first, then the foreground process name (herdr-core `foreground.name`). Whole words only, lower case, folder and `.exe` dropped, so `pip` is never `pi`. The names the Herdr TUI knows are in its `src/detect/mod.rs` (`Agent::ALL`); herdr-core's are whatever the program reports.

## Adding one

1. Find the slug in Simple Icons; read its entry in `data/simple-icons.json`. Use it only if it has no `license` field or a licence that needs no notice. 2. Paste its path into `MarkPaths.kt`, add it to `markPath()` and `BrandColors.MARKED`. 3. Add the row to the table above.
