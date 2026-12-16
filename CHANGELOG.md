# Changelog

## Unreleased

- The "Controlling / View only" banner is gone from the live terminal. Having control is the normal state and shows nothing. Switch with the menu in the top bar ("Watch only" / "Take control"). While you are only watching, a small "Watching · tap to take control" chip appears in the top bar, and tapping the terminal or the reply box offers to take control instead of silently ignoring you. The note that taking control resized the session is now a short message that fades by itself.
- Leaving a session (back gesture, back button or the top-bar back) now puts the keyboard away instead of leaving it up on the agent list.
- Voice input. The reply box has a microphone: tap to start, tap again to stop, and the words are added to the end of what you typed for you to edit; nothing is sent by itself. While you speak the button grows and glows with your voice. Settings > Voice input picks the service: On device (Android's own speech recogniser, the default) or Custom, any OpenAI-compatible speech-to-text service you run, with its base URL, model, an optional API key, a keywords list (sent as the prompt so names like your projects are spelled right) and a language. The key is encrypted on the phone, sent only to the address you typed, and can be removed. There is no built-in service, and a custom address needs https. The first tap asks for the microphone permission.
- A better reply box on the live terminal. A rounded field is docked under the terminal: it grows to six lines, Send (the up arrow) sends the whole text as one paste plus Enter, and while the agent is working with nothing typed the same button becomes Stop, which presses the stop key (Esc for an agent that reports a status, such as Claude Code and Pi; Ctrl+C for a plain shell). The terminal shrinks above it and the keyboard lifts both, so output is never covered. Under the field, a keyboard toggle (type straight into the terminal, as before) and a Keys toggle for the quick-keys row, and a full-height editor button. A row of chips with a coloured status dot and the name of each live session lets you hop between agents without going back; every agent keeps its own draft. On the Herdr terminal app Stop now presses Esc for an agent too (it used Ctrl+C before).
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
