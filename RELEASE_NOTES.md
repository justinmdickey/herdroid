# Release notes

## 0.40.0

- The approval card says what it does and why it asks, in a few words. More has the rest.

## 0.39.0

- Approval cards are small and read from the start of the command. More shows everything; the card folds while you type.
- Spaces stay until you delete them. Delete one from its page or by holding its card.
- Herdr TUI machines show their workspaces as spaces, and the tab map works there.

## 0.38.0

- Edit and duplicate templates from New session. Dictate in the full-screen editor.
- Add machine suggests the machines your Herdr already knows.
- Tab map: see every pane of a tab at once, live. Swipe a header to move between panes.
- Worktrees: list, add and remove them from a space or an agent, and start a session in a new one.
- Search finds agents by space, tab and program names, and works on the Spaces tab too.

## 0.37.0

- See the working folder at the top of a session. Tap it to copy the full path.
- On tablets and foldables, the list and the open agent sit side by side.

## 0.36.0

- Restart a stuck core from the machine's page. Your programs keep running.
- Finds two more agents: PiG and DeepSeek Harness.

## 0.35.0

- Pick the live terminal's colors in Settings: Gruvbox Dark, Catppuccin Mocha, Nord or Solarized Light.
- Each choice shows a preview before you use it.

## 0.34.0

- Keep a terminal after a restart, from its menu.
- Clear all finished terminals with one button.
- See the branch, changes and connection speed right above the reply box.

## 0.33.0

- Choose your own quick keys in Settings: add, remove and reorder them, with Ctrl, Alt and Shift.
- Save short texts as keys. They go into the reply box and never send themselves.

## 0.32.0

- Browse an agent's folder and read its files.
- Helpers stay open in the lists. Only you fold them, and the app remembers it.
- Reconnects sooner when the network comes back.
- Security fix for Changes on machines whose PATH looks in the current folder first.

## 0.31.0

- Search an agent's output, history included, in the live terminal and the screen text.
- Step through the matches with a count. The bar says when only a part was searched.

## 0.30.0

- See what an agent changed, file by file, before you approve.
- Tap links in output to open them. Anything unclear asks first and shows the real address.
- Tap t7 or box/t7 in output to jump to that agent.
- A machine that is down is retried gently, and a refused sign-in is tried again by itself.
- Safer git reading: a repository can no longer make it run its own programs.

## 0.29.0

- Answer waiting agents right from Spaces, and long-press them for more.
- Mute an agent for 1 hour, 8 hours or until you unmute it. Turn alerts off per machine in Settings.
- Long or risky commands show Review instead of Approve in lists and alerts.
- With several machines, the Agents list shows space and machine.
- Alerts can interrupt an agent or mark it read, and Settings can send a test alert.

## 0.28.0

- See at a glance what an approval will run and why it asks, with risky lines marked. Pick any answer by its own words.
- Chat has the full reply box: attach, dictate, slash commands and Stop. Sent messages show at once.
- Chat opens without a flash of plain text, and messages from other agents are small grey lines.
- No alerts for the session you are looking at, and alerts for waiting agents that report no status.
- Coming back to the app reconnects cleanly, without a false "Sign-in refused".

## 0.27.0

- Chat shows Claude's automatic notes as a small grey line, not as your messages.
- On a machine with both Herdr servers, one failing no longer interrupts the other.
- Move to space works over slow links, can make a new space, and takes agents that have none.

## 0.26.1

- Agents show up again in New session.

## 0.26.0

- A new Spaces tab shows your Herdr spaces as cards with their agents inside.
- Open a space to see its agents, or start a session in it.
- Create a new space from the plus on the Spaces tab.
- Move an agent to another space on the same machine.

## 0.25.0

- A new "What's new" row under Check for updates lists what changed in each release.
- An update that is waiting shows its notes there before you install it.

## 0.24.0

- Sessions open in Chat by default.
- A new session no longer shows the previous conversation from the same folder.
- Sessions no longer appear twice when one machine's Herdr also lists another.
- A program that can't start now says why instead of "exit 127".

## 0.23.0

- Chat now works for Qwen Code, Gemini CLI, Kimi, Aider, Crush and goose.
- Two saved machines that lead to the same Herdr now say so.

