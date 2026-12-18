# Changelog

## 0.40.0

- The approval card says at a glance what it does and why it asks. What: the agent's own description of the command when it gives one, else a plain summary built from the command by rules (deletes, branch and worktree removal, push and force push, reset --hard, clean, mv, chmod, downloaded scripts, sudo, installs). A line that does more than one thing (`;`, `||`, `&`, `$(`, a pipe) is never summarised by its first part; it stays as the command. Why: your hook's reason in a few words, else the riskiest thing the command does ("Force push", "Deletes files"), else nothing rather than a guess. The start of the command stays under it, small. Everything else is behind More.

## 0.39.0

- Approval card: a long command's title names its first command and counts the rest ("and 34 more"), never cut mid-word at the front. A hook's reason is one plain line; the whole text is behind More.
- The approval card is compact: title, one reason line, the answers and More. The command lines live behind More. With the keyboard up the card folds to one line and its buttons, so typing stays in view; a prompt that may be stale still says so.
- Spaces stay when their last session leaves: an empty space keeps its place on the Spaces tab and says "No agents". You decide when it goes: delete a space from its page's header or by holding its card. The question names the sessions in it; they keep running and move to No space. Nothing is killed. Not checked against Herdr desktop's handling of an empty space.
- Herdr TUI machines: the Spaces tab, a space's page and the tab map show the TUI's workspaces, tabs and agent panes, read-only. New space, starting into a space, moving and deleting are hidden there.
- On a TUI machine a blocked agent's kind of question comes from Herdr's own detection rule when it names one.

## 0.38.0

- Templates: on the New session screen, a chosen template can be read, edited and duplicated. The editor shows the whole file; saving writes it safely and refuses when the file changed on the machine since you opened it. A copy asks for a new name. Files over 256 KB are not opened for editing.
- The full-screen message editor has the microphone too: tap to start and stop, the words go in at the cursor, and nothing is sent by itself.
- Add machine lists the machines a connected herdr-core already knows, under "Seen by <machine>". One tap fills in the name and address; the phone still needs its own key on that machine. Machines the core reaches by a command or as localhost, temporary ones and ones you already have are left out. Terminals of a linked machine were already shown only once, so adding it directly does not show them twice.
- Tab map: on a space's page, a tab with two or more panes has a row that opens all its panes at once, each as a tile with the agent's name, its state and its last screen lines, read every 2 seconds while the map is open and never resized. A pane whose terminal is gone says so; a tile that could not be read keeps its last text and says it is stale. Tap a tile to open the agent.
- Swipe the header of an agent or a live terminal sideways to go to the pane beside it in the same tab.
- The demo has a space with a tab of several panes. Tried on an emulator with the demo; not yet against a real desktop layout.
- Worktrees, from a space or an agent's menu: list a repository's worktrees with their branch, folder and a mark for changes; add one on a new or existing branch (the folder defaults to ~/.herdr/worktrees/<repo>/<branch> and can be changed) and start a session in it; remove one. The main checkout is never removed and a locked one says why. Removing stops the sessions inside it first, after naming them, and one with changes asks a second time. Git runs as it would on the computer, so checkout filters such as Git LFS and hooks work. Tried on a test machine; not yet on a real phone.
- Search on the Agents tab also matches the agent's space and tab names, its title and the program's name, and ignores accents ("cafe" finds "café").
- The Spaces tab has a search too: by space name, folder, machine or the agents inside. A space shows when it or any of its agents matches, with only the matching agents.

## 0.37.0

- The working folder shows in a session's header, next to the machine: on the agent screen and in the live terminal, with the home folder as ~ and long paths cut from the left. It follows a `cd`. Tap it to see the whole path and copy it.
- Tablets and foldables: on a window 600 dp or wider, the list sits on the left and the open agent, its terminal or a space on the right, with the open row marked. Back closes the right side; Machines and Settings stay full width. Phones are unchanged. Tried on an emulator set to tablet size, upright and sideways; not on a real foldable.

## 0.36.0

- "Restart core" on a machine's page restarts herdr-core while the programs in its terminals keep running. It also works on a core that is frozen: when it gives no answer for 5 seconds, Herdroid stops only the stuck core process, and only if there is exactly one and Herdr's separate holder process is keeping the programs alive. Otherwise it leaves the core alone and says why. It shows while the machine says Reconnecting too, since a frozen core soon looks like that. Tried on an emulator against a healthy, a frozen and an already disconnected core: all terminals and programs lived on. Not tried on a real phone or macOS.
- New session also finds PiG and DeepSeek Harness when they are installed, and both have a name and a logo in the lists.
- An agent started through sudo, env, uv or watch is recognized by the program that really runs: a user or package name on the way is no longer taken for it.

## 0.35.0

- Terminal colors: Settings lets you choose the live terminal's colors, with a preview: the app's own (the default, unchanged), Gruvbox Dark, Catppuccin Mocha, Nord or Solarized Light, each with its published values. Programs that pick exact colors themselves keep them.
- Known limits: on Solarized Light, text a program prints in plain white is hard to see, as in other terminals with that palette. The colored text on an agent's own screen keeps the app's colors. Line height and font weight cannot be set: the terminal library has no way to. Not tried on a real phone.

## 0.34.0

- Keep after restart: a new entry in the menu of an agent and of the live terminal, with a check mark when it is on. A kept terminal comes back as a shell after a crash or a restart of the machine. herdr-core only.
- Clear finished: with finished terminals shown, the Other terminals group has one button that removes the finished ones. It asks first with the number, and a running terminal is never removed.
- Status line above the reply box: the branch, the number of changed files, +N -N and the time to the machine in ms, for the folder the agent works in. It is asked again about every 15 seconds while the screen is open, and a tap opens Changes. A folder without git shows nothing. The numbers moved here from the Changes link at the top.
- A checkout without a branch shows its short commit, such as "detached at 1a2b3c4".
- "Changes" at the top of an agent no longer breaks into two lines with large text.
- Not tried on a real phone.

## 0.33.0

- Quick keys: Settings has a Quick keys page where you add, remove and reorder the keys behind Keys on an agent's screen and the keys under the live terminal. Each list is its own, up to 20 entries. Reset puts the default back, and the defaults are as they were.
- A key can be a named key, a letter or a digit, with Ctrl, Alt and Shift, such as Shift+Tab.
- A key can also be a piece of text. On an agent's screen it goes into the reply box, in the live terminal it is typed without Enter, so it never sends itself.
- The row of keys on an agent's screen scrolls sideways.
- Known limits: the Herdr terminal app does not take Home, End, PgUp, PgDn and Delete from an agent's screen, and the app then says so. They work in the live terminal. Not tried on a real phone.

## 0.32.0

