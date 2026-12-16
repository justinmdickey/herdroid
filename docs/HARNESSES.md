# Agent harnesses: how each one's status is known

Herdroid shows a logo and a live status (working, needs you, idle, done) for every agent CLI below, on both servers.

1. **Server first.** herdr-core and the Herdr TUI report a status for the programs they integrate; when they do, that is what the app shows. Both servers' own detection is used as is.
2. **Title first, screen second.** A terminal that reports no status but runs one of these CLIs (recognised by its own name, its foreground process, looking through node/bun/python/uv/sudo/env launchers at their command line, or, for wrappers, its footer) is read from the terminal title it set (Claude's spinner and idle star, Codex's "Action Required", Hermes' hourglass, Qwen, Amp, Grok) and, while the Agents list is open, off its screen every few seconds. This is only a fallback: it never overrides a server status.
3. **Herdr's rules for the agents Herdr knows.** The 22 agents with a detection manifest in Herdr (`herdrdev/herdr`, `distribution/agent-detection`: Amp, Antigravity, Claude, Cline, Codex, Copilot, Cursor, Devin, Droid, Gemini, Grok, Hermes, Kilo, Kimi, Kiro, Letta, Maki, Muse, OpenCode, Pi, Qoder, Qwen) are read with those manifests, bundled unchanged in `app/src/main/resources/agent-detection/` and evaluated by `backend/detect/`. The first table below is therefore Herdr's wording, not ours; see the manifest for the exact rules (regions, priorities, gates). Herdr's rule for a known agent is kept: a screen with something on it and no working or blocked sign is idle (several manifests have no idle rule at all). A title alone or a blank screen gives nothing. To update a manifest, replace the file from Herdr and run the tests; an engine newer than ours (`min_engine_version` above 3) is refused.
4. **Our own patterns for the rest.** Aider, goose, Crush, OpenHands, Mistral Vibe and Continue have no Herdr manifest, so the patterns in the second table stay: the bottom 30 lines, a few case-blind words of the program's own footer or prompt, a screen that matches nothing shows no status rather than a wrong one, blocked before working before idle.

The screens in `app/src/test/resources/screens/` are representative screens written to match each manifest's rules (and, for the older harnesses, each program's documented footer and prompt wording), not captures from live sessions: Herdr publishes no screen corpus. Claude's newer shapes (spinner line, background agents, form footer, MCP dialog, transcript viewer) have their own. Test: `ScreenInferenceTest`; the evaluator itself is covered by `DetectionManifestTest`, ported from the rule semantics in Herdr's own tests.

**The first table below shows the older, hand-written wording and is superseded for the 22 manifest agents.** Where the two disagree (Hermes: `ctrl+c to interrupt`, not `esc to interrupt`; Kimi: `↵ confirm` panels, not `requires approval`; Codex: the `(12s • esc to interrupt)` timer line; Amp: the status footer; Cursor: `Run (once) (y)`; Copilot: an `enter select · esc cancel` footer), the manifest is right.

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

Harnesses that Herdr itself integrates are covered by the server path whether or not they are listed here.

### Added for #72 (wording read from each program's own source, file:line)