## 0.22.0

- Chat now works for Pi and Hermes.
- The Agents list shows which session you just came back from.
- Pictures in the chat open full screen with zoom, Share and Save.
- Chat or Screen is remembered for each kind of agent.

## 0.21.0

- The agent screen is now a chat for Claude Code and Codex, with tool use folded into small cards.

## 0.20.0

- New session keeps one fixed size, puts your most-used agents and pinned folders first, and can continue an older conversation.
- A session reopens in the view you last used.

## 0.19.0

- Status is more accurate for 22 agents, including from the terminal title.
- Programs started through node, bun, python or sudo show the right logo and status.
- New session finds more agents and resumes more of them.

## 0.18.2

- Agent logos now come from the Herdr desktop app's icon set.

## 0.18.1

- Real logos for Hermes, Codex, Aider, Crush, Grok and oh-my-pi.
- Qwen Code no longer shows Gemini's logo.

## 0.18.0

- The paperclip offers Photos, Files, Camera and Paste image, up to five at a time.
- Pictures drawn in the terminal show inline, with a setting to turn them off.

## 0.17.0

- Dragging the terminal now scrolls full-screen programs such as Claude Code and vim.
- Real logos for the common agent CLIs.

## 0.16.1

- Fixed a crash at launch in 0.16.0.
- Approve and Deny now work on menus you move through with the arrow keys.
- Swiping sideways between sessions is gone; tap a session to switch.

## 0.16.0

- Rename works again.
- A home-screen widget shows how many agents need you.
- Hold the microphone to dictate, let go to fill the reply box.

## 0.15.0

- Sending a message no longer drops you back to the list.
- Machine cards show CPU, RAM, disk and load.
- A setting hides alert details on the lock screen.
- A failed agent shows its last error line.

## 0.14.0

- New session can continue the last conversation or pick an older one.
- One summary notification covers everything that needs you.
- Type / in the reply box for the agent's slash commands.

## 0.13.0

- Long-press a session to peek at it and act without opening it.
- Swipe between your live sessions.

## 0.12.0

- Agent cards are denser and say the state once.
- New session is a launcher sheet instead of a form.
- Machines are one card each.

## 0.11.0

- Approve, Deny and Reply right on the list, and swipe to approve.
- A "Next" pill takes you to the next agent that needs you.
- The list can be grouped by folder.

## 0.10.0

- A network blip no longer shows a machine as "Sign-in refused".
- One Approve and Deny bar sits above the reply box.
- The terminal header is cleaner, and pinching changes the text size.

## 0.9.0

- Fixed a connection that kept dropping on machines running the Herdr TUI.
- Group agents by project folder, with git branch and changes.
- A steadier connection that recovers faster after a network change.
- Change which server a machine uses from its card.

## 0.8.0

- Choose your terminal font, including downloads and your own.
- OpenCode and 15 other agents now show working, needs you and idle.

## 0.7.0

- Swipe a session left to end it, with Undo.
- Attach a photo or file from the paperclip.
- Ending a session no longer crashes the app.

## 0.6.0

- Voice and password fields no longer get mangled by the keyboard.
- You return to the list when a session's program exits.
- Agents installed in your own folders are found.
- The keyboard stays up when you hop between agents.

## 0.5.0

- Voice input in the reply box.
- A better reply box on the live terminal.
- Each agent shows its program's logo.
- Adding a machine is three steps.

## 0.4.0

- Helper sessions sit under the one that started them.
- A full-height editor for long replies, and a Paste key in the terminal.
- A new machine without the phone's key says how to add it.
- A Jump to bottom button in the live terminal.

## 0.3.0

- Pin agents, sort the list, and search or filter it.
- The live terminal is now the main view, and scrolling back works.
- Done clears when you look at it, on every device.

## 0.2.0

- End and rename a session from the list.
- Start a new session from the Agents tab.
- The live terminal reconnects by itself.
- One machine now shows the terminals of both herdr-core and the Herdr TUI.
- Plain terminals show under Other terminals.

## 0.1.1

- Add machine keeps what you typed and accepts user@host:port.

## 0.1.0

- First release: connect over SSH, see every agent in one inbox, reply, Approve and Deny.
- Alerts when an agent is waiting for you.
