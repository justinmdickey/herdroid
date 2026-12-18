# Herdroid

**New machine, or taking over? Read `docs/TAKEOVER.md` first.**

Native Android client for Herdr (coding-agent multiplexer). Package `dev.dickey.herdroid`. Read `README.md` for what it does, then **`docs/HANDOFF.md`** for everything else: architecture, the Herdr data model, local build and emulator checks, the release process and gate, known traps, design rules, open work. Repo skills for the recurring procedures are in `.claude/skills/` (`release`, `android-dev`, `design-system`).

## Build and test

`./gradlew testDebugUnitTest assembleDebug assembleRelease` (CI runs the same through `ci/gradle-retry.sh`). Run the minified release before trusting a change that touches SSH or serialization: R8 strips classes JSch loads by name (`app/proguard-rules.pro`). Details, emulator steps and the optional remote build host scripts: HANDOFF sections 4 and 6.

## Rules

- Public repo: no IPs, hostnames, tailnet names, keys, tokens, emails or personal names in code, tests, docs or fixtures (`RepoHygieneTest` checks part of it). Scan your diff before every push (HANDOFF section 10).
- New server kinds implement `HerdrBackend` and plug into `BackendFactory`; screens never know which kind they talk to.
- Screens are stateless `*Content` composables fed plain data (so Roborazzi needs no container) plus a thin `*Route` that wires the app container.
- Design language: the shared design system (dark surfaces, one accent, Inter, 8 dp grid). Colours only from `ui/theme`. Minimal words in the UI, plain English. See `.claude/skills/design-system`.
- The per-machine `herdr-app` document (spaces and tabs) is written, but only through `backend/core/SpacesDoc.kt` and `CoreBackend.editDoc`: read with its version, edit the JSON that was read (every field we do not name passes through untouched, in order), `doc.set` with that version, and on a `conflict` read again and redo the edit (4 tries, then give up and say so). Never write a document that is not an object with a `spaces` array. Writes are: a terminal started into a space, and move to space (an existing one or a new one; an agent without a pane gets one). Writes are also delete space, which takes one out. Nothing renames a space, and a space outlives its last session: a move that takes the last pane out leaves it in the document with an empty `tabs` array, and only deleting it (the space screen's header, or a long-press on its card) takes it out. Deleting clears the `herdr.space` / `herdr.tab` labels of its terminals, so the document does not put it back; nothing is killed.
- Test only against throwaway Herdr instances or containers, never real machines or sessions. No real AI keys in tests.
- Tests with every change. Never delete or loosen a test to get green. Small commits.
- Do not tag or push unless asked. The agent that runs the project has the owner's standing yes for both (`docs/agent-memory/release-automatically.md`); the agents it starts do not. Versions come from the tag via `-PversionName` and `-PversionCode`. A pushed tag is never moved.
- Releases: CHANGELOG.md (detailed) and RELEASE_NOTES.md (2-5 brief bullets) both rename `## Unreleased`; the annotated tag message is the RELEASE_NOTES section; run the release gate first (minified build, throwaway key, launch on an emulator). Use the `release` skill.
- Never touch signing, the Gradle wrapper, `applicationId`, the versionCode scheme or tool versions unless the task is about that. The signing keystore exists only in GitHub Actions secrets.

## Test hosts for the live terminal

Run these as Docker containers on your machine and reach them from the emulator at 10.0.2.2 (host-mapped ports, e.g. 22022 for the TUI host and 22023 for the core host). Do not remove containers you did not create.

- **Core host:** a Debian image with sshd, a test user, and the `herdr-core` binary running headless. A dummy agent is a terminal started through `hc run --bg --name <n> <script>`. The script drives state by printing OSC 7501 (`ESC ] 7501 ; state=blocked:app=claude:kind=permission:msg=<base64> ESC \`) and the prompt text, then reading a key. Changing the `msg` while still blocked is how to test a prompt changing from A to B.
- **Core-only host (no TUI, a different path than the combined one):** the TUI image with its entrypoint replaced so only sshd runs, and no `herdr` or tmux. `docker run -d --name herdr-coreonly-test -p 127.0.0.1:22024:22 --entrypoint /bin/bash <tui-image> -c '/usr/sbin/sshd; exec tail -f /dev/null'`, then copy the app's public key into `/home/tester/.ssh/authorized_keys` (owner `tester`, mode 600). `hc` starts `herdr-core` on demand over SSH, so this is the plain herdr-core connection that Herdr desktop users have. Use `hc` inside it as the desktop for the shared labels (`herdr.seen`, `herdr.pinned`).
- **TUI host:** the same image with the Herdr TUI (`herdr`) running in a server session. The dummy agent is a pane whose process calls `herdr pane report-agent` (`pane.report_agent`) with a blocked state, prints a `(y/n)` or numbered prompt, and reads a key.
- **Live terminal quirks:** `herdr agent attach <target> --takeover` needs the target before the flag. The terminal opens its own SSH connection, because a PTY channel on the shared events session gets the connection dropped. The core replay begins with alt-screen-off resets that the terminal view cannot paint, so the app strips them.
- **Debug installs:** each build is signed with a per-machine debug key, so uninstall before every reinstall of a differently signed build.
