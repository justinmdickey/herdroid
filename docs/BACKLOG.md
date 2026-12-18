# Herdroid feature-parity backlog (vs the Herdr desktop app)

Written 2026-12-15. Research only; nothing in the Herdroid repo was touched.

## 0. Scope, sources, caveats

- **Desktop app** = `herdrdev/herdr-app` (public, Apache-2.0, Rust/GPUI; cloned at its 0.1.21 state, 2026-12-08). It is a UI on top of **herdr-core**. Sources used: its `README.md`, `CHANGELOG.md`, `docs/commands.md`, `docs/labels.md`, `src/SKILL.md`, and the shipped mods in `defaults/mods/*` (agents, spaces, tabs, peek, changes, files, worktree, new-menu, machine-add, toast, menu). Paths below are relative to that repo unless prefixed `core:` (`herdrdev/herdr-core`, v0.1.23, `schema/hc.openrpc.json`, `docs/*.md`) or `tui:` (`herdrdev/herdr`, v0.9.5).
- **Official Herdr Mobile** (iOS and Android, closed source, herdr-core only; `herdr.dev/mobile`) is used as a hint for what the desktop owner thinks belongs on a phone. Its exact Android package id: not found (two ids seen in earlier research).
- The desktop app talks to core over a local socket and uses core **documents** and **labels** for shared state. Everything a phone can do goes through the same API (`hc connect` over SSH), which Herdroid already uses.
- Herdroid today (from README, CHANGELOG incl. Unreleased, and `app/src/main/java/dev/dickey/herdroid/**`): inbox sorted by state; agent screen with screen text, reply box, drafts, quick keys, Approve/Deny with send guard; live terminal (termlib, resize, scrollback, selection, font size, view-only on TUI, auto-reconnect); machines add/edit/delete; alerts with Approve/Deny/Reply from a foreground service; demo mode; updater; theme/accent; herdr-core and Herdr TUI backends, merged into one machine. Core methods it calls (grep of `CoreBackend`): `events.subscribe, server.status, templates.list, terminal.interrupt/keys/kill/label/list/read/rm/run/send` plus `hello`, `terminal.attach`.
- **In progress** (uncommitted or in the Unreleased changelog; treated as such below): New session screen, "Other terminals" group, one machine for hosts running both servers, view-only TUI terminal, auto-reconnect, rename and end sessions.
- Inferred items are marked *(inferred)*. "Not found" means I looked and did not find it.

Status legend: **Have**, **Partial**, **In progress**, **Missing**, **N/A** (no sense on a phone; reason given).

## 1. Desktop feature inventory and Herdroid comparison

### 1.1 Agents and status

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Agents sidebar | One list of agents from all spaces, including workers started by other agents | `README.md` "Find your work"; `defaults/mods/agents/main.js` | Have (inbox) |
| Status model | working / blocked / done / idle (+ error); `done` = finished and not yet looked at | `README.md`; `docs/labels.md` | Partial: has Done, but "done" never clears by looking (no seen state) |
| Shared seen state | `herdr.seen=<turn>` label on the terminal; looking on any client clears "done" on all; "mark unread" writes `turn-1` | `docs/labels.md` | Missing |
| Pinned agents | `herdr.pinned=1` label; pinned go first, synced across clients | `docs/labels.md`; `terminal.pin` in `docs/commands.md` | Missing |
| Sort modes | "Priority" (blocked first, then done, working) and "Grouped by space" | `defaults/mods/agents/main.js` (SORTS) | Partial: one fixed priority order, no grouping |
| Sub-agents / helpers | Workers started by an agent nest under their parent; the parent takes its most urgent child's place in the list; folded or shown by setting | `agents/main.js` header comment; 0.1.19 changelog; core `Terminal.parent`, `events.subscribe {children_of}` | Missing (every terminal is a flat row) |
| Clean agent titles | Strips spinner glyphs and status marks from agent-set titles ("⠋ Thinking" becomes "Thinking") | `agents/main.js` `clean()`; 0.1.15/0.1.18 changelog | Missing (inferred: shows `task` as given) |
| Program recognition and icons | Names and icons for Claude Code, Codex, Pi, OpenCode, Cursor, Copilot, Amp, Grok, Goose, omp and more; list of shells and interpreters to see through | `defaults/programs.json` | Partial: new-session offers known CLIs; the list rows show no icons |
| Jump to agent by position | `agent.select`, `agent.next/prev`, `agent.focus` | `docs/commands.md` | N/A (keyboard); tapping a row is the equivalent |
| Peek | Open a worker that has no pane over your tab; keep it as a tab if wanted | `README.md`; `defaults/mods/peek` | Have (any terminal opens from the list) |
| Terminal address links | `t7` / `vps/t7` in terminal text is Ctrl-clickable to peek | `README.md` | Missing |
| Error state | core `status.state=error` shown as blocked-like | `agents/main.js` RANK/`error` | Have |