- Files: browse the folder of an agent (Files in its menu) or of a space, and read text files with line numbers. Read only: nothing is written, and nothing outside the folder is opened, also not through a link.
- Files shows at most 500 entries of a folder, and 256 KB or 10,000 lines of a file, and says so when something is cut. A folder with more than 20,000 files is not listed.
- Helpers under an agent are open from the start on the Agents tab, in Spaces and inside a space. One that you fold stays folded, also after a restart or a reconnect, until you open it. A folded agent still says which helper needs you.
- The cards on the Spaces tab list helpers under their agent.
- Reconnecting: when the network comes back within 10 seconds of a failed try, the app tries again as soon as those 10 seconds are over. It could wait up to 39 seconds.
- Security: on a machine whose PATH looks in the current folder first, opening Changes could run a program that lies in that folder under a name such as `git` or `head`. Such PATH entries are now ignored.
- Fixed: Changes closed the app when a folder had two changed files whose unreadable names look the same.
- Known limits: Files was not tried on a Mac or a real phone.

## 0.31.0

- Search the output: a search button in the live terminal, and Search in an agent's menu for the screen text. History is included, every match is marked, and the arrows step through them with a count, starting at the newest. The match you are on stays in view while output keeps coming.
- The search bar says when only a part could be searched: the live terminal keeps the last 1,000 lines, and a full-screen program only has its screen.
- The words stay per terminal until the app is closed. They are never saved.
- Known limits: the screen text misses a match that is split over two lines, and the live terminal misses words split exactly at a space on the edge of the screen. Not tried on a real phone.

## 0.30.0

- Changes: an agent's screen shows how many lines changed in its folder; tap it for the changed files and each file's diff, coloured and with line numbers. A space has the same. Staged, unstaged and new files are included. Read only: it loads when you open it or pull down.
- Changes says when files are hidden from git, cut short or could not be read, shows the last commit, names links and files that can be run, and writes out characters you cannot see.
- Fixed: reading git numbers for the lists could run programs a repository's own settings name, and could write to its index. All git calls now block that, and stop on the machine when the app gives up.
- Tap a web address in Chat, the screen text or the live terminal to open it. Plain http, links whose words differ from the address, look-alike letters, hidden parts and cut addresses ask first and show the real address. Only http and https open.
- Tap t7 or box/t7 in output to jump to that agent.
- Fixed: links in Chat could open things other than web pages.
- A machine that keeps failing is no longer retried from scratch each time you open the app: one try at once, then the longer wait goes on.
- A refused sign-in is tried again by itself after 2, 5, then every 10 minutes, so a machine connects soon after you add the key.

## 0.29.0

- Spaces: an agent that waits on you shows what it asks and its answer buttons on the Spaces tab and inside a space, also when it is a helper of another agent. Long-press an agent there for its peek sheet, which now has Move to space. The Next pill shows there too.
- With more than one machine, an agent's line in the Agents list says the space and the machine.
- Where a command is cut short or has a risky line, the lists, the swipe and the alert offer Review, which opens the agent, instead of Approve.
- A plain yes/no question also shows the program's own message, marked as its words.
- An answer tapped in a list goes through even if you leave the screen at once.
- Mute an agent for 1 hour, 8 hours or until you unmute it, from its alert or the long-press sheet. It still counts as waiting and shows a small crossed-out bell. If it still waits on a prompt you have not seen when the mute ends, it alerts then.
- Settings: alerts on or off per machine, Android's sound and vibration page, and Send test alert.
- Alerts: Interrupt on a waiting agent that has no Approve, and Mark read on a finished one. Alerts with Approve or Review and Deny have Mute instead of Reply.

## 0.28.0

