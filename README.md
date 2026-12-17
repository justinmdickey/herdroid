# Herdroid

An Android client for [Herdr](https://herdr.dev), the multiplexer for coding agents. It shows every agent on every machine in one inbox, ordered by what needs you, and lets you answer a blocked prompt from your phone.

Herdroid is an independent client. It is not affiliated with or endorsed by the Herdr project.

## What it does

- **Spaces**: your Herdr spaces as cards, one per project, each listing its agents (machine, then space, then agent). Open a space to see its agents and helpers, start a session in it, create a new space, or move an agent to another space of the same machine. Needs herdr-core; the Herdr TUI has no spaces, so its agents sit under "No space". Moving or adding to a space edits the same shared layout the desktop app uses (version-checked, other fields left alone).
- **Agents**: one inbox across all your machines. Blocked agents come first (needs approval, has a question, needs sign-in), then errors, done, working, idle.
- **Agent**: the agent's screen text, a reply box (drafts are kept per agent, even if the app is killed), quick keys (1, 2, 3, Enter, Esc, Ctrl+C, arrows), and Approve / Deny when an agent asks for permission. Sending into a blocked agent needs a second, explicit tap.
- **Terminal**: a full-screen live view of the agent (button on the Agent screen): real-time output, typing with an extra-keys row (Esc, Tab, Ctrl, arrows, 1/2/3, Enter), the terminal is resized to the phone's columns and rows, scrollback, text selection and copy, pinch or A-/A+ for the font size. herdr-core servers use its `terminal.attach` stream; Herdr TUI servers run `herdr agent attach` on an SSH pseudo-terminal. The emulator is ConnectBot's termlib (Apache-2.0, libvterm MIT).
- **Machines**: add, edit and delete machines, with connection state and latency.
- **Settings**: theme, accent colour, your SSH key, updates.
- A **demo mode** with fake data (no network), reachable from the empty state.

## How it connects

Herdroid opens an SSH connection to each machine and runs `herdr-core connect` (or `hc connect`) on it. That command speaks JSON-RPC over stdin and stdout. Nothing else is installed on the host, and no port is opened beyond sshd.

A machine needs:

- an SSH server you can reach from the phone (a LAN address, a VPN or a tailnet; Tailscale SSH works like any other host),
- `herdr-core` (or `hc`) installed for the SSH user, found on `PATH`, `~/.local/bin`, `~/.cargo/bin` or `/usr/local/bin`.

The phone makes its own Ed25519 key on first use (Settings, SSH key). The private half is encrypted with an Android Keystore key. Copy the one-line command shown there and run it on the machine once. Password sign-in is available as an alternative.

The first time you connect to a host, Herdroid shows its key fingerprint and asks. If the key ever changes, it stops and sends nothing until you forget the old key on purpose.

## Status

Works and tested: both backends (herdr-core and the Herdr terminal app, with auto-detect), the inbox ordering, drafts, the send guard, host-key trust, key generation, and notifications with Approve / Deny / Reply.

Not planned: cloud accounts or relays.

Verified on an emulator against real servers (herdr-core 0.1.23, Herdr TUI 0.9.5): on the minified release build, the live terminal on both (open, typing, Enter), Ctrl+C and rotate on core, and Approve from a notification on core; on the debug build, the TUI terminal's arrows, 1/2/3, Ctrl+C and rotate. Not verified: touch scrollback, long-press select and copy, pinch zoom, close and reopen, Approve from a notification on the TUI, other Herdr versions, Windows hosts, hosts with SSH certificates or jump hosts.

## Notifications and battery

While alerts are on and a machine is configured, Herdroid runs a foreground service (type `remoteMessaging`: a long-lived link relaying messages from other machines) with a quiet "Watching N machines" notification. Alerts come from the open SSH connection, with a keepalive, not from polling.

What that means in practice:

- It holds no wake lock. Android Doze can still pause the network when the phone is idle and unplugged, so an alert may arrive late. When the link comes back Herdroid compares what changed and alerts for anything that became blocked meanwhile.
- Exempting Herdroid from battery optimisation (Settings, Battery) makes alerts more prompt, at some battery cost.
- There is no boot receiver. After a reboot or if Android kills the app, open Herdroid once to start watching again.
- Permissions: notifications (asked on first run, Android 13+), and the foreground service ones. Notification buttons use private, explicit intents, not a public link.

## Build

JDK 17+ and the Android SDK (platform 37.1, build-tools 37.0.0).

```
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Screenshot goldens live in `app/src/test/screenshots`. Re-record with `-Proborazzi.test.record=true`, check with `-Proborazzi.test.verify=true`.

Releases: a `vX.Y.Z` tag builds a signed APK (`herdroid-X.Y.Z.apk` plus its `.sha256`) and publishes a GitHub release. The in-app updater reads the latest release.

## Layout

`app/src/main/java/dev/dickey/herdroid/`

- `backend/` the `HerdrBackend` interface, domain model, inbox sort. `backend/core/` the herdr-core client (JSON-RPC lines, event table, backend).
- `ssh/` SSH transport (JSch), host-key trust, the phone's identity key.
- `conn/` `ConnectionManager`: one reconnecting session per machine.
- `data/` machines, drafts, settings, Keystore cipher.
- `demo/` the fake backend. `update/` the updater. `ui/` Compose screens and theme.

## Licence

Apache-2.0. See `LICENSE`. Third-party notices are in Settings, Licences. The Inter typeface is under the SIL Open Font Licence (`licenses/Inter-OFL.txt`).