### 1.2 Spaces, tabs, panes

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Spaces | A space = work on one machine, usually one repo; unnamed space follows first terminal's folder; color dots or letters | `README.md`; `defaults/mods/spaces`; 0.1.19 | Missing. Desktop state lives in core doc `herdr-app` (`spaces[].{id,name,folder,tabs[].{id,name,root}}`) and labels `herdr.space`, `herdr.tab` on terminals (`src/SKILL.md`: "A terminal started with hc opts into the window with `herdr.space=<id>`, `herdr.tab=<id>`") |
| Tabs | Tabs in a space, auto-named after the program, rename, move, overflow counts | `defaults/mods/tabs`; `tab.*` in `docs/commands.md` | Missing |
| Panes / splits | Split a tab into terminal or mod panes, resize, swap, zoom | `pane.split/resize/swap/zoom`; 0.1.17 | Missing; split editing is N/A on a phone (small screen); a read-only pane map is useful |
| Reorder / rename / close spaces and tabs | `space.move/rename/close`, `tab.move/rename/close` | `docs/commands.md` | Missing; writing the `herdr-app` doc from a phone risks fights with the desktop (inferred from Heeler's ADR note that the app "answers a conflicting write by replacing its own layout") |
| Pane names | `pane.rename` | 0.1.17 | N/A until panes are shown |
| Layouts and window chrome | Switchable layouts (Herdr, Terminals, Herdr 98), pane gaps, corners, blur, sidebar rail | `defaults/layouts`; `layout.*` | N/A (desktop window management) |

### 1.3 Terminals

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Live terminal | Full emulator view of any terminal | core `terminal.attach` | Have |
| Terminal text search | Find bar over screen and scrollback, per-terminal query | `src/SKILL.md`, `terminal.search` | Done (live terminal and screen text) |
| Selection and copy | Cell/word/line select, copy, copy-on-select option, select-all | `terminal.select*`, 0.1.16/0.1.18 | Partial (select + copy; no select all) |
| Paste, paste image | `terminal.paste`, `terminal.paste_image`; image/file drops go to the terminal's machine via `terminal.put` | `docs/commands.md`; core `terminal.put` | Missing (inferred: no paste button; `terminal.put` unused) |
| Send keys | Keyboard encoded per program mode | core `terminal.keys` | Have (extra-keys row) |
| Interrupt | esc if the program reports status, else ctrl+c | core `terminal.interrupt` | Have |
| Kill / close | `terminal.kill`, pane close ends terminals | `docs/commands.md` | In progress (End session) |
| Keep (restart as shell after loss) | `terminal.keep`; kept panes return in last folder after reboot or core crash | `README.md`; core `terminal.keep` | Missing |
| Park, pin | `terminal.park`, `terminal.pin` | `docs/commands.md` | Missing (pin: see 1.1; park: purpose not documented in what I read, not found) |
| Font, line height, cell width, scroll speed, bold weight, RTL | Terminal rendering knobs | 0.1.16, 0.1.18, 0.1.19 | Partial (font size only) |
| Scrollback on non-attached view | `terminal.read {lines}` with `how: screen/history/stitched` | core | Partial (agent screen shows screen text; history length fixed small) |

### 1.4 Agent start and templates

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| "+" menu | Terminal, installed agents (1-9 shortcuts), New worktree, Open worktree | `defaults/mods/new-menu/main.js`; `knownAgents()` | In progress (New session screen: shell, command, installed agent CLIs) |
| Start with a task | `space.new {task}`, `tab.new {task}` | `docs/commands.md` | In progress (template + task) |
| Templates | Markdown files with `command`, `description`, `ready`, `submit`, `stop`; `hc run <template> "<task>"` | `core:docs/templates.md`; `templates.list` | Have for use (picker), Missing for authoring |
| Start into a specific space/tab | `herdr.space` / `herdr.tab` labels | `src/SKILL.md` | Missing |
| More agent icons (Goose, omp, Cursor) | | 0.1.16 | see programs.json row |

### 1.5 Notifications and alerts

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Alert delivery | Settings > Alerts: In-app or System delivery; test notification | `src/SKILL.md`; `app.test_notification` | Partial (system notifications on/off, "also when done") |
| Toasts | Error toast when a launched program exits non-zero within 2 s, with exit code and last output | `src/SKILL.md` | Missing (inferred) |
| Actionable alerts | Not found in the desktop app | n/a | Have (Approve/Deny/Reply; ahead of desktop) |
| Dock badge for agents needing you | mod API `setBadge` (macOS) | 0.1.16 | Have in spirit (badge count in tab; launcher badge: not checked) |
| Sounds | "fonts, colors, sounds and other preferences" in Settings | `README.md` | Missing (alert sound/vibration choice: not found in Herdroid settings) |

### 1.6 Git, worktrees, files

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Worktrees | New worktree (branch name, folder `~/.herdr/worktrees/<repo>/<branch>`), Open worktree list (dirty flag, recent commit), Remove (refuses main checkout/locked; stops space programs first); spaces group worktrees of one repo | `defaults/mods/worktree/main.js`; `worktrees.directory` setting; 0.1.17/0.1.18 | Missing |
| Changes panel | Read-only git status + diff for the focused folder; shares one scan with Files; stays quiet when window unfocused | `defaults/mods/changes/main.js` | Missing |
| Files panel | Lazy file tree + bounded read-only text preview, git status marks; works on remote machines | `defaults/mods/files/main.js` | Missing |
| Open in editor links | Cursor/VS Code remote links, file.rs:42 handlers via link mods | 0.1.17 | N/A (editor handoff); see links item for plain URLs |

Phone-capable primitives for the last three already exist in core: `machine.exec` (run git/ls on the target machine without a terminal), `file.read {path, offset, limit, on}` (text, 8 MB cap), `file.write`, `file.edit`.

### 1.7 Machines and remote

| Feature | What it does | Source | Herdroid |
|---|---|---|---|
| Add machine | Pick from SSH config hosts or type a target; shows what to run when a password, host key or core install is needed; lists machines already added | `defaults/mods/machine-add`; 0.1.14/0.1.15 | Have (own SSH flow, key screen, hints) |
| Machines the core already knows | core `machine.list/add/connect/rename/rm`; the app lists each machine's spaces on that machine | `core:docs/machines.md` | Missing (Herdroid treats each SSH host separately; terminals of core-linked machines appear as `machine/tN` in `terminal.list` anyway) |
| Logout-survival warning | "stops at logout" warning with the one command that fixes it (`loginctl enable-linger`); core reports `keeps_running_after_logout` in `hello`/`server.status` | 0.1.16; `core:docs/machines.md` | Missing (Machines screen shows version/latency only) |
| WSL environment picker | Windows only | 0.1.19 | N/A (Windows desktop) |
| Core install/update from the app | `app.update_core`, setup | `README.md` | N/A (host administration; do on the host) |
| Network / hosted login / invites | `network.*` methods (login is "Local only") | core schema | N/A (account/network membership; Herdroid is "no accounts or relays" by decision) |
| Connected screens share structure and live terminals, keep own focus and zoom | Multi-client | `README.md` | Have (view-only default on TUI; core attach does not resize others unless typing, inferred from core README) |

### 1.8 Settings, themes, keys, extensibility

| Feature | Source | Herdroid |
|---|---|---|
| Themes (many, light/dark) and `app.theme` | `defaults/themes`; `app.theme` | Partial (light/dark + accent; no terminal color themes) |
| Command palette (Ctrl+Shift+P) | `app.palette` | N/A (keyboard); search covers "find anything" |
| `keys.json` keybindings | `defaults/keys.json` | N/A on a phone (a customizable quick-key bar is the phone analogue) |
| Mods (JavaScript), layouts, link handlers | `docs/mods.md`; `defaults/mods` | N/A (trusted-code extension API; not safe or sensible on a phone) |
| Update channel (Automatic / Notify / Off) | `README.md` "Updates and privacy" | Have (in-app updater) |
| Telemetry on by default | `README.md` | N/A, deliberately not copied |
| macOS menu bar, window controls, blur, Dock | | N/A |
| CLI for agents (`herdr-app ls/status/do/shot`) | `README.md` "For agents" | N/A on a phone |
| Feedback, What's New, Welcome | `app.feedback`, `app.whats_new` | N/A (Herdroid has its changelog and updater) |

### 1.9 What the official Herdr Mobile adds (phone-specific hints, from `herdr.dev/mobile`)

Inbox sorted needs-you/done/working/idle with unread dot; swipe right = pin / mark read, swipe left = send Esc; pull-down search across machines; compose view (write, paste text or screenshot, attach photos, dictate; sent as one paste then Enter); key bar customizable; tab "map" of panes, swipe header to next pane; spaces shown with each tab as a pane map, new terminal in a space; "watching never resizes anything on your computer"; foldable/iPad sidebar + terminal; demo mode; Tailscale device discovery. Source: the page text only (app is closed source).

## 2. Ranked backlog

The GitHub issues labelled `parity` are the live list: issue #N is rank PN. Close the issue when it ships; this file is the original write-up.

Ranking = usefulness to someone supervising coding agents from a phone: answer fast, see what is happening, start/steer, navigate many sessions. Dependencies come first inside each tier. Size: S = about a day, M = a few days, L = a week or more (guess). Every acceptance test must pass on both backends where the feature exists there, or say "core only".

### Tier 1 (next release)

- [x] **P1. Shared seen/unread state (`herdr.seen`) — core.** Shipped in 0.3.0. Why: today "Done" never goes away, and reading an agent on the desktop does not clear it on the phone (and vice versa); this is the contract the desktop and official mobile share (`docs/labels.md`). Done = list rows show an unread dot for Done when `turn > herdr.seen`; opening an agent screen or terminal writes `herdr.seen=<turn>` once per turn (only raises, also when missing); swipe or menu "Mark unread" writes `turn-1`; badge/alert counts use unread Done. Acceptance: with a core terminal that finishes a turn, the row shows unread; opening it on the phone clears the dot on the desktop and vice versa; a screen left open in the background does not clear it (write only while the app is foregrounded and that agent is on screen). Methods: `terminal.label` (set), `events.subscribe` (snapshot and `labels` event carry `labels` and `turn`; Herdroid's `TerminalTable` needs to keep the labels map), `terminal.list`. Files: `backend/core/Dto.kt`, `TerminalTable.kt`, `Model.kt` (add `seen`/`pinned` to `Agent`), `AgentsScreen.kt`. Size S-M. **Dependency for P3 and P13.**
- [ ] **P2. Search and filter the agent list.** Search exists; labels are not searched. Why: "navigate many sessions" is the main pain once you have several machines; official mobile has it and desktop `terminal.search`/palette is the equivalent. Done = a search field on the Agents tab filtering by name, task/title, folder, machine, state and label text (live, case-insensitive); filter chips for "needs you" and per machine; empty-result state. Acceptance: with 30 demo agents, typing a folder fragment narrows the list to matches; clearing restores order; blocked still first. Methods: none new (client-side over `terminal.list`/snapshot). Files: `AgentsScreen.kt`, `HerdroidRoot.kt`, `AgentSort.kt`, `demo/DemoBackend.kt`. Size S.
- [x] **P3. Pin agents and sort modes (Priority / Grouped by machine).** Shipped in 0.3.0. Why: matches desktop `herdr.pinned` and Sort menu; pinned agents stay on top across devices. Depends on P1 (label plumbing). Done = swipe or long-press "Pin/Unpin" writes/clears `herdr.pinned`; pinned rows first in the user's order; a sort menu with "Priority" (default, today's order) and "Grouped" (headers by machine now, by space after P8). Acceptance: pin on phone shows pinned on desktop within the event latency, unpin removes it (label removed when written empty); the choice persists across restarts. Methods: `terminal.label`, `events.subscribe` (labels event). Files: `Model.kt`, `AgentSort.kt` (+ tests), `AgentsScreen.kt`, `data/Settings.kt`. Size S.
- [x] **P4. Sub-agent nesting (parent/helper terminals).** Shipped in 0.4.0. Why: agents that spawn workers currently flood the list with flat rows; desktop nests them under the parent and lets the parent show its most urgent child's state (a blocked helper must still surface). Done = rows with `parent` indent under their parent (collapsible, collapsed by default as desktop `Helpers` option allows), a blocked or errored child promotes the parent's badge and sort position, a child with its own pin or its own blocked state remains reachable, finished children hidden unless "Show finished". Acceptance: demo tree of 1 parent + 3 helpers, one helper blocked: parent sorts as blocked, expands to show which helper; alert still names the helper. Methods: `terminal.list`/`events.subscribe` (Terminal `parent` field), optionally `events.subscribe {children_of}`. Files: `Dto.kt`, `Model.kt` (`parentId`), `AgentSort.kt`, `AgentsScreen.kt`, `notify/AlertTracker.kt`. Size M. Herdr TUI: sub-agent parentage not found in what I read; core only.
- [x] **P5. Compose sheet and paste into the terminal.** Shipped in 0.4.0. Why: typing long instructions into a single-line reply is the biggest friction when steering from a phone; official mobile's compose view is a headline feature. Done = an expand button on the reply box opens a full-height multi-line editor (draft persisted per agent as today), "Paste" from clipboard inserts text, send = one paste then Enter via the existing guard; the live terminal gets a Paste action (bracketed paste on core attach). Acceptance: 2 KB multi-line text with blank lines arrives intact in a core test terminal (`cat` and a real agent); Refused when blocked unless explicit. Methods: `terminal.send`, `terminal.attach` DATA frames (bracketed paste). Files: `ui/agent/AgentScreen.kt`, `AgentRoute.kt`, `ui/terminal/TerminalRoute.kt`. Size S.
- [x] **P6. Machine health: "stops at logout" warning and server facts.** Shipped in 0.5.0. Why: an agent session that dies when the SSH login ends is the worst surprise; desktop warns and shows the exact fix. Done = Machines screen shows a warning chip with the copyable command (`sudo loginctl enable-linger -- <user>`, taken from the server's `logout_linger_user`) when `keeps_running_after_logout` is false; null/unknown shows nothing. Acceptance: fake server returning false shows the chip; true/null does not. Methods: `hello`, `server.status` (fields `keeps_running_after_logout`, `logout_linger_user`). Files: `backend/core/CoreBackend.kt` (`ServerInfo`), `ui/machines/MachinesScreen.kt`, `Model.kt`. Size S. Core only.
- [x] **P7. Cleaner titles and program icons in the list.** Shipped in 0.19.0. Program logos came in 0.5.0; the title cleanup (a port of the desktop mod's `clean()`, `backend/TitleText.kt`) landed in 0.19.0. Why: spinner glyphs and status marks in agent titles make rows jump and hard to scan; desktop strips them and shows per-program icons. Done = titles lose leading spinner/status glyphs (rules in `agents/main.js` `clean()`), rows show a small program glyph/initial and brand name for known programs (Claude Code, Codex, Pi, OpenCode, Cursor, Copilot, Amp, Grok, Goose, omp, Gemini, Hermes) from the status `app` field or `argv[0]` with a fallback. Acceptance: unit test table of raw titles to cleaned titles (including a title starting with a bracket, which must be kept). Methods: none new (`status.title`, `status.app`, `foreground`, `argv` on `terminal.list`). Files: `backend/core/TerminalTable.kt`, `Format.kt`, `AgentsScreen.kt`. Size S.

### Tier 2

- [x] **P8. Spaces and tabs (group by space).** Shipped as the Spaces tab, space screen and agent/space links (see CHANGELOG Unreleased). Why: spaces are the desktop's main way to organize many agents; the phone should show the same grouping and open an agent from it. Done = read the `herdr-app` document (`spaces[].{id,name,folder,tabs[].{id,name,root}}`; root tree to terminal ids) and the `herdr.space`/`herdr.tab` labels; "Grouped" sort shows space headers with tab names; unnamed space named after its folder/repo; terminals outside any space under "Other". (Superseded: the document is now written, see the entry below.) Acceptance: with a doc fixture of 2 spaces / 3 tabs the list groups correctly; an unreadable or missing doc falls back to machine grouping without an error. Methods: `doc.get {name:"herdr-app"}`, `events.subscribe {docs:["herdr-app"]}`, `terminal.list` labels. Files: new `backend/core/SpacesDoc.kt`, `Model.kt`, `AgentsScreen.kt`. Size M. Herdr TUI analogue: `workspace.list`/`tab.list`/`session.snapshot` (docs in `tui:docs/next/website/src/content/docs/socket-api.mdx`) — separate item P24. Depends on P3 for the sort menu.
- [x] **P9. Start a session into a space/tab.** Shipped: New session has a Space row (preselected from a space screen) and New space creates one; the terminal carries `herdr.space`/`herdr.tab` with `keep: true` and the document gets the space and tab, as `hm` does. Why: "start/steer work" in the right place, so it appears under the repo on the desktop too. Depends on P8. Done = New session screen has a "Space" picker (or "None"); the new terminal carries `herdr.space=<id>` and optionally `herdr.tab=<id>`, folder defaults to the space's folder. Acceptance: a terminal started this way appears in that space on the desktop with no manual action (needs the desktop to see it: test against a real desktop if available, else against the documented contract only; mark as such). Methods: `terminal.run {labels, cwd}`. Files: `ui/newsession/NewSessionScreen.kt`, `backend/core/CoreBackend.kt`. Size S.
- [x] **P10. Changes viewer (git status and diff, read-only).** Why: reviewing what an agent changed before approving or answering is the main reason to look at the desktop Changes panel; useful on a phone if kept to a file list plus unified diff with wrapping or horizontal scroll. Done = from an agent's folder: list of changed files with M/A/D/? marks, tap shows a diff (colored, line numbers), truncated with a notice above a size cap; refreshes on pull-to-refresh, not constantly. Reads use `--no-optional-locks -c core.fsmonitor=false -c diff.autoRefreshIndex=false` as the desktop does so nothing under `.git` is written. Acceptance: on a repo with a modified, a new and a deleted file the three appear with correct diffs; a non-git folder shows "Not a git repository". Methods: `machine.exec` (git status `--porcelain=v1 -z`, git diff). Files: new `ui/changes/*`, `backend/core/CoreBackend.kt`. Size L. Herdr TUI: no equivalent API (fall back to SSH exec): not scoped.
- [x] **P11. Files browser with text preview (read-only).** Shipped in 0.32.0. Why: open the file an agent mentions; desktop Files panel does this with bounded previews. Done = folder tree rooted at the agent's folder (lazy listing, hides `.git`, caps at ~500 entries as desktop), tap a text file for a bounded preview (binary shows a notice), git status marks optional. Acceptance: a 5 MB log previews its first chunk with "truncated"; a binary shows "no text preview". Methods: `machine.exec` (listing), `file.read {path, offset, limit, on}`. Files: new `ui/files/*`. Size M.
- [x] **P12. Attach photos/screenshots and files.** Shipped in 0.7.0. The pickers (Photos, Files, Camera, paste) came in 0.18.0; uploads use SFTP rather than `terminal.put`, so the put size cap does not apply. Why: sending a screenshot of a bug to an agent is common; core supports it (`terminal.put` writes a file beside the terminal for the program to read, as the desktop does for image paste). Depends on P5 (compose sheet). Done = attach button in the compose sheet (Android photo picker and document picker); file is written next to the terminal on its machine and its path is pasted into the prompt; a progress indicator; failure message when the machine refuses. Acceptance: a PNG attached to a core terminal running `cat` ends up as a file whose bytes match; size limit honored with a clear error. Methods: `terminal.put {terminal, name, data}` (big files: core's `put_begin/chunk/finish` are "between cores" only, so cap size; exact cap: not found, test). Files: `ui/agent/AgentScreen.kt`, `backend/core/CoreBackend.kt`. Size M. Core only.
- [x] **P13. Alert controls and richer alert actions.** Why: desktop has In-app vs System delivery, test notification, sounds; phones need per-machine and per-agent muting so busy fleets do not spam. Depends on P1. Done = Settings: per-machine alert on/off, mute one agent for N hours from the alert or the row, "Interrupt (Esc)" and "Mark read" actions on the alert, sound/vibration choice (system channels), "Send test alert". Acceptance: muted agent produces no alert but still counts in the list; Interrupt from the alert sends `terminal.interrupt` only if the prompt key still matches (existing guard). Methods: `terminal.interrupt`, `terminal.label` (read state). Files: `notify/AlertNotifier.kt`, `AlertTracker.kt`, `AlertActions.kt`, `ui/settings/SettingsRows.kt`. Size M.
- [x] **P14. Search inside a terminal's output.** Shipped in 0.31.0. Why: find the error or the question in a long scrollback; desktop `terminal.search`. Done = search action in the live terminal and in the agent screen text (screen + history via `terminal.read`), next/previous match highlight; query remembered per terminal. Acceptance: a 5,000-line history with 3 matches steps through all three. Methods: `terminal.read {lines}` (history/stitched); in the live view, the termlib buffer. Files: `ui/terminal/*`, `ui/agent/AgentScreen.kt`. Size M.
- [x] **P15. Tappable links and terminal addresses.** Shipped in 0.30.0. Why: tapping a URL or `t7` / `box/t7` in output (desktop Ctrl-click) saves copy/paste. Done = URLs in the agent screen text and live terminal open in the browser after a confirm for non-https; terminal addresses jump to that terminal if present. Acceptance: demo screen with a URL and `box/t7` opens browser and the matching agent. Methods: none (parse text); address match uses the `machine/tN` form from `terminal.list`. Files: `ui/agent/AgentScreen.kt`, `ui/terminal/TerminalScreen.kt`. Size S-M.
- [x] **P16. Customizable quick-key bar.** Shipped in 0.33.0. Why: official mobile allows it; agents differ (y/n, Tab, Shift+Tab, 1-3, Ctrl+C, Esc). Done = Settings screen to add, remove and reorder keys including modifiers and short text snippets; defaults unchanged. Acceptance: custom "shift+tab" key sends exactly that via `terminal.keys`. Methods: `terminal.keys`. Files: `ui/agent/AgentScreen.kt` (key list), `data/Settings.kt`, `ui/settings/*`. Size S.
- [x] **P17. Keep / auto-restart toggle and finished-terminal handling.** Shipped in 0.34.0: a "Keep after restart" entry with a check mark in the agent and live-terminal menus (herdr-core only, never for a finished terminal), and "Clear finished" on the Other terminals header that asks with the number and removes only what is still finished. Why: a "kept" terminal comes back as a shell after a crash or reboot; phone users restarting hosts need to know which will. Done = a "Keep after loss" switch in the agent menu showing the current value; finished terminals can be removed in bulk from the Other group. Acceptance: toggling flips `keep` on the server and the row reflects it after the event. Methods: `terminal.keep`, `terminal.rm`, `terminal.list {all}`. Files: `CoreBackend.kt`, `AgentScreen.kt` menu. Size S. Core only.
- [ ] **P18. Use the machines a core already knows.** Open; no suggestions from the machines a core knows (`machine.list` is not used). Why: add one machine and get the rest (official mobile offers "machines Herdr there already uses", SSH hosts, Tailscale devices). Done = Add machine screen shows "Seen by <machine>" suggestions from `machine.list` with a one-tap prefill (name/target; the phone still needs its own SSH key authorized and shows the existing key-install command); terminals on core-linked machines remain visible through the first core without a duplicate machine entry when they show up as `machine/tN`. Acceptance: with a core that has 2 linked machines, suggestions list both; adding one does not duplicate its terminals in the inbox. Methods: `machine.list`, `terminal.list {on}`. Files: `ui/machines/MachineEditScreen.kt`, `conn/*`. Size M. SSH-config and Tailscale discovery: not applicable as the phone has neither (Tailscale API would need an account: not planned).
- [x] **P19. Tablet / foldable two-pane layout.** Shipped in 0.37.0. Why: desktop-like sidebar + terminal on big screens; official mobile advertises it; Android foldables are common. Done = at medium/expanded window width classes, list on the left and the open agent/terminal on the right, survives fold/unfold. Acceptance: Roborazzi golden at 600dp and 840dp widths; selection survives rotation. Methods: none. Files: `ui/shell/HerdroidRoot.kt`, screens. Size M.

### Tier 3

- [x] **P20. Worktrees: list, new, open, remove.** Why: desktop's way to give an agent its own checkout; moderately useful from a phone (start work on a branch). Depends on P8, P9. Done = "New worktree" (branch name, folder under a configurable directory default `~/.herdr/worktrees/<repo>/<branch>`, slug rules as desktop), "Open worktree" list with dirty flag, "Remove" with the same refusals (main checkout, locked) and stopping the space's terminals first, each behind a confirmation. Acceptance: round trip create, list, remove on a scratch repo; removing a main checkout is refused. Methods: `machine.exec` (`git worktree list/add/remove`, `git status --porcelain`), `terminal.kill`. Files: new `ui/worktree/*`. Size L.
- [ ] **P21. Tab map: see all panes of a tab live.** Why: official mobile shows each tab as a small map of panes and swipes between panes. Depends on P8. Done = tab detail with thumbnails of its panes (last lines of `terminal.read`, refreshed on events), tap to open; swipe on the terminal header to the next pane of its tab. Never resizes (view-only attach). Acceptance: a tab with 3 panes shows 3 tiles updating; opening one does not change its size on the desktop. Methods: `doc.get herdr-app`, `terminal.read`, `terminal.attach {observe:true}`. Size L.
- [ ] **P22. Voice dictation in compose.** Why: official mobile has it; faster than typing long prompts. Done = mic button using Android `SpeechRecognizer` (on-device where available), text inserted at cursor, never auto-sent. Acceptance: manual test only (speech engine). Methods: none. Files: compose sheet. Size M. Depends on P5.
- [x] **P23. Terminal appearance settings.** Colors shipped in 0.35.0; line height and weight are not possible with termlib 0.4.0. Why: desktop has color themes, line height, cell width, font weight; phone benefit is readability. Done = terminal color scheme choice (follow app theme, plus 3-4 well-known palettes), line height and font weight sliders with a live preview. Acceptance: golden screenshots per scheme. Methods: none. Files: `ui/terminal/*`, `ui/theme/*`, `data/Settings.kt`. Size S-M.
- [ ] **P24. Herdr TUI parity for P4, P8, P20.** Why: Herdroid supports the TUI too; its API has workspaces/tabs/panes and worktrees (`workspace.list`, `tab.list`, `session.snapshot`, `worktree.list/create/open/remove`, `agent.*`; see `tui:docs/next/website/src/content/docs/socket-api.mdx`). Done = Spaces/worktrees equivalents work against a TUI host; features absent on TUI are hidden, not broken. Acceptance: same fixtures run through both backends in tests. Size M-L. Note: the official app does not support the TUI, so this is a differentiator, not parity.
- [ ] **P25. Template authoring.** Why: desktop users create templates (`~/.config/herdr-core/templates/<name>.md`); on a phone only light editing makes sense. Done = view a template's text and edit/duplicate it from the New session screen. Acceptance: edit round-trips through `file.write` with `templates.list` showing the change. Methods: `file.read`, `file.write`, `templates.list` (template directory is `$XDG_CONFIG_HOME/herdr-core/templates` per `core:docs/templates.md`; the schema exposes no "template path" method: *not found*, so derive from the home folder probe). Size M.
- [x] **P26. Core controls (restart, stop) behind confirmation.** Restart shipped in 0.36.0, also for a frozen core; no Stop. Why: occasional need to restart a wedged core remotely; high blast radius. Done = Machine detail "Restart core" (`server.restart`, programs keep running) with explicit confirmation; no "Stop core" button (stopping ends programs), or behind a typed confirmation. Acceptance: restart keeps terminals alive and Herdroid reconnects by itself. Methods: `server.restart`, `server.status`. Size S. Core only.

Total: 26 items (7 in Tier 1, 12 in Tier 2, 7 in Tier 3).

## 3. Deliberately NOT copying

- **Mods, layouts, link handler JavaScript, `keys.json`, command palette.** Desktop customization surface made of trusted code with command and network access (`docs/security.md`); unsafe on a phone, and a phone UI should be one opinionated design. The phone analogue is the quick-key bar (P16).
- **Window and layout chrome.** Pane splitting, resize, swap, drag, zoom, pane gaps, corner rounding, blur, sidebar rail, Herdr 98 skin. A phone shows one thing at a time; the tab map (P21) is the replacement.
- **Writing the `herdr-app` document: partly done.** Written now: a new space or tab when a session starts into one, and move of an agent (and the helpers under it) to another space of the same machine, always read-modify-write with the document version, retried on `conflict`, unknown fields passed through (`SpacesDoc`). The desktop replaces its own model when the version changes, so an edit is picked up, not fought; moving could not be tried against a real desktop here (a GUI app), only against the document model and herdr-core. Still not done: rename, close and reorder spaces or tabs, and moving between machines (a terminal's pane must stay on its machine).
- **Usage telemetry on by default** (`README.md`). Herdroid sends no telemetry; keep it that way.
- **Network / hosted login / invites (`network.*`)** and **core install/update from the app.** These are account and host administration, and Herdroid's stated stance is no accounts or relays; do these on the machine itself.
- **Opening files in Cursor/VS Code via remote links** and other desktop editor handoffs; not meaningful on a phone.
- **Copy-on-select and middle-click paste.** Touch selection already needs an explicit copy; auto-copy would clobber the clipboard.
- **Auto-opening terminals at full size / controlling resize by default.** Desktop notes that a terminal resized by another device (your phone) takes its size back when clicked; Herdroid should keep watching without resizing (as it now does by default on the TUI), only resizing on an explicit "take control".
- **Heeler-style extras that desktop does not have** (usage/cost tabs, GitHub PR tab, built-in VPNs, chat parsed from transcripts): outside the parity goal and Heeler's own issue list shows them as the biggest bug source.

## 4. Open questions / not found

- Desktop docs on `herdr.dev` (guide, gallery) were not read in full; features there that are not in the repo or changelog are not listed. The desktop settings window's complete option list: not found (only individual options seen in the changelog).
- What `terminal.park` does for the user: not found in the files read.
- Maximum size accepted by `terminal.put`: not found; test before promising P12.
- Whether Herdr TUI exposes sub-agent parentage: not found.
- Official Mobile's behavior beyond its web page: closed source, not checked.
