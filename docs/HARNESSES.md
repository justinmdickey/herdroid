# Agent harnesses: how each one's status is known

Herdroid shows a logo and a live status (working, needs you, idle, done) for every agent CLI below, on both servers.

1. **Server first.** herdr-core and the Herdr TUI report a status for the programs they integrate; when they do, that is what the app shows. Both servers' own detection is used as is.
2. **Screen fallback.** A terminal that reports no status but runs one of these CLIs (recognised by its own name, its foreground process, or, for node/python wrappers, its footer) is read off its screen every few seconds while the Agents list is open. This is only a fallback: it never overrides a server status.
3. **Unknown means no status.** Only the bottom 30 lines count, patterns are a few case-blind words of each program's own footer or prompt so they survive version changes, and a screen that matches nothing shows no status rather than a wrong one. Blocked is checked before working, working before idle.

The fixtures in `app/src/test/resources/screens/` are representative screens written from each program's documented footer and prompt wording, not captures from live sessions. Test: `ScreenInferenceTest`.

| Harness | Logo | Working when the screen has | Needs you when it has | Idle when it has | Fixtures |
|---|---|---|---|---|---|
| Claude Code | Claude | `esc to interrupt` | `Do you want to proceed?` | `? for shortcuts` | `claude-working/blocked/idle.txt` |
| Codex | Codex | `esc to interrupt` | `Would you like to run the following command` | `% context left` | `codex-working/blocked/idle.txt` |
| Gemini CLI | Gemini | `esc to cancel` | `Allow execution of` | `Type your message or @path` | `gemini-working/blocked/idle.txt` |
| OpenCode | OpenCode | `esc interrupt` | `Permission required / Allow once` | `ctrl+p commands, tab agents` | `opencode-working/blocked/idle.txt` |
| Pi | Pi | `Working...` | `Allow this command? [y/n]` | `ctrl+c to clear` | `pi-working/blocked/idle.txt` |
| Cursor agent | Cursor | `ctrl+c to stop` | `Run this command? / (y) Run` | `Add a follow-up` | `cursor-working/blocked/idle.txt` |
| Aider | Aider | `Waiting for ... model` | `(Y)es/(N)o` | `bare > prompt` | `aider-working/blocked/idle.txt` |
| Goose | Goose | `Goose is working` | `Goose would like to call the above tool` | `( O)>` | `goose-working/blocked/idle.txt` |
| Amp | Amp | `Running tools / esc to cancel` | `Waiting for approval` | `Ctrl+O for help` | `amp-working/blocked/idle.txt` |
| Qwen Code | Qwen | `esc to cancel` | `Allow execution of` | `Type your message or @path` | `qwen-working/blocked/idle.txt` |
| Kimi | Kimi | `ctrl-c to interrupt` | `requires approval` | `Send a message` | `kimi-working/blocked/idle.txt` |
| Hermes | Hermes | `esc to interrupt` | `Dangerous command / Allow once` | `type your message` | `hermes-working/blocked/idle.txt` |
| Copilot CLI | Copilot | `Esc to cancel` | `Do you want to run this command` | `Type @ to mention files` | `copilot-working/blocked/idle.txt` |
| Droid | Droid | `esc to stop` | `Execute this command` | `? for help` | `droid-working/blocked/idle.txt` |
| Cline CLI | Cline | `Cline is thinking` | `Let Cline use` | `Type a message` | `cline-working/blocked/idle.txt` |
| Kiro | Kiro | `Thinking...` | `Allow this action? [y/n/t]` | `ask a question or describe a task` | `kiro-working/blocked/idle.txt` |

Crush is recognised (name and logo) and reports through the server where Herdr supports it; it has no screen patterns yet. Harnesses that Herdr itself integrates are covered by the server path whether or not they are listed here.

## Slash commands and resuming

Both are per harness and live in code (`SlashCommands.kt`, `Resume.kt`), listed here so a new harness knows what to add.

**Slash picker (the reply box).** Typing `/` as the first character of the reply box offers the harness's own commands (Claude Code, Codex, Pi, Oh-my-pi, Gemini, Qwen, OpenCode, Hermes, Cursor, Aider, Goose, Copilot, Amp, Kimi, Droid, Cline, Kiro, Crush). A shell, an editor or an unknown program gets no picker. Custom commands and skills are read over the machine's existing SSH link, read-only, at most 200 entries per folder and one description line each, cached five minutes:

| Harness | Read from (user folder, then the session's folder) |
|---|---|
| Claude Code | `~/.claude/commands/**/*.md`, `~/.claude/skills/*/SKILL.md`, `<cwd>/.claude/{commands,skills}` |
| Codex | `~/.codex/prompts/*.md` (shown as `prompts:name`) |
| Pi | `~/.pi/agent/{prompts,skills}`, `<cwd>/.pi/{prompts,skills}` (skills as `skill:name`) |
| Gemini, Qwen | `~/.gemini/commands/*.toml` / `~/.qwen/commands/*.toml`, `<cwd>/.gemini/commands` / `<cwd>/.qwen/commands` |
| OpenCode | `~/.config/opencode/command(s)`, `<cwd>/.opencode/command(s)` |
| Cursor | `~/.cursor/commands`, `<cwd>/.cursor/commands` |
| Hermes | `~/.hermes/skills/*/SKILL.md` |

**Resume (New session, "Conversation").** One flag set per harness, appended after the program name:

| Harness | Continue last | Pick in terminal | A listed conversation |
|---|---|---|---|
| Claude Code | `--continue` | `--resume` | `--resume <id>` (listed by the app from `~/.claude/projects/<folder>`) |
| Codex | `resume --last` | `resume` | |
| Pi | `--continue` | `--resume` | |
| OpenCode | `--continue` | | |
| Gemini | `--resume` | | |
| Hermes | `--continue` | | |

The flags come from each program's documented command line, not from runs against the real programs; the dummy binaries in the test containers only echo their arguments.