- An approval says what it is for, on every screen, in the Agents list and in its notification: the command that would run as the headline, why it asks (your hook or rule), the agent's own description marked as its words, and the first lines with the risky ones highlighted. Show all opens the rest. A file edit shows the lines removed and added, a plan shows the plan.
- The card is made from the prompt on the agent's screen, matched with its transcript, and the screen is read again before any answer goes out: if it changed, nothing is sent. When the app is not sure the card shows the current request it says so, puts Show screen first, and offers no Approve in the notification, the list or the swipe.
- A prompt's other answers are buttons with their own words, questions included. Answers that last ("don't ask again") sit below Approve and Deny.
- Fixed: Approve could pick a lasting permission when the prompt had no plain yes.
- Fixed: Gemini's approval menu was not read.
- Tool steps in Chat show the agent's description of the command.
- Chat has the live terminal's reply box, also when it shows the screen text: attach photos, files, a camera shot or the copied image; tap or hold the microphone to dictate; slash commands while you type "/"; and Stop while the agent works and nothing is typed. From four lines on, a button in the box opens the full-height editor. Approve and Deny, the quick keys, "Send anyway", the offline strip and the Next pill are as before, and you can still write while the connection is down. The menu has Interrupt only when the box shows no Stop (something is typed, or the agent does not report that it works), so there is never two of them. The live terminal looks and works as before.
- Chat shows a message as soon as you tap Send: a grey bubble that says Sending, then Sent, until the conversation has it. The same text sent twice shows twice. If the send fails, the bubble goes, the text stays in the box and the reason shows.
- Fixed: a message you typed while Claude was working never showed in Chat.
- Messages from Herdr and from other agents are small grey lines in Chat ("build needs approval", "review: ..."), not your messages, for every program. Tap one to read all of it.
- Fixed: the reply box no longer changes height when you start typing, in Chat and the live terminal (#80).
- Fixed: opening a session no longer flashes the plain screen text before Chat. A session opened before shows its last chat at once; a new one shows a spinner, and the screen text after 15 seconds without a chat (#81).
- Fixed: after a picked command, dictation or an attachment, the cursor is at the end of the text. "Send anyway" goes away once the agent has its answer.
- An agent that reports no status but waits for you now counts as waiting everywhere: alerts, the widget, the "Next" pill, Spaces, the agent screen and the long-press sheet. Before, its status was only worked out while the Agents tab was open. The app reads it from the terminal title where that is enough and otherwise from the screen, one agent at a time on the existing connection: every 10 seconds with the app open, every 30 seconds in the background. A status the server reports is never replaced.
- Such a prompt alerts once two reads in a row show it, so a half-drawn screen does not alert. A different prompt alerts again, the same one does not. Approve and Deny are offered only when the screen shows a clear yes and no, in the app too, and are sent only if the same prompt is still there; otherwise the alert just opens the agent. These alerts have no Reply.
- No alerts for the session you have open. While its chat, screen text or live terminal is in front of you, it makes no alert and is left out of the summary; opening it takes down the alert it has. What was on screen does not alert again after you leave, a new prompt or finish does. Other sessions and helpers alert as before.
- Fixed: coming back to the app on a dead connection could cost an extra failed attempt. The new connection could take over the old login, which still looked open, or have its own login closed when the old connection finished closing. Now each connection closes only its own login, a new one never reuses the login of the one before it and does not wait for it, and tapping retry during a sign-in shares that sign-in (for up to 4 seconds, then it starts its own).
- Fixed: "Sign-in refused" could show after such a reconnect although the key is fine, because the app forgot that the key had worked. It now remembers that for each machine until its address, user, key or password changes, and tries a dropped sign-in twice more. A machine that never signed in still says "Sign-in refused" at once, and once it is shown, each return to the app makes one try, not three.
- Editing a machine's address, user or key no longer lets it use a login made with the old ones.

## 0.27.0

- Chat: text Claude Code puts in a conversation by itself no longer shows as a message from you. A background task that ends is one small grey line ("Background task finished", "failed" or "stopped"), also when it ends while the agent is busy; other automatic text is a grey line too. Reminders attached to something you typed are cut and your own text stays. The summary written when a conversation is compacted is hidden ("Conversation compacted" already says it).
- A machine that runs both herdr-core and the Herdr TUI no longer reconnects as a whole when one of them fails. The other one keeps working, the failed one is tried again by itself on the same sign-in (after 1, 2, 5, 10, then every 30 seconds), its sessions stay listed, and an action on one of them says which server is not answering. The machine reconnects only when both are down or the connection itself is lost. One of them being down at the start no longer keeps the machine on Connecting. If a server is stopped for good, its last sessions stay listed until the machine reconnects. Tested with fake servers, not against real ones.
- Fixed: Move to space could do nothing, without a word, on a machine that is not very close. The tap closed the sheet first, and closing it cancelled the move between its round trips. The move now runs to its end and says how it went ("Moved to web-app", "Couldn't move it. Try again."). If the link is just coming back it waits up to 10 seconds for it.
- Move to space has "New space" as its first choice: one tap makes a space with the agent's folder and moves the agent and its helpers there. It has no name of its own, so it shows as the folder. It is not offered when the agent already has a space to itself.
- An agent in "No space", and one the machine's layout does not list yet, can be moved too: it gets a pane in the new tab. Terminals of the Herdr TUI have no spaces, so they do not show Move, also on a machine that runs both servers.
- A tab that was already empty in the layout is no longer dropped when an agent is moved.

## 0.26.1

- Fixed: New session said "No agents found here" on a machine whose `sh` is bash (Arch, Fedora, Nix) once a native agent binary such as claude or codex was installed. The probe's `head -n 1` on a binary made bash print a null-byte warning on stderr, and the SSH reader throws away the whole answer when stderr has text. The probe now silences stderr from its first command and strips NUL bytes before reading the first line.

## 0.26.0

- New Spaces tab (first in the bar). Your Herdr spaces appear as cards, one per space, grouped under their machine (the machine name only shows when you have more than one). The card header is the heavy part: folder icon, name, number of agents, how many wait on you, and the branch with +N -N; the agents are plain 48 dp rows inside it. A last "No space" card holds sessions that belong to none (everything from a Herdr TUI machine lands there). A space nobody runs in yet is still listed.
- Open a space for its agents as the usual cards, with helpers under their agent, and a plus that starts a session there. The agent screen shows the space's name as a tappable line under the agent's name, and the Agents list shows the space name on the second line of a card in place of the machine.
- Spaces come from the machine's `herdr-app` document and the `herdr.space` / `herdr.tab` labels (read at connect, again on a document change, and every 20 s). The document wins; a live terminal it does not list yet is placed by its label; a helper without a place of its own follows its parent. A layout that cannot be read leaves the agents where they were, without an error.
- New session has a Space row (None, or one of the machine's spaces) when the machine has spaces. From a space screen the space is preselected and the folder defaults to the space's folder. The new terminal starts with the space and tab labels and keep-alive, and the document gets the tab, as Herdr's own `hm` does it.
- The plus on the Spaces tab opens New session as "New space": a name (the folder's name when left empty), machine, agent and folder, then Create starts a shell or the chosen agent in the new space. There is no phone-only empty space.
- Move to space, from the agent screen's menu and by long-press on a card in a space: lists the other spaces of the same machine and moves the agent and every helper under it into one new tab there (pane ids and anything else the panes carry are kept; a space left empty closes, as on the desktop). Not tried against a real desktop app, only against the document model and herdr-core.
- The app now writes the `herdr-app` document. Every write reads the document with its version, edits that copy (fields this app does not know pass through in their order), writes with the version, and on a conflict reads and redoes the edit (four tries, then it says so and leaves the document alone). A document that is not an object with a `spaces` list is never overwritten. If the write fails after a session started, the session still appears in the space through its labels.
- The demo has spaces too (billing-api, web-app and docs-site on the laptop, infra on the server, one loose session).

## 0.25.0

- Settings > About has a What's new row under Check for updates: a short, plain list of what changed in each release, with the installed version marked, and the notes of a waiting update on top (read from its GitHub release). The notes come from the new RELEASE_NOTES.md at the repo root (one brief section per release; this file stays the detailed log), copied into the app at build time.

## 0.24.0

- A session that was never opened before now opens in Chat (the agent screen) when its program has a chat view, from the Agents list, from a notification and right after Start in New session; programs without chat still open in the live terminal. The view you last used for a session is remembered and still wins, and the Chat/Screen toggle starts on Chat for every program.
- Starting a new Claude (or Codex, Pi and the others) in a folder that already has an older conversation no longer shows that old conversation. The chat only takes a conversation written since the terminal started (or the one Herdr names by its id) and shows "New conversation" until the first message is saved. Continue still resumes the old one. Not covered: Hermes, Crush and goose (their conversations are database rows) and the Herdr terminal app when it does not report a session id.
- A machine whose herdr-core has other machines added to it (for example a laptop that also lists the sandbox) no longer shows those machines' sessions a second time under its own name. They only appear under the machine that really runs them.
- New session no longer offers a program that cannot actually start. The check on the machine now also reads the program's first line: a launcher script that points at a folder or interpreter that no longer exists is left out, and every program that is offered starts by the full path the check found. If a start still dies at once with "not found" (exit code 127) or "not executable" (126), the app says "Couldn't start hermes on <machine>: it, or the program it runs with, wasn't found (tried ...)" with the first line the program printed, instead of a bare exit code, and looks at the machine again so the tile disappears.

## 0.23.0

- Chat now also works for Qwen Code, Gemini CLI, Kimi, Aider, Crush and goose. Qwen, Gemini and Kimi read their session files, Aider its chat history file (found in the folder it was started in), Crush and goose their databases (needs python3 on the machine, like Hermes). All six were written from the programs' public source rather than a captured session, so Settings > Diagnostics marks them "verified from source, no real capture"; if a file can't be read, or its format has moved, you get the screen text as before. OpenCode, OpenHands and the closed-source programs stay on screen text.
- Machines: when two saved machines lead to the same Herdr (same host and port, or one is the other's jump host), both rows now show a quiet note saying so, since the same session would be listed under both.

## 0.22.0

- Chat now also works for Pi and Hermes sessions, read from their own session files (Pi) and database (Hermes, needs python3 on the machine). Both were written from the agents' public source rather than a captured session, so Settings > Diagnostics marks them as unverified; if a file can't be read you get the screen text as before.
- Going back to the Agents list from a session now shows which one you just left: the list scrolls to it if it's off screen, pulses it once (not with animations turned off), and keeps a thin accent bar and a faint tint on it until you open another session or leave the list. Order and swipe actions are unchanged.
- The reply box on the agent screen no longer has the expand button next to it. It grows to about six lines as you type, then scrolls inside; the full-screen editor is still there from the live terminal's Reply bar.
- The live terminal's menu has End session (red, last), same confirmation as the agent screen's, then back to the list. "Text view" in that menu is now called Chat.
- Pictures show up in the chat: images pasted into a message, images a tool returned, and image files you attached or the agent read appear as rounded thumbnails (a spinner while they load, "image unavailable" if the file can't be fetched; files over 10 MB are skipped). Tap one for a full-screen viewer with pinch and double-tap zoom, pan, swipe down to close, and Share and Save (to Pictures, no storage permission). Tapping a picture drawn in the live terminal doesn't open the viewer yet.
- The Chat / Screen choice on the agent screen is now remembered per kind of agent (Claude, Codex, Pi, ...) and survives restarting the app.

## 0.21.0

- The agent screen is now a chat. For Claude Code and Codex you see the conversation as bubbles: your messages on the right, the agent's replies with formatting and copyable code blocks on the left, and its tool use folded into small cards (tap one to see what it ran and what came back). It follows along live and stays at the bottom unless you scroll up, when a "New" pill brings you back. Approve and Deny still come from Herdr, not the chat. If a transcript can't be read, or the agent isn't one of the two, you get the screen text as before, and the toggle in the header switches between the two. Settings has a Chat view switch.

## 0.20.0

- New session keeps its layout but no longer changes size: the agent tiles and the folder list sit in fixed areas that scroll inside, so the sheet is the same height for any machine. Picks are filled instead of outlined, the agents you use most on a machine come first, pinned folders (tap the pin) lead the list, and Continue sits beside Start, greyed when the agent or folder has nothing to resume. Picking gives a light tick. To resume an older conversation, long-press Continue or tap its chevron: a list of earlier conversations in that folder opens (with search when there are many) and a tap continues that one. Tile and folder lists end on whole rows with a soft fade when there is more to scroll to.
- A session reopens in the view you last used it in, live terminal or the agent screen: tapping a notification, opening it from the Agents list or hopping to it all land there. Sessions you have never opened start as before (terminal from the list, agent screen from a notification).

## 0.19.0

- Status for terminals that report none is now read with Herdr's own detection rules (22 agents, from live sessions) instead of our hand-written guesses: Claude's spinner line, background agents, question forms and MCP dialogs; Codex's timer line, trust and update prompts; Hermes, Kimi, Cursor, Amp, Copilot and more now match what they really print. Devin, Letta, Maki, Muse and Qoder gain a status they had none for. A known agent whose screen shows no working or blocked sign now reads as idle. Fixes #79.
- The terminal title is a status too: Claude's spinner and idle star, Codex's "Action Required", Hermes, Qwen, Amp and Grok show working, needs-you or idle in the Agents list without opening the terminal. Titles shown as the task no longer start with the spinner or status glyph.
- Programs started through node, bun, python, uv, sudo or env are recognised by what they run (a `claude` behind `node`, `agent` for Cursor), so their logo and status are right.
- New session: Codex starts as `codex --no-daemon` like Herdr's own menu, and Devin, Qoder, Mastra Code, Letta, Maki and Muse are found on the machine. Resume flags for Copilot, Devin, Droid, Kimi, Mastra Code, oh-my-pi, Qoder, Qwen, Cursor, Pi and Letta by conversation id are in the table (Herdr's own).
- Third-party notice: a NOTICE file credits the Herdr projects (Apache-2.0).

## 0.18.2

- Agent logos now come from the Herdr desktop app's own icon set (Apache-2.0, with its Simple Icons, LobeHub and oh-my-pi sources credited in Settings > Licences) instead of our own tracings, including Hermes. New marks for Qoder, Mastra Code, Muse, Devin, Neovim and a new Command Code entry. Refs #72. Codex keeps the OpenAI mark.

## 0.18.1

- Real logos for Hermes, Codex (OpenAI), Aider, Crush (Charm's heart), Grok (xAI) and oh-my-pi instead of letter tiles. Refs #72.
- A Qwen Code session shows the Qwen logo in the agents list too, not Gemini's sparkle (Qwen Code is built on Gemini CLI and can report itself as gemini).

## 0.18.0

- The paperclip opens a small sheet: Photos (the system photo picker, up to five, no permission needed), Files, Camera, and Paste image when you have copied one. Several picks upload one after another and all their paths land in the draft. Fixes #78.
- Pictures a program draws in the terminal now show inline (Kitty graphics, as Claude Code uses). Settings > Terminal > Show images turns it off. Images drawn before you opened the terminal, or replayed after a reconnect, do not show. Fixes #77.

## 0.17.0

- Dragging the terminal always does something. Full-screen programs (Claude Code, OpenCode, Pi, vim) have no scrollback of their own, so a drag now scrolls them for you: mouse-wheel events if the program asked for the mouse, Page Up and Page Down if not. Plain shells keep their own scrollback. Fixes #76.
- Real logos for the agent CLIs. Pi, Copilot, Claude Code, goose, Amp, Droid, Kiro, Kilo and Antigravity get their own marks instead of letters, and OpenHands, Continue, Mistral Vibe (`vibe`) and Auggie are recognised with theirs. Codex, Aider, Crush, Grok and Hermes keep a letter tile (no usable logo file). New session now looks for about 25 agent CLIs on the machine, with resume flags for Crush, Kilo, OpenHands, Vibe, Grok, Antigravity and Continue. Status from the screen for Crush, Kilo, OpenHands, Vibe, Grok, Antigravity and Continue where their source shows the wording. Refs #72.

## 0.16.1

- 0.16.0 crashed at launch. The home-screen widget brought in WorkManager, and the minified release build removed the database class WorkManager creates by name, so the app died before its first screen. The class is kept now and WorkManager is pinned to the version the app already uses.
- Approve and Deny answer menus you move through with the arrow keys, such as Claude's "Do you trust the files in this folder?" on a new session: they read the options and the cursor, move to Yes or No, press Enter, and say so if the prompt did not react. Fixes #74.
- No more sideways swiping between sessions: it was too easy to trigger and got in the way of selecting text. Tap a session pill to switch. Fixes #75.

## 0.16.0

- Rename works again. Saving from the long-press sheet closed the dialog and with it the call that was sending the new name, so nothing happened and nothing was shown; the rename now runs to the end whatever closes the dialog, and the result ("Renamed" or the reason) is always shown. On the Herdr TUI the name you type (spaces, capitals, punctuation) is kept as the pane's label and is what the list shows, instead of being squeezed into the TUI's lowercase agent-name rule; the agent's own name there is still set in that form on the side. Fixes #73.
- Home-screen widget: "Herdroid: needs you". Small (2x2) it shows the count in amber ("2 need you") or "All clear" in green; wider it lists the agents waiting, longest wait first, with the machine and the question, and a taller one lists four. Tap a row to open that agent, anywhere else to open the app. It follows the same list as the alerts (demo machines never show) and redraws when an agent starts or stops needing you. Fixes #56.
- Small polish. Voice settings: the key field is always "New key", the button "Save key", and the helper text has room above it. Empty states show the app mark at 56 dp above the title. Hold the microphone to dictate and let go to put the text in the reply box; slide up before letting go to send it too. A quick tap still starts and stops as before. Fixes #70.
- A plain shell's status row no longer shows its prompt ("user@host: /") as the task line.

## 0.15.0

- Sending a message no longer drops you back to the list. Send never raises the "Next" pill (only Approve and Deny do), and "All clear" is just the pill and a soft tick: it never leaves the screen you are on. A session is also no longer treated as ended just because the list had not refilled after a reconnect: a missing session counts as ended only once the machine's fresh snapshot has arrived and it is still absent for a moment, and a missing one is never remembered as gone. Fixes #71.
- Machine vitals on the Machines card: "CPU 12% · RAM 41% · Disk 63% · Load 0.42" under the address, and a percentage above 85 turns amber. One short command (two reads of /proc/stat a second apart, /proc/meminfo, `df -P /`, /proc/loadavg) runs on the SSH login the app already holds, so it opens no extra login and installs nothing. It runs every 30 seconds for connected machines only while the Machines screen is up, once more when you pull down, and never in the background. A machine that is not Linux shows no line. Fixes #53.
- Notification privacy: Settings > Alerts > "Show details on lock screen". Turn it off and a locked phone shows only "An agent needs you" (or "An agent finished"); the agent's name, machine, question and Approve / Deny / Reply appear after you unlock. It covers the per-agent alerts, the "N need you" roll-up and the one-line results. The app stays private until it has read your choice, so a cold start never leaks. Fixes #55.
- An agent that failed now shows why: its last error line ("Error: connect ECONNREFUSED ...", "npm ERR! ...") in the error colour on its card and in the strip on the agent and terminal screens. When the server gives no message the app reads the agent's screen once per failure and takes the last line that reads like an error; if there is none, the card just says "Error". Fixes #57.

## 0.14.0

- Resume a past conversation from New session: once you pick an agent, a "Conversation" row offers New (the default), Continue last, Past sessions and Pick in terminal, wherever that agent has them. Continue last starts the agent with its own flag (claude --continue, codex resume --last, pi --continue, opencode --continue, gemini --resume, hermes --continue), Pick in terminal opens the agent's own picker (claude --resume, codex resume, pi --resume), and for Claude Code the app lists that folder's earlier conversations itself (first words and how long ago) and resumes the one you tap by its id. The Start button says what will happen ("Continue claude in ~/work/billing"). A shell, a template or a custom command shows no such row. Fixes #54.
- One roll-up notification for everything that needs you: when agents wait, a single summary sits above their alerts ("3 need you", one line per agent with its machine and question, and "3 need you · 1 working · 2 done" in the header). Each agent's own alert stays its child with Approve, Deny and Reply as before, and tapping the summary opens the app. The summary is silent (the per-agent alerts make the sound), updates as agents come and go, and disappears when nobody needs you. Fixes #52.
- Slash commands in the reply box: type `/` as the first character and a list of that agent's commands opens above the field (Claude Code, Codex, Pi, Gemini, OpenCode, Hermes, Cursor, Aider and the other harnesses that have them), filtered as you type. Besides the built-ins it shows the custom commands and skills found on the machine, in your home folder and in the session's folder, with their first description line and a "project" or "yours" tag. Tap one to put `/name ` in the field without sending it. A plain shell or an editor gets no list. Fixes #51.

## 0.13.0

- Peek and act: long-press a card and a half-height sheet lifts with the last 12 lines of that terminal (live, every second and a half), the question with Approve and Deny (or Reply for a question), and Mark unread, Pin, Rename and End as an icon row. It replaces the old long-press menu and keeps all of its actions. Pull the sheet all the way up and it opens the full terminal. Most approvals never leave the list. Fixes #69.
- Swipe between agents: the agent and terminal screens are a pager across your live sessions, the ones that need you first. Swipe sideways to go to the next one; the chips under it follow your finger and light up as the page arrives, a tap on one jumps there, and a soft tick marks every page that settles. The order is set when you open it, so pages never shuffle while you swipe. If the session you are on ends, the pager slides to its neighbour and says so (it goes back to the list when none is left). With the keyboard up it stays up across a swipe. Fixes #68.

## 0.12.0

- Agent cards are denser and say the state once: one line for the name and the time, one for the state in words ("Needs approval · Laptop"), one for the question or task, about 88 dp a card with a 40 dp logo. The status pill and the second dot are gone; amber now means "needs you" and nothing else (changed-file counts and helper links are plain grey), blue is working, green done, red error, and the accent dot on a logo means unread. Search is an icon next to Sort that turns the title into the search field; the chips scroll away with the list and "Needs you" shows its count. Pull down on the list to retry every machine now. Fixes #64.
- New session is a launcher sheet that slides up over the list instead of a form. Pick the machine (the one you used last is already selected), tap an agent tile (Shell, Claude, Codex, Pi and the rest that are installed there, your Herdr templates, and "custom" for any command), pick a folder from the chips (your recent ones and the folders of sessions already running there, or "Other…" to type one), and press the button at the bottom, which says what will happen: "Start claude in ~/work/billing". It remembers the last agent and folder per machine, so starting the same thing again is two taps. Fixes #66.
- Machines: one card per machine. The name and a state dot on the first line (the dot only gets words when something is wrong, and a latency only when it is 150 ms or more), user@host under it, and the server ("herdr-core + TUI ›") as a tappable row that opens the server sheet. A problem is a quiet strip inside the card with one sentence and one button: "Sessions stop when you log out." [Copy fix], "herdr-core isn't answering." [Use Herdr TUI], "This phone's key isn't on the machine yet." [Copy command] [Retry]. Pull down on Machines or Agents to retry every machine now. Add machine: "More options" sits right under User, the Windows note is behind "Using Windows?", and "Copy command" and "Continue" are pinned at the bottom. On the refused step "Copy install command" is the same width as "Try again". Fixes #65.

## 0.11.0

- Act from the list: a card that waits on a permission has Approve and Deny buttons right on it, and a card with a question has Reply, which opens the full-height editor over the list. Swipe a permission card right to approve it (green reveal, a tick at the threshold and a confirm buzz); swiping a question card right does nothing. Fixes #63. Swiping right keeps its drag anchor while the card changes state, so approving by swipe no longer crashes the app.
- Next waiting: after Approve, Deny or Send on any agent (from the list, the agent screen or the terminal), a pill slides up above the reply box for 4 seconds: "Next: infra · has a question →". Tap it, or swipe it sideways, to go straight there. When nothing else needs you it says "All clear" with a soft tick and, on an agent or terminal screen, takes you back to the list. Fixes #67.
- Grouped by folder, tidied: every card sits under a header, sessions with no folder go under "No folder" at the end, and cards inside a group no longer repeat the machine name. The header is one 56 dp row (a 48 dp chevron, the folder, a count, "N waiting") with one muted line under it: "Laptop · main · 3 changed · +61 −9", numbers coloured, no wrapping. The "3 helpers" row is a full 44 dp tap target with a turning chevron. Fixes #62.

## 0.10.0

- A machine that signed in before is no longer shown as "Sign-in refused" when a network flap cuts its login mid-handshake. It retries twice with backoff first; a key that never worked still stops at once. Refs #59.
- Layout fixes across the app: the time on an agent card sits at the right edge of the card, "Reconnect" on the terminal no longer breaks into one letter per line, settings descriptions wrap to two lines (and a long value drops under the title on narrow phones), the Undo bar and sliders use the app's own colours, a session named "~" shows as "shell · home" and a bare shell prompt is not shown as its task, the terminal has side margins and no status row for a plain shell, the server sheet spacing is tighter and shows "Looking on the machine…" while it checks, settings sub-pages cover the bottom bar, and Diagnostics says "Connection". Fixes #60.
- One Approve / Deny bar sits right above the reply box on both the terminal and the agent screen, with the question above it (two lines at most), a big green Approve, a red-outlined Deny, and a different haptic tick for each. The strip at the top keeps just the status and the task. "Send anyway" is now one line ("Agent is waiting on an answer") with full-size buttons, and a lost connection shows a slim "Reconnecting…" strip with a spinner above the reply box instead of loose text. Refs #61.
- A cleaner terminal header: back, the agent's logo, name and machine, and one menu. Pinch the terminal to change the text size one point at a time (a tick per step and a "12 sp" label); "Text size", "Copy selection" and "Text view" are in the menu. "Watching" is a small pill next to the status. With the keyboard up, the agent chips step out of the way; the attach button sits inside the message field at the left, with the microphone and Send at the right; "Type in terminal" and "Quick keys" are two icons in one slim strip with the keys beside them; the agent chips at rest are larger to hit. Fixes #61.

## 0.9.0

- Fixed the connection that kept dropping on machines that run the Herdr TUI ("connection closed", one new SSH login after another, "Bad packet length" in the server log). Closing a request's channel from the main thread made Android refuse the network write after the SSH layer had already counted the packet, so every later packet on that login was garbage to the server and it hung up. Channels and logins are now always closed off the main thread. Refs #59.
- Coming back to the app (or the network returning) now checks each connected machine with one quick 4-second round trip and reconnects only the ones that fail it, instead of opening new logins for all of them.
- The link, server scans and probes share one SSH login per machine; a link that ended never reuses its old login, and live terminals no longer retry into new logins within 5 seconds of a failed one.
- Settings > Diagnostics shows why each SSH login was opened (link, scan, terminal).

- Group agents by project folder: Sort > "Grouped by folder" puts the agents of each folder under one header with the folder name, the machine and path, a count, how many wait on you and, when the folder is a git repository, its branch, changed files and +N -N. Tap a header to fold the folder. In the other orders each card shows the +N -N of its folder next to the machine name. Git is read over the machine's existing SSH link, once per folder every 30 seconds, and nothing is shown for folders that are not repositories.
- Each machine card says which server it uses ("Server: Herdr TUI · Change"). Change opens a sheet that looks again at what runs on the machine and applies your choice with one tap: herdr-core, the Herdr TUI, both together, or Auto. When the server you picked stops answering but the other one does, the card says so and offers "Use ... instead".
- A steadier connection: a machine that connects and drops again keeps backing off instead of retrying every second, retries are spread out a little, a network change or coming back to the app retries waiting machines at once (never more than once in 10 seconds), and a refused sign-in is only tried again every 2 minutes. Live terminals, scans and probes now share one extra SSH login per machine instead of opening one each. Settings > Diagnostics shows, per machine, how many SSH logins the app opened, how often the link dropped and the last error.
- Starting "pi" (or another agent) on a machine that runs both herdr-core and the Herdr TUI now finds it in your own folders (the shell gets your PATH first), the machine scan also reads nvm installs, and New session waits a few seconds for a reconnecting machine instead of saying "Not connected."

## 0.8.0

- Choose the terminal font: Settings > Terminal font has JetBrains Mono and Iosevka Term built in, Fira Code, Cascadia Code, Hack, Source Code Pro, Meslo LG, IBM Plex Mono and Victor Mono to download (checksum-verified), your own .ttf/.otf, a live preview with Nerd Font icons and the size slider. Prompt icons now draw in the font you pick. See docs/FONTS.md.
- Agent CLIs that report no status (OpenCode, and 15 others such as Claude Code, Codex, Gemini, Aider, Goose) now show working, needs you and idle, read from their screen, with their logo, instead of sitting under "Other terminals". Where the server reports a status it is still used. See docs/HARNESSES.md.
- A terminal that has never printed anything no longer leaves the live view on "Connecting…" for ever: after 12 seconds it says so and offers Reconnect. The Undo bar after a swipe sits above the New session button.

## 0.7.0

- Swipe a session row left to end it: a red End action shows, a tick at the threshold, and an Undo bar for four seconds before the end is actually sent. A refusal brings the row back with the reason.

- Fixed: ending a session from the list or the session screen could crash the app when the machine answered "pane not found" or the end took long. A failed End now shows a message and the row comes back.
- Hopping between agents with the chips keeps the keyboard up even when the next agent is still connecting.
- Attach a photo or file: the paperclip under the message box uploads it to the machine over SFTP and puts its path into your message. Nothing is sent until you tap Send.

## 0.6.0

- Voice input: the key you type or paste is no longer mangled by the keyboard. Every secret field (the voice key and the machine password) now asks for a password keyboard with no autocorrect, no capital letters and no suggestions, and the private-key box and the Model and Language fields are typed as is. A saved key loses stray spaces and a pasted "Bearer " prefix. The Voice input page has an explicit Save for the address, model, keywords and language (no more silent saving per keystroke) and a Test connection button that sends one second of silence with the saved settings and tells you in plain words: it works, the service refused the key, it does not know the model, nothing answers at that address, or it can't be reached.
- When the program in a session you have open ends (you type `exit`, the agent quits, or it is ended from somewhere else), the live terminal or agent screen closes and you are back on the list with a short message ("build ended", with the exit code when it was not 0 and the machine reports it). Long-press > End now takes the row off the list the moment you confirm; if the machine refuses, the row comes back with the reason. herdr-core: the `finished` and `removed` events (the finished event carries `exit_code`). Herdr terminal app: the pane-closed and pane-exited events, after which the list is re-read.
- Agents installed in your own folders (`~/.npm-global/bin`, `~/.local/bin`, bun, cargo, nvm) are now found. New session asks the machine's login shell for its PATH (a few seconds at most) instead of using the bare SSH one, so "pi", "claude" and the others appear as quick picks, and a session starts with that PATH so the program finds its own runtime (node, bun). If the program dies right after starting, the screen says so with its exit code and the first lines it printed, instead of an empty pane. The Herdr terminal app starts its own built-in agents itself and is not changed by the PATH fix.
- Hopping between agents with the chips under the composer keeps the keyboard up: the next agent's reply box takes focus when you hopped with the keyboard open, instead of dropping the keyboard after the first hop.
- The "Watching" chip in the live terminal's top bar is one short line (an eye and "Watching") instead of wrapping to two; tapping it still offers to take control.
- The square full-height editor button is gone from the live terminal's reply box (the field already grows to six lines). The keyboard icon is now a labelled switch, "Type in terminal", and while it is on the reply box collapses to a slim bar, "Typing in terminal · tap to write a message", so the mode is obvious; tapping the bar goes back to writing a message.
- Ending a session no longer crashes the app when the machine refuses or does not answer. The message is now shown instead, and the row comes back. On the Herdr terminal app, ending a session no longer trips over the pane it just closed.
- A started program is titled after itself ("pi") instead of the shell that a launcher script runs as ("sh"). The title you rename it to still wins.
- New session no longer sits on "Looking on the machine…" when you open it right after the machine connects. The screen waits for the machine to be ready (up to 20 seconds), gives up on the machine scan after 25 seconds and shows the shell and your agents regardless, and no longer waits for the template list before showing quick picks.

## 0.5.0

- The "Controlling / View only" banner is gone from the live terminal. Having control is the normal state and shows nothing. Switch with the menu in the top bar ("Watch only" / "Take control"). While you are only watching, a small "Watching · tap to take control" chip appears in the top bar, and tapping the terminal or the reply box offers to take control instead of silently ignoring you. The note that taking control resized the session is now a short message that fades by itself.
- Leaving a session (back gesture, back button or the top-bar back) now puts the keyboard away instead of leaving it up on the agent list.
- Voice input. The reply box has a microphone: tap to start, tap again to stop, and the words are added to the end of what you typed for you to edit; nothing is sent by itself. While you speak the button grows and glows with your voice. Settings > Voice input picks the service: On device (Android's own speech recogniser, the default) or Custom, any OpenAI-compatible speech-to-text service you run, with its base URL, model, an optional API key, a keywords list (sent as the prompt so names like your projects are spelled right) and a language. The key is encrypted on the phone, sent only to the address you typed, and can be removed. There is no built-in service, and a custom address needs https. The first tap asks for the microphone permission.
- A better reply box on the live terminal. A rounded field is docked under the terminal: it grows to six lines, Send (the up arrow) sends the whole text as one paste plus Enter, and while the agent is working with nothing typed the same button becomes Stop, which presses the stop key (Esc for an agent that reports a status, such as Claude Code and Pi; Ctrl+C for a plain shell). The terminal shrinks above it and the keyboard lifts both, so output is never covered. Under the field, a keyboard toggle (type straight into the terminal, as before) and a Keys toggle for the quick-keys row, and a full-height editor button. A row of chips with a coloured status dot and the name of each live session lets you hop between agents without going back; every agent keeps its own draft. On the Herdr terminal app Stop now presses Esc for an agent too (it used Ctrl+C before).
- Each agent now shows its program's logo on its card, in the header of its screen and its live terminal: Claude Code, Gemini, Cursor, OpenCode, Qwen, Kimi, DeepSeek and more, with a letter badge for the ones that have no free logo (Codex, Pi, Hermes, Aider, goose...). A ring runs round the logo while the agent works (it fills up when the program reports how far along it is), and a dot in the corner says it needs you: blocked, failed, or finished and unread. A plain shell or an unknown program gets a terminal icon. The logos come from Simple Icons (CC0); sources and licences are in docs/ICONS.md. The old unread dot beside the name moved onto the logo.
- Adding a machine is now three steps: Connect, Trust, Servers. Connect takes the address and user, with port and a jump host under More options, shows whether the address answers, and lets you sign in with the phone's key (with a Copy authorized_keys line button and the Windows administrator path spelled out), a private key you paste, or a password. Trust shows the host's fingerprint (the jump host's first) before anything is sent. Servers looks on the machine and shows which of herdr-core and the Herdr TUI answer, with their versions, so you can pick. A password is only saved if you turn on Remember password; otherwise it is kept until the app closes and asked for again. Pasted keys that are protected by a passphrase are not supported yet.
- A machine whose sessions would stop when the last login ends now says so on the Machines screen, with the one command that fixes it (`sudo loginctl enable-linger`) and a Copy command button. Shown only when herdr-core says lingering is off; nothing is shown when it is on or unknown. Not shown on the Herdr terminal app, which does not report this.

## 0.4.0

- Helpers now sit under the terminal that started them. A parent shows how many helpers it has, a fold arrow opens them, and a helper that needs you moves its parent up the list and is named on the parent's card. Helpers start folded. Not shown on the Herdr terminal app, which has no such link.

- Write long replies in a full-height editor. The reply box on the agent screen has an expand button, and the live terminal has a "Reply" action next to the status. Both open the same editor with a Paste button that inserts the clipboard where the cursor is. Send sends the whole text as one paste followed by Enter, so blank lines and long text arrive intact, and a terminal that is waiting on a prompt still refuses it until you choose "Send anyway". The draft is kept per agent and is the same one in the reply box, the editor and the live terminal.
- The live terminal has a Paste key in its extra-keys row. It pastes the clipboard as a bracketed paste when the program asked for that (shells, editors, agent CLIs), so multi-line text is not run line by line, and as plain typed text when it did not.
- A new machine you saved before installing the phone's key no longer sits on a bare "Sign-in refused". The machine card now says the key is not on it yet, with "Copy command" and "Retry" buttons, and the app also tries again by itself each time you come back to it (once per return, so a host that bans failed logins is not hammered). Works the same for the Herdr TUI and herdr-core machines.
- The live terminal has a "Jump to bottom" button. After you scroll up through the history it appears over the bottom of the screen; tap it to get back to the live end. Typing a character or pressing a key button also snaps back to the live end, so what you type is never sent while you are looking at old output.

## 0.3.0

- Pin agents and choose how the list is sorted. Long-press a terminal and pick "Pin to top" (or "Unpin"): it shares the Herdr desktop app's pin, so pinning on either one pins it on both, and pinned agents lead the list. The new sort button on the Agents tab switches between Priority (the usual order) and Grouped by machine, and remembers the choice. Not on the Herdr terminal app, which has no shared pin.
- Search and filter the agent list. A search box above the list narrows it as you type (name, task, folder, program, the question it is asking, machine and state; every word has to match), with chips for "Needs you" and, with more than one machine, one per machine. "No matches" has a Clear filters button. Blocked agents stay first. Terminal labels are not searched yet.
- The live terminal is now the main view. Tapping an agent opens its terminal straight away, with the agent's status and question on top and Approve and Deny when it asks permission; the older text screen (with the reply box) is one tap away from the terminal's header. Servers that cannot open a live terminal still open the text screen.
- Terminals open taking control by default; Settings has "Open terminals as" (Take control or View only) for servers that can watch without owning the size. Taking control resizes the session on your other screens too, and the app says so once.
- Scrolling works. The live terminal now asks the machine for its earlier output when it opens (herdr-core), so dragging up shows the session's history instead of only what arrived after you opened it. The agent screen loads the last few hundred lines too and lets you scroll up through them; it stops jumping to the bottom while you read, and a "Jump to bottom" button takes you back.
- Done now clears when you look at it, on every device. On herdr-core machines the app and the Herdr desktop app share one "seen" mark per terminal: opening an agent (or its live terminal) on the phone marks it seen on the desktop, and reading it on the desktop clears the dot on the phone. Unread "done" agents show a dot, count in the "waiting" number, and a "done" notification is taken down once the agent is read elsewhere. The mark is written once per finished turn and only while the app is open on that agent in the foreground, so a phone left in a pocket never clears it. "Mark unread" in the row's long-press menu and in the agent screen's menu. New sessions the app starts join the shared mark. Not on the Herdr terminal app: it has no shared mark, so no dot and no "Mark unread" there.
- Renaming a session: the old name is fully selected when the dialog opens, so typing replaces it instead of being added in front of it. The keyboard opens straight away.

## 0.2.0

- "End session" and "Remove" from the list's long-press menu did nothing on a live session: the app cancelled the request the moment the confirm dialog closed. They now go through.
- Take control on a plain shell terminal on the Herdr TUI now works; it printed "agent_not_found" because the app asked Herdr to attach to an agent that a shell does not have.
- Fixed the connection to a machine dropping a few seconds after it opened on Android, which made starting a session (and anything busy) fail with "Connection lost". The app now uses AES-CTR with HMAC-SHA2 for the SSH link, which Android handles correctly.
- A new session no longer drops the connection on the Herdr TUI: when a terminal closed right as the app subscribed to it, the app treated Herdr's "pane not found" answer as a broken link and reconnected, taking the start with it.
- A failed start now says why ("Connection lost (session is down)") instead of only "Connection lost".
- The agent screen fits the phone: empty rows above and below the text are cut, the text sits at the bottom like a chat, and the text size shrinks to fit the width (then wraps) instead of scrolling sideways. Colours and bold/dim from the terminal are shown on the Herdr TUI (herdr-core's read call has no colour option, so it stays plain). Powerline and Nerd Font icons draw instead of empty boxes, on the agent screen and in the live terminal (Symbols Nerd Font Mono, MIT).
- Calmer quick keys: one row with the arrows as a single control and Enter; 1/2/3 only while a numbered prompt is on screen; Esc, Ctrl+C and Tab behind "Keys".
- End a session: in the agent screen's menu, or by long-pressing a row in the list. A live session is stopped and its terminal closed after a confirmation; a finished one is simply removed from the list.
- Rename a session the same way. On herdr-core the name is kept as a label on the terminal (the core has no rename call); on the Herdr TUI an agent's name follows the TUI's own rule (lowercase letters, digits, - and _), and the app tells you what it saved.
- Live terminal on a Herdr TUI host opens view only by default. Before, opening it attached as the owner, which resized the session to the phone and made it jump around on your desktop. Now the session keeps its size, the phone gets its own fitted view, and a bar offers Take control (type, resize to the phone) and View only to go back.
- The live terminal now reconnects by itself when the connection drops (mobile data, switching networks), with a "Reconnecting" notice, instead of stopping with a Reconnect button. Dead connections are noticed after 30 seconds instead of 45.
- New session: a plus button on the Agents tab starts a shell, a command or an agent (Claude, Codex, Pi, Hermes, OpenCode, Gemini: the ones installed on that machine are offered) on a machine you pick, in a folder you choose (home by default). herdr-core templates are offered too. The new terminal opens live straight away, and Back returns to the list.
- A machine that runs both herdr-core and the Herdr TUI is now shown as one machine with the terminals of both (before, Auto-detect picked herdr-core and hid every agent running in the TUI). Settings per machine can still force one server.
- Terminals that report no status (a plain shell, a program without Herdr integration) now show in the Agents tab, in a quieter "Other terminals" group under the agents, with the machine and the last line on their screen. Tap one to open it and its live terminal. Blocked and working agents stay on top as before.
- The empty Agents tab on a machine with nothing running now says how to start a session instead of "Nothing reporting".
- Settings: "Show all terminals" is now "Show finished terminals" (ended ones are hidden unless you ask).

## 0.1.1

- Fixed: opening "Show SSH key" on the Add machine screen no longer wipes the name, host and user you already typed. Back returns to the form as you left it.
- Add machine is more forgiving: "user@host:port" typed into Host fills in the user and the port, and a message appears under the field when the host is not valid. If Host looks like a user name and User looks like an address, a hint says they may be swapped.

## 0.1.0

First release.

- Connect over SSH: connect over SSH, see every agent in one inbox, open an agent to read its screen text, reply, use quick keys and Approve / Deny. Machines, settings, demo mode and an in-app updater.
- Works with the regular Herdr terminal app as well as herdr-core. "Auto-detect" picks whichever the machine has, and you can set it by hand.
- Alerts: when an agent is waiting for you, Herdroid posts a notification with the agent name, the machine and what it asked. Approve and Deny appear when it is a yes/no prompt, and Reply lets you type an answer from the notification. Tapping the alert opens that agent.
- Before an alert action sends anything, Herdroid checks the agent is still waiting on the same question. If it moved on, nothing is sent and the notification says so.
- Reconnecting does not repeat old alerts. You are only alerted again when something becomes blocked.
- A small ongoing "Watching N machines" notification keeps the connection alive. Alerts can be turned off in Settings, with an option for "also when done" and a shortcut to the battery settings.
- A machine that drops while you tap Approve or Reply now shows "Connection lost" instead of closing the app.
- Live terminal: open any agent's terminal full screen, type with an extra-keys row (Esc, Tab, Ctrl, arrows, 1/2/3, Enter), change the text size, and it resizes to your phone.
- The quick-key row wraps instead of cutting off the last key.
- Safer sending: Approve, Deny and quick keys never go to an agent that is no longer blocked, and a slow or lost link is reported instead of hanging.