| Harness | Logo | Working when the screen has | Needs you when it has | Idle when it has | Fixtures | Evidence |
|---|---|---|---|---|---|---|
| Crush | monogram | `Working!`, `Working...`, `Brrrr...`, `Prrrr...`, `Processing...`, `Thinking...`, `press again to cancel` | `Permission Required`, `Allow for Session` | `Ready!`, `Ready...`, `Ready?`, `Ready for instructions` | `crush-*.txt` | crush `internal/ui/model/ui.go:6274-6288, 4772-4790`, `ui/dialog/permissions_layout.go:174` |
| Kilo | Kilo | `esc` then `interrupt` (`esc again to interrupt`) | `Permission required`, `Allow once`, `Allow always` | `Ask anything` | `kilo-*.txt` | kilocode `packages/tui/src/component/prompt/index.tsx:1801,1490,1892-1899`, `routes/session/permission.tsx:490,515-518` (an OpenCode fork; the key label comes from a configurable keybind) |
| OpenHands | OpenHands | `Working (<n>s` | `Confirm <n> action(s)?` | none verified | `openhands-working/blocked.txt` | OpenHands-CLI `openhands_cli/tui/widgets/status_line.py:79-85`, `panels/confirmation_panel.py:58-80` |
| Mistral Vibe | Mistral | `Send a message to steer` | `Waiting for approval`, `Allow for remainder of this session` | none verified | `vibe-working/blocked.txt` | mistral-vibe `cli-rust/src/ui/chat_input.rs:19`, `approval.rs:215`, `approval/options.rs:12-23` |
| Grok Build | monogram | `Thinking…`, `Running…`, `Waiting for response…`, `Waiting for subagent…` (one ellipsis character), `send a message to interrupt` | `Yes, proceed`, `No, reject (type to add feedback)` | welcome placeholder `Type a message...` | `grok-*.txt` | grok-build `xai-grok-pager/src/views/turn_status.rs:232,503,560,747`, `permission_view.rs:1525,2149`, `welcome/prompt.rs:31` |
| Antigravity | Antigravity | none verified | the trust prompt `Do you trust the contents of this project?` / `Yes, I trust this folder` | none verified | `antigravity-blocked.txt` | antigravity.google/docs/cli and the Google codelab (closed binary: nothing to read) |
| Continue | Continue | `esc to interrupt` | `Allow this tool call?` | `Ask anything, ... / for slash commands` | `continue-*.txt` | continue `extensions/cli/src/ui/components/ActionStatus.tsx:34`, `ToolPermissionRequest.tsx:70`, `ui/UserInput.tsx:786` |

**Status from Herdr only (no screen patterns, nothing verified to read):** Auggie (closed source; the public repo is docs), oh-my-pi, and the missing states above (OpenHands, Vibe and Antigravity idle, Antigravity working). The fixtures are written from the strings above like the older ones, not captured from live sessions: the real programs were not installed.

Crush also emits an OSC 7501 program status (`internal/ui/model/program_status.go`: idle, working, blocked, "Permission required"). Herdroid does not read OSC itself; whether Herdr passes it on is not verified, so Crush uses the screen patterns above.

Gemini CLI was retired by Google in favour of Antigravity (`agy`); `gemini` is still detected and read, since it is still installed widely.

## Slash commands and resuming

Both are per harness and live in code (`SlashCommands.kt`, `Resume.kt`), listed here so a new harness knows what to add.

**Slash picker (the reply box).** Typing `/` as the first character of the reply box offers the harness's own commands (Claude Code, Codex, Pi, Oh-my-pi, Gemini, Qwen, OpenCode, Hermes, Cursor, Aider, Goose, Copilot, Amp, Kimi, Droid, Cline, Kiro, Crush, Mistral Vibe, Antigravity, Auggie). A shell, an editor or an unknown program gets no picker. Custom commands and skills are read over the machine's existing SSH link, read-only, at most 200 entries per folder and one description line each, cached five minutes:

