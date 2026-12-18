# Herdroid handoff

Everything an agent (or a new human) needs to keep developing Herdroid. Read `AGENTS.md` first (short, with the non-negotiable rules), then this file. Verify claims against the code before acting on them: this file is a map and it lags.

## 1. What Herdroid is

A native Android client for [Herdr](https://herdr.dev), a multiplexer for coding agents. One inbox for every agent on every machine, ordered by what needs you, with answers (Approve, Deny, reply) from the phone, a chat view of the conversation, a live terminal, spaces, notifications, a home-screen widget and an in-app updater. Package `dev.dickey.herdroid`, minSdk 29, Kotlin, Jetpack Compose, Material 3. No cloud account or relay, ever: the phone opens SSH connections to the user's own machines.

**North star (the owner's words): a super smooth, powerful, frictionless way to manage multiple agents and sessions across devices from a phone.** Judge every change by taps-to-act, latency and cross-machine flow. It is a GUI, not a terminal app: smooth native Android feel first (predictive back, gestures, haptics, motion, native sheets and menus); the live terminal is one view inside it, never the app's personality. Herdr is the feature base only; the look and UX are Herdroid's own. Never clone the official Herdr mobile app's layouts. Send screenshots of big UI changes to the owner so he can steer; he has strong UI taste.

## 2. Architecture

Source root: `app/src/main/java/dev/dickey/herdroid/`. Tests mirror it under `app/src/test/java/...`.

| Package | Role |
|---|---|
| `backend/` | `HerdrBackend` interface (one live connection to one Herdr server), the model (`Model.kt`: `Agent`, states), pure logic: sort, inbox view, nesting (helpers under parents), folder groups, git info, spaces, seen state, resume tables, program recognition, screen inference. |
| `backend/core/` | herdr-core backend: JSON-RPC over the stdin/stdout of `herdr-core connect` (or `hc connect`) run through SSH. `CoreBackend`, `CoreClient`, `CoreAttach` (the `terminal.attach` stream), `SpacesDoc` (the only code that writes the `herdr-app` document). |
| `backend/tui/` | Herdr TUI backend: JSON lines over the TUI's Unix socket (reached with `herdr` on the SSH side). `TuiBackend`, `TuiAttach` (runs `herdr agent attach` on an SSH pty). |
| `backend/detect/` | Evaluator for Herdr's agent-detection manifests (TOML, bundled unchanged in `app/src/main/resources/agent-detection/`). See `docs/HARNESSES.md`. |
| `backend/chat/` | Chat view: transcript locator (read-only shell commands that find a session file or database on the machine), one parser per program (Claude, Codex, Pi, Hermes, Qwen, Gemini, Kimi, Aider, Crush, goose), `ChatReducer`. |
| `backend/approval/` | What a waiting agent asks for: `PromptDialog` (takes the prompt on the screen apart), `PendingCalls` (the waiting tool call in the transcript), `Approvals.of` (the one summary every screen and alert draws), `ApprovalBook` (keeps it per agent), `choose`/`expectShown` (answers only the prompt that was shown). |
| `conn/` | `ConnectionManager` (one per machine; owns reconnecting, backoff, probe on foreground; its `rows` are the one list everything follows), `StatusReader` (the status of agents that report none, see `docs/HARNESSES.md`), `BackendDetector` (core vs TUI vs both), `SshBackendFactory`, `ServerScan`. |
| `ssh/` | JSch transport, identity (Ed25519 key in an Android Keystore-encrypted file), host-key trust, `ShellQuote`, `SshApi`. |
| `data/` | Machines, drafts, settings, recents, `SecretCipher` (Keystore AES-GCM), per-session view choice. |
| `notify/` | Foreground `WatchService`, `AlertEngine`/`AlertTracker`, `OpenSession` (the session on screen makes no alerts), `Mutes` (muted agents; with the machines switched off in Settings they are `Quiet`), notifier with its actions (`AlertText.buttons` picks at most three), roll-up summary. |
| `ui/` | One folder per screen area: `spaces`, `agents`, `agent` (Chat/Screen), `changes` (git files and diffs), `files` (read-only file browser), `terminal`, `reply` (the reply box both share), `newsession`, `machines`, `settings`, `shell` (root, session pager), `components`, `theme`, `logo`. |
| `widget/`, `update/`, `voice/`, `demo/`, `attach/` | Glance widget, updater (GitHub release API, PackageInstaller, release notes), dictation, demo backend, photo/file attach. |
| `org/connectbot/terminal/` | Vendored ConnectBot termlib glue (Apache-2.0; libvterm MIT). Its JNI finds Kotlin members by name, so it is kept whole in R8. |

### Backends

- **herdr-core** (`CoreBackend`): the full-featured one. Terminals, labels, documents (`doc.get`/`doc.set` with versions), spaces, templates, `machine.exec`, `file.read`, `terminal.put`.
- **Herdr TUI** (`TuiBackend`): older/smaller surface: no labels, no documents. Its workspaces, tabs and panes show as read-only spaces (`backend/tui/TuiSpaces.kt` maps each `session.snapshot` onto the shared `SpaceLayout`); nothing is written there: a new space, starting into one and move to space are hidden (`writesSpaces` and `keepsSpaces` are false).
- **Combined** (`CombinedBackend`): a host that runs both is one machine; `BackendDetector` auto-detects, both servers are connected and their terminals listed together. Ids are prefixed with the server they came from so every action goes to the right one; each server fails alone: the other keeps running, the failed one is started again on the same SSH login with backoff (a fresh `CoreBackend`/`TuiBackend` per attempt, since a backend runs only once), its last agents stay listed and actions on them are refused. The run ends, and the connection manager signs in again, when both are down, the login is dead, or the error is final (`Unsupported`, sign-in, host key). At the start a working server waits at most 5 s for the other one; until a server gave its first snapshot its id prefix is in `HerdrBackend.pending`, and the connection manager keeps its old agents instead of calling them gone.
- **Core-only host** (no TUI, no tmux): the plain herdr-core connection that Herdr desktop users have; `hc` starts `herdr-core` on demand over SSH. Test it separately, it is a different path from the combined one.
- **Demo** (`demo/DemoBackend`): fake data, no network, reachable from the empty state. Keep it in step with every feature (spaces were added to it in 0.26.0). Screenshot tests and many UI checks use it.
- New server kinds implement `HerdrBackend` and plug into `BackendFactory`; screens never know which kind they talk to.

### SSH layer and connection manager

One SSH session per machine carries the events/RPC channel. The live terminal opens its **own** SSH connection: a PTY channel on the shared events session gets the connection dropped (MAC errors). Host keys are trusted on first use with a fingerprint prompt; a changed key stops everything until the user forgets it on purpose. `ConnectionManager` creates a fresh backend per attempt, reconnects with backoff, and re-probes when the app returns to the front. The failure count of a machine outlives a reconnect: opening the app (`opened`) or a pull-to-refresh (`retryNow`) is one try at once, and if it fails the wait goes on from where it was. It starts over only after a link that stayed up 30 s, or another address, user or key. A refused sign-in is tried again by itself after 2, 5 and then every 10 minutes and stays shown as refused meanwhile; a sign-in that was only dropped follows the normal backoff. The link and scans share one login through `SessionPool`, which belongs to one address, user and key. A login is closed only through a view of that same login, and a new link never takes the login of the link before it. The foreground service holds no wake lock; Doze can delay alerts (documented in the README).

### UI structure

- Screens are stateless `*Content` composables fed plain data (so Roborazzi needs no container) plus a thin `*Route` that wires the app container (`AppContainer`, manual DI, no Hilt).
- Logic with branches lives in pure Kotlin files (`*Logic`, `Spaces.kt`, `AgentSort.kt`, ...) with JVM tests. Composables only draw. Effect and `remember` keys must be value-equal.
- Bottom tabs: Spaces (first), Agents, Machines, Settings. Opening an agent goes to Chat (agent screen) or the live terminal, whichever was last used for that session (remembered per session; the Chat/Screen choice per program kind too).
- Changes (`ui/changes`, opened from an agent or a space) lists the files of the folder's repository and shows one file's diff, staged and unstaged together, new files included. The scripts and parsers are `ChangesProbe` and `DiffProbe` in `backend/GitChanges.kt`. They run over the machine's SSH login, so herdr-core and the Herdr TUI are the same. Read on opening and on a pull, never on a timer. Long lines wrap: a decision must not rest on a line whose end is off the screen. For the same reason it never says "same" or "no changes" unless git ended well (each part of the answer carries git's exit code), says at the top what is cut or hidden from git (index marks, `.git/info/exclude`, repositories inside), and shows text that an attribute told git not to show.
- Files (`ui/files`, opened from the agent's menu or a space) shows the folder and the start of its text files, read-only. One script, `FilesProbe` in `backend/Files.kt`, opens any path and answers with a folder, text or a reason; it runs over the SSH login like Changes, so both backends have it. It compares where the path really is (`pwd -P`) with where the root really is: that one check covers `..`, crafted names and links. A link that leaves the root is refused, because a cloned repository can hold `notes.txt -> ~/.ssh/id_ed25519`. The open path stays in memory (`OpenPath`): never put names or content in saved state, storage or logs.
- What a list does to a row is one thing used by Agents, Spaces and a space: `ui/agents/ListActions.kt` (answers, reply, peek sheet, move to space); `RequestText` and `CardActions` draw what a waiting agent asks and its buttons.
- The reply box is one thing used by Chat and the live terminal: `ui/reply/Composer.kt` draws it, `rememberReplyBox` wires the draft, guarded send, dictation, attachments and slash commands. Change it there, never in one screen; what only one screen has (the strip of terminal switches, the editor button, 48 dp buttons) is a field of `ComposerUi` or `ComposerCallbacks`.
- Links in output are one thing: `ui/links/`. `LinkFinder` and `WebAddress` (pure, hostile text in `LinkFinderTest`) say what is a link and when it asks first, `LinkHost` around the pager page opens it. Chat, the screen text and the live terminal only read `LocalLinks`. An address asks first when its words are not plain ASCII or when a part of it is hard to see on its background (`hardToSee`, contrast under 3 to 1; termlib gives the colours of each cell). Never open an address from output any other way: the Markdown renderer's own links open every scheme without asking.
- Search in output is `ui/search/` (pure: `Hits` keeps the current match, `LogReader` the history) and one `SearchBar` for both views. The screen text reads the whole history once and lays the short reads over its end; the live terminal searches termlib's buffer (`TerminalFinder`). What was searched is said in the bar whenever it is not everything. The words stay in memory (`SearchWords`): never store or log them.
- Colours only from `ui/theme`. See section 8 for the design rules.

## 3. The Herdr data model

- **Machine**: one saved SSH target in Herdroid. Two saved machines can lead to the same Herdr (same host and port, or one is the other's jump host); the Machines screen warns. A herdr-core can also have other machines added to it; their terminals come back as `machine/tN` and are shown only under the machine that really runs them (0.24.0 dedupe). Two machines with the same name need care: ids, not names, are keys.
- **Terminal / agent**: a terminal id (`t7`, or `box/t7` addressed across machines). It has `status.state` (working, blocked, done, idle, error), `cwd`, `task`/title, program, optional `parent` (a helper started by another agent), and **labels** (string key/values).
- **Helpers and parents**: a terminal with a `parent` is a helper; `backend/Nesting.kt` hangs it under its parent and lets the parent show its most urgent child's state (a blocked helper must still surface).
- **Labels** that Herdr itself defines (`docs/labels.md` in the Herdr app repo): `herdr.seen=<turn>` (shared unread: looking on any client clears "done" everywhere), `herdr.pinned=1`, `herdr.space`, `herdr.tab` (which space/tab a terminal belongs to). Herdroid reads and writes these; see `backend/Seen.kt`.
- **Spaces** live in the per-machine core document **`herdr-app`**: `{ spaces: [ { id, name, folder, tabs: [ { id, name, root } ] } ] }`, where `root` is the desktop's pane tree (`content.terminal` in leaves, `children` in splits). Rules, all non-negotiable:
  - Read the document with its version, edit **the JSON that was read** (every field we do not name passes through untouched, in order, so a newer Herdr's fields survive), `doc.set` with that version, on `conflict` read again and redo the edit (4 tries, then stop and say so).
  - Never write a document that is not an object with a `spaces` array.
  - Only `backend/core/SpacesDoc.kt` and `CoreBackend.editDoc` do this. Writes today: a terminal started into a space (space and tab, as Herdr's own `hm` does it), move to space (an existing space or a new one; an agent without a pane gets one, so one in "No space" or placed only by its labels can move) and delete space (the space goes out of the document and its terminals' `herdr.space` / `herdr.tab` labels are cleared, so nothing puts it back). Nothing renames a space, and a space outlives its sessions: a move that takes the last pane out leaves the space there with an empty `tabs` array, which the Spaces tab shows and the space screen opens as its "No agents here" state. The user deletes a space when he wants it gone (the space screen's header button, or a long-press on its card); the confirmation names the sessions that carry on in "No space", and none is killed. Herdr TUI machines have no spaces, so the button is hidden there.
  - An empty space is `{ id, name, folder, tabs: [] }`. Herdr itself never wrote one that this app could read (herdr-core knows nothing of spaces: it stores the document as it is given, and the desktop, which does close spaces, was not available on a test host), so this shape is ours and `SpacesDoc.parse` takes it as a space with no tabs.
  - Placement of an agent: the document wins; a live terminal the document does not list yet is placed by its `herdr.space`/`herdr.tab` labels; a helper without a place follows its parent. Spaces are re-read at connect, on a document change and every 20 s. A layout that cannot be read leaves agents where they were, without an error.
  - The TUI has no space document: its workspaces, tabs and panes show as read-only spaces (`backend/tui/TuiSpaces.kt`), and the writes (new space, start into a space, move) are hidden there, not broken.
- **Templates** (`hc run <template> "<task>"`): the New session screen starts shells, commands and installed agent CLIs; it probes the machine (`HostProbe`) for about 30 known agent CLIs, home folder and the login shell's PATH.
- **Programs and resume**: `Programs.kt`, `Resume.kt`, `AgentProgram.kt` hold recognition (looking through node/bun/python/uv/sudo/env launchers) and per-program resume flags (Herdr's own table).
- **Status for terminals that report none** comes from Herdr's detection manifests, then the terminal title, then our own patterns, worked out by `conn/StatusReader` and marked `Agent.inferred` (`docs/HARNESSES.md`). A server-reported status is never overridden.

## 4. Build and test locally

Prerequisites: JDK 17+, Android SDK (platform 37.1, build-tools 37.0.0), and for emulator checks `emulator`, `platform-tools` and a `system-images;android-37.0;google_apis;x86_64` image. `ci/setup.sh` shows exactly what CI adds to its base image.

```bash
./gradlew testDebugUnitTest                       # unit + Robolectric + Roborazzi verify (about 2-4 min warm)
./gradlew testDebugUnitTest --tests '*SpacesTest' # one class while iterating
./gradlew assembleDebug assembleRelease           # release = minified (R8); APKs under app/build/outputs/apk/
ci/gradle-retry.sh testDebugUnitTest assembleDebug assembleRelease   # exactly what CI runs
./gradlew testDebugUnitTest -Proborazzi.test.record=true             # re-record screenshot goldens
./gradlew testDebugUnitTest -Proborazzi.test.verify=true             # check them
```

**With Docker (no JDK or SDK needed, the checked setup on the owner's laptop):** `scripts/docker-gradle.sh` runs Gradle in the image `release.yml` uses, plus `ci/setup.sh`. Output lands in `app/build/` as usual, release APKs are unsigned.

| Mode | Command | What it proves |
|---|---|---|
| Quick, while iterating | `scripts/docker-gradle.sh quick` | It compiles, and the tests that name something you changed since `main` pass. A change under `ui/` also runs every screenshot class. A change to resources, the manifest or build files runs all tests. |
| Quick, your pick | `scripts/docker-gradle.sh quick '*SpacesTest'` | It compiles and these tests pass. |
| **Full, before every merge** | `scripts/docker-gradle.sh` | Every test really ran (never taken from a cache), all screenshots match, and the debug and minified release APKs build. |

Quick is a guess (`scripts/tests-for-change.sh`): it misses tests that reach your change through other code, and it never runs R8. Do not call work done on a quick run. Any other arguments go to Gradle as they are.

- **Screenshots are only compared with `-Proborazzi.test.verify=true`.** Quick and full pass it. A plain `./gradlew testDebugUnitTest`, and so CI and `release.yml`, draws the screens but compares nothing.
- All worktrees share one container, `android-gradle-build`, with warm Gradle daemons. It starts by itself and stops after 15 minutes without a build. One build runs at a time, the others wait their turn. Killing the script stops its build.
- The container sees only this repo's own folders: the main checkout and the worktrees from `git worktree list`. A worktree made while it runs is not in it, so the first build there replaces the container once it is free, with a cold start. The Gradle cache, Robolectric jars and debug key live in the `android-gradle-shared` volume. Never use that volume from a second container: Gradle's locks only work inside one.
- The daemon, incremental Kotlin, build and configuration cache and four test JVMs are switched on by the script only. `gradle.properties` keeps the CI values.
- Do not edit the tree while a build runs: tests read `RELEASE_NOTES.md` and the sources from it.
- A screenshot of something that loads off the main thread (markdown, images) needs `shot(name, loads = true)`, or it may be taken too early.

- Goldens: `app/src/test/screenshots/`. Re-record only when the change is meant to alter pixels, then **look at the PNGs** and commit them with the change. Light theme is covered by goldens too.
- Test fakes: `app/src/test/java/dev/dickey/herdroid/testing/` (`FakeCoreServer`, `FakeTuiServer`, `Fixtures`, `MemoryByteLink`, `Eventually`). Screen fixtures for harness detection: `app/src/test/resources/screens/`.
- A 4 GB machine will OOM a parallel Gradle run (a cancelled CI run is an OOM). Use `--max-workers=4`, one Gradle at a time, and do not start an emulator while a Gradle build is running on a small machine.
- Do not run heavy builds or tests inside any small container or pod; they OOM their memory limit.

### Remote build host (optional)

`scripts/remote-gradle.sh`, `scripts/remote-emu.sh` and `scripts/start-emu-container.sh` exist for a maintainer who builds on a separate Docker host over SSH: `BUILD_HOST=user@host scripts/remote-gradle.sh testDebugUnitTest` rsyncs the tree, runs Gradle in the CI toolchain image (`ci/Dockerfile`), and pulls APKs and goldens back into `build-out/`. They need only `ssh`, `rsync` and Docker on that host, and nothing in them is specific to one machine. **On your own laptop ignore them**: run `./gradlew` directly and use `scripts/emu.sh` (plain local adb). Keep the scripts working; do not delete them.

### Emulator checks (local)

The SDK can live in your home folder, no root needed. Without a JDK for `sdkmanager`, run it from the CI image with `~/Android/Sdk` mounted and `--sdk_root` pointing at it (packages below plus `cmdline-tools;latest` and `build-tools;37.0.0`, 6.5 GB). Then:

```bash
export ANDROID_HOME=$HOME/Android/Sdk JAVA_HOME=<a JDK 17 or 21>
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
sdkmanager "emulator" "platform-tools" "system-images;android-37.0;google_apis;x86_64"
echo no | avdmanager create avd -n herdroid -k "system-images;android-37.0;google_apis;x86_64" -d pixel_6
emulator -avd herdroid -no-audio -gpu host &            # add -no-window on a headless box
adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done

scripts/emu.sh install app/build/outputs/apk/debug/app-debug.apk   # uninstall first if signed by another key
scripts/emu.sh launch dev.dickey.herdroid.debug      # check the real applicationId in app/build.gradle.kts
scripts/emu.sh ui > /tmp/ui.xml; scripts/emu.sh shot /tmp/s.png    # LOOK at the PNG; bounds are in ui.xml
scripts/emu.sh log dev.dickey.herdroid.debug
```

- Pixel 6 is 1080x2400 at 2.625 px/dp. Measure bounds from `ui.xml` instead of eyeballing.
- Boot the emulator once and keep it up; `install -r`, never cold-boot per change. One emulator at a time on a modest machine.
- The emulator reaches the host at `10.0.2.2` (that address is allowed in the hygiene test). Android 17 needs `ACCESS_LOCAL_NETWORK` for LAN hosts, the emulator's host alias included.
- Debug builds are signed with a per-machine debug key: uninstall before installing a build signed differently (this wipes the app's data).
- Roborazzi and Robolectric do not model the keyboard, insets, touch, Doze, widgets in a real launcher or the Keystore. Check those on the emulator, and say "not verified: needs a phone" for anything neither covered.

### Throwaway Herdr test hosts (never real machines)

Run Docker containers on your machine and reach them from the emulator at `10.0.2.2` (host-mapped ports, e.g. 22022 TUI host, 22023 core host, 22024 core-only host). Do not remove containers you did not create.

- **Core host**: a Debian image with sshd, a test user, and the `herdr-core` binary running headless. A dummy agent is a terminal started with `hc run --bg --name <n> <script>`; the script drives state by printing OSC 7501 (`ESC ] 7501 ; state=blocked:app=claude:kind=permission:msg=<base64> ESC \`) plus the prompt text, then reading a key. Changing the `msg` while still blocked tests a prompt changing from A to B.
- **Core-only host**: the TUI image with its entrypoint replaced so only sshd runs, no `herdr`, no tmux: `docker run -d --name herdr-coreonly-test -p 127.0.0.1:22024:22 --entrypoint /bin/bash <tui-image> -c '/usr/sbin/sshd; exec tail -f /dev/null'`, then copy the app's public key to `/home/tester/.ssh/authorized_keys` (owner `tester`, mode 600). Use `hc` inside it as the desktop for shared labels (`herdr.seen`, `herdr.pinned`) and for spaces.
- **TUI host**: the same image with the Herdr TUI running in a server session. The dummy agent is a pane whose process calls `herdr pane report-agent` (`pane.report_agent`) with a blocked state, prints a `(y/n)` or numbered prompt, and reads a key.
- Quirks: `herdr agent attach <target> --takeover` needs the target before the flag. The core replay begins with alt-screen-off resets the terminal view cannot paint, so the app strips them.
- No real AI keys in any test host or test. Dummy agents are scripts, not models.

## 5. Release process (exact)

Versions come from the tag: `vMAJOR.MINOR.PATCH` gives `-PversionName=X.Y.Z` and `-PversionCode = MAJOR*10000 + MINOR*100 + PATCH` (0.26.0 is 2600). Never change the scheme: a lower code cannot install over a higher one. The build file defaults to `0.0.0-dev` / `1`.

1. Work is on `main` (small commits), and the main CI run for that exact commit is green (the release workflow runs the unit tests again but do not rely on that).
2. `CHANGELOG.md`: rename `## Unreleased` to `## X.Y.Z` and write it for the record: detailed, plain English, what the user sees, plus what is not verified.
3. `RELEASE_NOTES.md`: rename its `## Unreleased` to `## X.Y.Z` too. 2-5 one-line, user-facing bullets, brief (the owner's rule). This is shown in the app under Settings, What's new, and a unit test (`ReleaseNotesTest`) fails if a CHANGELOG version has no notes section. If Unreleased has no bullet for a user-visible fix, add one.
4. Commit `Release X.Y.Z`.
5. **Release gate** (section 6) on that commit. Do not tag before it passes.
6. Annotated tag whose message is **exactly the RELEASE_NOTES section body** (the bullets), not the CHANGELOG: `git tag -a vX.Y.Z --cleanup=verbatim -F notes.txt` (write the bullets to a file first; `--cleanup=verbatim` keeps any `#`). Commits must carry the owner's noreply identity configured in the repo (`git config user.name` / `user.email` are already set locally; do not commit under another identity).
7. Push `main` and the tag (only when the owner asks you to release): `git push origin main vX.Y.Z`. If a first push of main and a tag together into a fresh repo triggers no run, re-push the tag. The workflows have no `workflow_dispatch`.
8. `.github/workflows/release.yml` (trigger: tag `v*.*.*`) refuses to run without the four signing secrets (`ANDROID_KEYSTORE_B64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `ANDROID_KEY_ALIAS`), runs tests, builds `assembleRelease -PversionName -PversionCode`, verifies the signature (refuses `CN=Android Debug`), writes `herdroid-X.Y.Z.apk` and `herdroid-X.Y.Z.apk.sha256`, then the `publish` job creates the GitHub release with the tag message as body (plus APK size and sha256) and uploads both assets. **The signing keystore lives only in GitHub Actions secrets**; never create, print, move or commit one.
9. Say "out" only after the release page shows both assets and is not a prerelease (`releases/latest` and the in-app updater skip prereleases, including 0.x). The in-app updater reads the release **body** (the tag message) for the "What's new" of a waiting update, and verifies the APK's sha256.
10. A pushed tag is never moved or deleted. A bad release is fixed with the next patch.

CI flakes: a failed plugin or dependency download in CI (Maven Central answering 429) is a flake; `ci/gradle-retry.sh` retries three times, and if it still fails re-run the job. A cancelled run on a small runner is an OOM.

## 6. The release gate (0.16.0 crashed at launch)

0.16.0 shipped crashing before the first screen: the home-screen widget (Glance) pulls in WorkManager, R8 stripped `WorkDatabase_Impl` (a Room database created by reflection), and `InitializationProvider` died at launch. Debug-only emulator passes had hidden it since 0.9.0, because debug builds are not minified. Unit tests cannot see R8.

Before every tag:

1. `./gradlew assembleRelease` (minified).
2. `scripts/check-release-dex.sh app/build/outputs/apk/release app/build/outputs/mapping/release/seeds.txt <classes>`: lists classes that are only ever created by name. At minimum the three manifest components (`dev/dickey/herdroid/update/UpdateInstallReceiver`, `notify/AlertReceiver`, `notify/WatchService`), `androidx/work/impl/WorkDatabase_Impl` and `dev/dickey/herdroid/widget/HerdroidWidgetReceiver`. CI runs the same check after `assembleRelease`.
3. Sign that APK with a **throwaway** key (never the release key): `keytool -genkeypair -keystore /tmp/throwaway.jks -alias t -keyalg RSA -validity 30 -storepass <any> -keypass <any> -dname CN=throwaway`, `zipalign -f 4 in.apk aligned.apk`, then `apksigner sign --ks /tmp/throwaway.jks --out signed.apk aligned.apk` (build-tools 37.0.0).
4. Install on the emulator as `dev.dickey.herdroid` (the release applicationId has no `.debug` suffix; uninstall any other signature first), launch it, `adb logcat -b crash -d` and `adb logcat -d | grep -E "FATAL|E AndroidRuntime"` must be empty (plain `AndroidRuntime` lines at level D or I come from the launch tool), and the first screen must render. Walk the Spaces tab, open the demo, open Settings.
5. If the change touched SSH, serialization, notifications or the terminal, also exercise that on the release build against a throwaway Herdr test host (section 4).

`scripts/gate/install.sh` does steps 2 to 4 up to the crash check, `scripts/gate/host.sh` gives a test host with agents that ask (docs/TAKEOVER.md section 4). It takes about 3 minutes. If an agent has uncommitted edits in the main checkout, build the hotfix in a separate `git worktree`.

The repo skill `.claude/skills/release/SKILL.md` has the same procedure as a checklist.

## 7. Known traps and lessons

- **R8**: JSch creates ciphers and key exchanges by name (`Class.forName`); termlib's JNI finds members by name; WorkManager's Room DB is reflective; kotlinx.serialization needs its serializers kept. Every block in `app/proguard-rules.pro` exists because a minified build broke without it. After editing it, build the release and run the dex check.
- **Probe script, stderr and NUL bytes (fixed in 0.26.1)**: the New session probe ran `head -n 1` on a native agent binary; on a machine whose `sh` is bash (Arch, Fedora, Nix) bash printed a null-byte warning on stderr, and the SSH reader throws away the whole answer when stderr has text. Result: "No agents found here". The probe now silences stderr from its first command and strips NUL bytes. Lesson: any remote script must keep stderr empty on success, and be tried under dash **and** bash.
- **Exit 127 / 126 and the shebang check**: a launcher script pointing at a missing interpreter looks installed. The probe reads each program's first line, leaves out broken ones, and starts programs by the absolute path it found. A start that dies at once with 127/126 gets a plain message with the first output line, and the machine is re-probed.
- **Transcript locator** (`TranscriptLocator`): chat reads a session file or database on the remote machine with read-only `sh -c` scripts. Every changing value (folder, id, path, offset) is a separate single-quoted argument of a constant script, never part of the script text. A folder lookup only takes a file written since the terminal started, or a fresh Claude would open the old conversation of the same folder (0.24.0). Database programs (Hermes, Crush, goose) need `python3` on the machine and ignore the "not before" rule.
- **Messages typed while Claude works** are saved as an `attachment` line (`queued_command`, `commandMode` `prompt`), never as a user line. The parser reads both.
- **A message on its way** (`backend/chat/PendingSends.kt`, held by `SendEcho`) shows as a grey bubble until the transcript has it. It is matched by its words, not by time (phone and machine clocks differ), and each real message replaces one bubble. One that never arrives goes 30 s after the agent is free, 10 min at most; a failed send removes it and leaves the text in the box. A parser that rewrites what the user typed must still match in `PendingSends.same`, or the message shows twice for that time.
- **Chat or screen text** is decided in `ui/agent/ChatOrScreen.kt`. "Not read yet" (the chat, or a saved choice) is a third state with its own view, never the screen text. It ends after 15 seconds. `LastChats` keeps the last 8 chats in memory so a session opened again shows at once.
- **Herdr types into sessions too.** Its notices and other agents' messages are one `<hc>` element, recorded as if the user typed it. `ChatReducer` turns it into a grey line through `HerdrNote`, for every program.
- **Reading git runs programs**: a plain `git status` or `git diff` starts the repository's clean filters, fsmonitor, textconv and external diff, rewrites the index, and can fetch over ssh in a partial clone. Every git call goes through `backend/SafeGit.kt`, which switches all of that off (filters by name, since git has no switch for them). `GitChangesTest` plants each one and checks that none ran and that `.git` is unchanged. The price: a Git LFS file that was touched shows as changed. Long calls go through its `g`, which ends git after a time limit on the machine itself, with `timeout` or without it (macOS, old BusyBox): closing the SSH channel does not stop a git that is not writing. Never pass `-U` with `--numstat` or `--shortstat`: it adds the whole patch, and file content can then pass for counts.
- **`$(pwd -P)` drops line breaks at the end of a name**, so a folder `app<line break>` beside `app` passes for `app` in a path check. `FilesProbe` adds an x and takes it off again. And a program started by a script is not ended with it by BusyBox's `timeout`: `head` runs in the background with a `trap` that ends it.
- **A script that goes into a user's folder must not run what lies there**: with `.` or an empty entry in the login's PATH, a file named `stat` in that folder would run. Such a script starts with `SafePath.SET`, before its first `cd`. `FilesProbe` and `SafeGit` do; `TranscriptLocator` never enters the folder.
- **A glob reads the whole folder into the shell.** `FilesProbe` counts first and stops at 20,000 names ("Too many files to show"). The count uses `find`: BusyBox `ls` has no `-f`.
- **A remote command that reads stdin needs an end of input.** JSch's channel closes both ways at once, so writing and then closing the channel also ends the output. `ByteLink.endInput()` closes only the output stream (JSch sends CHANNEL_EOF), which is what `TemplatesProbe`'s write needs; without it `cat` waits for ever and the command hits the time limit. `execStdinLimited` is the sibling of `execBytesLimited`.
- **A save must not overwrite what somebody else wrote.** The template editor re-reads the file before writing and refuses on a difference (**content**, not mtime: a time would need another program and differs between machines). A duplicate's name is checked against the whole folder (`templateNames`), not against `templates.list`, whose broken files are left out.
- **A Material `AlertDialog` never goes idle in a Robolectric screenshot.** A golden of one hangs for the whole minute in NATIVE graphics mode; a `Dialog` with the app's own card (rounded `Raised` surface, `SolidButton` and a text Cancel) draws and idles like every other overlay.
- **Tests with links that leave the temp folder** must not use Kotlin's `walk` or `deleteRecursively`: both follow links and would delete what is behind them. `FilesTest.tree` uses `Files.walk`, which does not.
- **Duplicate machines**: one Herdr reached by two saved machines, or a core listing other machines, shows every session twice. Handled by the `machine/tN` filter and the Machines warning; keep keys machine-id based.
- **The live terminal needs its own SSH connection**; core replay starts with alt-screen-off resets that are stripped; full-screen programs have no scrollback so a drag sends wheel events or Page keys; Kitty images only draw for output received while the terminal is open.
- **Send guard**: core refuses a send into a blocked terminal unless forced; the TUI has no such guard, so the client guard (`sendGuard`) applies to both and sending into a blocked agent needs a second explicit tap. Approve/Deny walks select menus (Claude's folder-trust prompt included) on both backends.
- **What an approval is about**: the server's message is often only "permission prompt", and anything that prints in the terminal can set it. A command can draw a header, a rule or a question of its own inside the prompt, so `PromptDialog` only trusts lines no further right than the real question, and nothing that is shown is ever taken out of the command. The headline is what runs; the agent's description is only quoted under it. `Approval.certain` is false whenever the prompt was not read whole, or does not match the waiting call: then no Approve in alerts, the lists or by swipe. A list that cuts the command, or has a marked line in it (`Approval.lookFirst`), shows Review, which opens the agent, in the place of Approve; so does an alert. Approve and Deny press the answer that was read with the prompt (`answerShown`), never a second reading. `PromptMenu.yes` never means a lasting yes. `RiskyLines` only points: a line it does not mark is not called safe. New ways to fool the card go into `ApprovalAttackTest`.
- **Notifications**: a foreground service type `remoteMessaging`, no wake lock, no boot receiver. The service also stops when every real machine has its alerts off. A mute is kept on the phone by agent, ends by the clock, and is dropped only when the machine's own list no longer has the agent (`Mutes.gone`), never because it is out of reach. A prompt that still waits when the mute ends alerts then. Two action intents that differ only in extras are one `PendingIntent`: give each button its own action string. Android drops activity launches from the background; hold the intent and notify.
- **A call started by a tap that closes its sheet or dialog must run in the app scope** (`AppContainer.scope`), never in `rememberCoroutineScope`: closing removes the composable and cancels the call at its next round trip, without a message. It looks fine on a fast link. This hit End, Rename and Move to space; test with a delayed backend (`MoveDialogTest`) and, on a container, `tc qdisc add dev eth0 root netem delay 400ms`.
- **A frozen core ignores every request, `hc server restart` included** (it waits for the core over the same route). The command-line fallback (`CoreCommand.SERVER_RESTART`) therefore checks `hc server status` against a 5 s limit and, when it hangs, kills only the `herdr-core serve` process — TERM, a re-read, then KILL — because a separate process, `herdr-core hold`, keeps the user's programs running and must never be signalled. Its refusal words (`none`, `several`, `noholder`) become plain messages; success is decided by `server.status` (a different pid, or an uptime younger than the wait when the old pid was unreadable).
- **A dead login looks open for up to 30 s** (until JSch misses its keepalives), and a cancelled connection loop closes some time after its replacement has started. So never judge a login by `isOpen` alone after a reconnect, and never close "whatever the pool holds" (`NetworkFlapTest`).
- **A tap in the live terminal**: termlib says that there was a tap, not where. `TerminalCells` notes the finger and measures a cell exactly as termlib 0.4.0 does (`measureText("M")`, rounded-up line height): check both when the library is bumped. termlib also drops an OSC 8 link that does not end on the row it started on, and `terminal.read` / `pane.read` as we use them do not say which lines are wrapped. The live terminal does not always know either: herdr-core draws plain rows after a size change (the keyboard opening is one), and `softWrapped` is then false. So its search also joins a row that is full to its last column with the next one when that starts with text (`SearchRow`). The search of the screen text joins nothing: the reads do not give the width either.
- **How far back one can read**: termlib 0.4.0 keeps 1,000 lines of history, without a setting. The Herdr TUI's `pane.read` gives 1,000 lines at most whatever is asked, and sets `truncated` (its source, `read_terminal_snapshot`). For herdr-core's `terminal.read` no limit is known. Once termlib's history is full every new line moves the others, and its scroll position does not follow: `LineNumbers` and `ViewHold` make up for that while a search is open.
- **termlib's internal types and `?: continue`**: in `org/connectbot/terminal` the compiler can turn an inferred internal type into a cast to `error/NonExistentClass`. It builds, and crashes when that line runs. Write the type out; `TerminalFinderTest` looks for it in the compiled classes.
- **termlib cannot render in a JVM test**: its emulator loads libvterm through JNI (`no jni_cb_term in java.library.path`), so no Robolectric test sees real terminal pixels and no golden shows terminal output. The Settings preview (`ui/terminal/TerminalSample.kt`) draws sample text with the same colours instead; keep the two in step when termlib's colours change.
- **The terminal's colours are a saved choice** (`TerminalLook` in `ui/theme/TerminalLook.kt`, Settings > Terminal > Terminal colors). termlib 0.4.0 offers the 16 ANSI colours, the default foreground and background and the selection, and nothing else: no line height (the row pitch is `ceil(descent - ascent)` of the paint, inside the renderer), no cursor colour (the cursor is the cell under it inverted). Font weight is only reachable through the `Typeface`, and every font in the catalogue is a static regular/bold Nerd Font, so there is no medium to build. The agent screen's own text view still draws `TerminalPalette` whatever the choice.
- **Debug installs** are signed differently per machine: uninstall before reinstalling.
- **A golden of an open menu is not pixel-identical between runs**: with a popup up, the icon behind it (the "More" dots) lands a pixel off now and then. `ScreensShotTest.shotOpened` captures with a 2 px shift and colour tolerance (`SimpleImageComparator(32f, 2, 2)`) and only there; every other golden compares strictly.
- **CI**: flaky plugin download, re-run the job; the release job also runs unit tests. Pinned container digest: if it vanishes, update `ci/Dockerfile`, `ci/setup.sh` and both workflows in one commit.
- **Robolectric** reports `isImeVisible` true from first composition and misses rest-at-top scroll bugs after flings; only an emulator catches those. A model (or a human) confidently inverting `SystemBarStyle` is caught only on the emulator.
- Harness fixtures under `src/test/resources/screens/` are written to match the manifests and documented prompts, not captured from live sessions. A passing test proves the matcher, not the real program.
- Do not parallelise Android build lanes on a modest machine: two Gradle builds plus two emulators once left a dev box with 4 GB free and hung it. One build or emulator at a time.
- `/tmp` may be RAM on some systems: keep big clones and build output elsewhere.

## 8. Product and design rules

- **Design language**: the owner's shared design system (a private reference). Its rules, as Herdroid follows them, are in `.claude/skills/design-system/SKILL.md`: OLED black dark theme by default (light opt-in), one swappable accent (gold default), Inter, 8 dp grid, 48 dp targets, colours only from `ui/theme`, flat (no shadows, gradients or card borders).
- **Plain-English UI copy**: sentence case, short, active; no exclamation marks, emoji, "please", "successfully" or "Loading...". Errors say what failed and offer one action ("Couldn't reach the machine" + Try again). Say less: remove words before adding them. Keep jargon (OSC, JSON-RPC, doc versions) out of the UI; explain things the way you would to someone who has never seen the source.
- **Simple, clear hierarchy**: one obvious primary thing per screen; secondary actions in menus and sheets; no duplicate entry points. Taps to act is the metric.
- **Chat first**: a session opens in Chat when its program has a chat view. Live terminal is one tap away.
- **Feature quality bar and parity**: the standing order is feature parity with the upstream Herdr desktop app, in rank order (`docs/BACKLOG.md`; the GitHub issues labelled `parity` are the live list, issue #N is rank PN). Each feature is complete (both backends where they can do it, demo mode, tests, screenshots in both themes, docs) before the next starts. User feedback jumps the queue. Features the TUI cannot do are hidden there, not broken.
- **Brief release notes**: 2-5 one-line bullets in RELEASE_NOTES.md; the detail goes in CHANGELOG.md.
- **Public repo**: no IPs, hostnames, tailnet names, usernames, emails, keys or tokens in code, tests, docs or fixtures. Brand marks are used for identification only and attributed in `docs/ICONS.md`; check licences before adding assets (`licenses/`, `NOTICE`).
- Herdroid is independent of the Herdr project and says so; do not imply endorsement.

## 9. Open work

The live list is the GitHub issues (`parity` label) plus `docs/BACKLOG.md` (a research write-up from 2026-12-15; its checkboxes lag the shipped work, so verify an item against the code and CHANGELOG before starting it).

Unverified or open (see also docs/TAKEOVER.md section 6):

- **Move to space** and the `herdr-app` document writes are tested only against the document model and herdr-core, never against a real Herdr desktop app. Test against a throwaway desktop if one is available, otherwise ask the owner to try it and report.
- **Non-Claude chat parsers** (Codex, Pi, Hermes, Qwen, Gemini, Kimi, Aider, Crush, goose) were written from public source, not real sessions. Settings, Diagnostics marks them "verified from source, no real capture". Fix them when real sessions disagree; capture a real session (scrubbed) as a fixture when you can.
- Chat left-overs: **Load earlier** (paging), a **stale conversation** when a new session starts in the same folder (partly fixed in 0.24.0; Hermes, Crush, goose and TUI without a session id remain), **OpenCode** (and OpenHands) chat, and a Kitty-image **tap** to open the viewer (termlib has no hook).
- **Pinch to zoom** in the terminal, touch scrollback, long-press select and copy, close and reopen, Approve from a notification on the TUI, other Herdr versions, Windows hosts, SSH certificates and jump hosts: never verified on a real phone (README Status says so; parts of that paragraph may be stale).
- Real marks for the harness logos where licences allow (`docs/ICONS.md`).

## 10. How to work here

- Small commits, one concern each. Tests with every change, at the cheapest level that can fail. Never delete or loosen a test to get green.
- Compile after every change; fix the first error only; three failures on one error means stop and rethink.
- Build the minified release before calling a change done if it touches SSH, serialization, the manifest, notifications or anything created by name.
- Test only against **throwaway** Herdr instances or containers, never the owner's real machines or sessions. No real AI keys anywhere in tests. The owner's phone and emulator session may hold real sessions: inspect, never type or send.
- Do not push or tag unless asked; the agent that runs the project has a standing yes (`docs/agent-memory/release-automatically.md`). Never force-push; never move a tag.
- Do not add dependencies, permissions or Google/Firebase SDKs without asking; state why in the commit message.
- Do not touch the Gradle wrapper, signing config, `applicationId`, the versionCode scheme or tool versions (AGP, Gradle, Kotlin, Compose BOM, compileSdk) unless the task is about that.
- **Hygiene scan before every push** (RepoHygieneTest covers part of it, run the rest yourself):

  ```bash
  git diff origin/main | grep -E '^\+' | grep -iE '192\.168|100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.|\.ts\.net|BEGIN .*KEY|ghp_|sk-ant|/home/[a-z]|/Users/'
  ```
  Anything that matches must go, unless it is the package name `dev.dickey.herdroid` or the emulator host alias `10.0.2.2`. Also scan for the owner's real name, email and domains.
- Update `CHANGELOG.md` and `RELEASE_NOTES.md` under `## Unreleased` with every user-visible change, in the same commit, and tick off or update the backlog issue.
- Keep this file current: when you learn a trap, add it to section 7 in the same commit.