| Harness | Read from (user folder, then the session's folder) |
|---|---|
| Claude Code | `~/.claude/commands/**/*.md`, `~/.claude/skills/*/SKILL.md`, `<cwd>/.claude/{commands,skills}` |
| Codex | `~/.codex/prompts/*.md` (shown as `prompts:name`) |
| Pi | `~/.pi/agent/{prompts,skills}`, `<cwd>/.pi/{prompts,skills}` (skills as `skill:name`) |
| Gemini, Qwen | `~/.gemini/commands/*.toml` / `~/.qwen/commands/*.toml`, `<cwd>/.gemini/commands` / `<cwd>/.qwen/commands` |
| OpenCode | `~/.config/opencode/command(s)`, `<cwd>/.opencode/command(s)` |
| Cursor | `~/.cursor/commands`, `<cwd>/.cursor/commands` |
| Hermes | `~/.hermes/skills/*/SKILL.md` |
| Crush | `~/.config/crush/commands`, `~/.crush/commands`, `<cwd>/.crush/commands`; skills `~/.config/crush/skills`, `<cwd>/.crush/skills` |
| Kilo | `<cwd>/.kilo/command`, `<cwd>/.kilo/skills` (user folder unverified) |
| Antigravity | skills `<cwd>/.agents/skills/*/SKILL.md`, `~/.gemini/antigravity-cli/skills` |
| Auggie | `<cwd>/.augment/commands/*.md` |

Mistral Vibe and Antigravity also have their built-in command lists. Not read (folder or format unverified): OpenHands, Grok Build, Continue, user-level Kilo and Auggie.

**Resume (New session, "Conversation").** One flag set per harness, appended after the program name:

| Harness | Continue last | Pick in terminal | A listed conversation |
|---|---|---|---|
| Claude Code | `--continue` | `--resume` | `--resume <id>` (listed by the app from `~/.claude/projects/<folder>`) |
| Codex | `resume --last` | `resume` | |
| Pi | `--continue` | `--resume` | |
| OpenCode | `--continue` | | |
| Gemini | `--resume` | | |
| Hermes | `--continue` | | |
| Crush, Kilo | `--continue` | | `--session <id>` |
| OpenHands | `--resume --last` | `--resume` | `--resume <id>` |
| Mistral Vibe | `--continue` | `--resume` | `--resume <id>` |
| Grok Build | `--continue` | `--resume` | `--resume <id>` |
| Antigravity | `--continue` | `/resume` inside the TUI | `--conversation <id>` |
| Continue | `--resume` | | |

The flags come from each program's documented command line, not from runs against the real programs; the dummy binaries in the test containers only echo their arguments.

## Chat transcripts (agent screen)

The agent screen reads the agent's own transcript over the same SSH link and shows it as a chat. Screen text stays the fallback.

- **Claude Code** (verified against real files): `~/.claude/projects/<cwd with non-alphanumerics as "-">/<session id>.jsonl`. Sidechain and meta lines are skipped.
- **Codex** (NOT verified: written from the documented rollout shape, no real rollout was captured): `~/.codex/sessions/YYYY/MM/DD/rollout-*-<id>.jsonl`, matched by the folder in its first line. It is only trusted while the parse-health check passes.
- **Pi** (verified from source, not from a captured file): `~/.pi/agent/sessions/--<folder>--/<time>_<id>.jsonl` (folder = path without its first slash, `/` `\` `:` as `-`; `PI_CODING_AGENT_DIR` moves the root). A `session` header line, then one tree entry per line; `message` entries carry user / assistant (text, thinking, toolCall blocks) / toolResult / bashExecution messages. Source: `packages/coding-agent/src/core/session-manager.ts` (session format v3) and `packages/ai/src/types.ts` in badlogic's pi-mono. Entries of an abandoned branch are shown too (the file is read top to bottom). A real capture needs a model reply, which needs an API key, so none was taken.
- **Hermes** (verified from source, not from a captured database): conversations live in SQLite, `~/.hermes/state.db` (`HERMES_HOME` moves it): `sessions` (has `cwd`) and `messages` (`role`, `content`, `tool_calls` as OpenAI-style JSON, `tool_call_id`, `reasoning`). Source: `persistence/sqlite/_schema_ddl.py` in NousResearch/hermes-agent. A database cannot be tailed by bytes, so the reader runs a short read-only `python3` script on the machine (needs `python3`, which Hermes itself needs) that prints the rows after the last id seen as JSON lines. No python3 there: the screen text shows.
- Parsers are versioned and tolerant. If more than a fifth of lines are unreadable, or no messages come out of a long file, the chat steps aside and Diagnostics shows what was seen.
- Approve and Deny always come from Herdr's state, never from the transcript.
