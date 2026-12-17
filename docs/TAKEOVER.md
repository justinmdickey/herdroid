# Takeover: start here on a new machine

You are the agent that takes over running Herdroid. The work moved from a laptop to this machine on 2026-12-17. This page says how to set up, how the owner wants you to work, and what is half done. `AGENTS.md` has the rules and `docs/HANDOFF.md` has the app itself. Check claims against the code: these pages lag.

## 1. Where things stand

- **0.29.0 is released.** `main` holds **0.30.0**: all its code and notes are merged and pushed, it is **not tagged**. At commit `5170594` the full build passed: every test, the screenshots, and the minified release. Commits after that only add scripts and docs.
- 0.30.0 is the Changes screen (#10), tappable links (#15), steadier connections (#59) and a release class check in CI. Fable reviewed the first two and found 11 problems; all are fixed, each with a test.
- No agents, branches or worktrees are left over. Nothing is stashed.

**First job: ship 0.30.0.**

1. CI on `main` is green. It has the new step "check-release-dex" for the first time: look at it.
2. Full build here, then the release gate (section 4). Already checked on the minified build at `5170594`, over real SSH: it installs and launches without a crash, approve from Spaces, alert buttons, and Changes from an agent (list, a diff, Back to the list and the agent). Nobody has checked yet:
   - **Changes**: pull to refresh, and opening it from a space.
   - **Links in the live terminal**: a tap opens the right address at more than one text size, scrolled up, and on a wrapped line. Scrolling, selecting and typing still work. Plain http, a label that lies and a partly hidden link ask first. `t1` jumps to that agent.
   - **Links in Chat and the screen text**, with the demo machine.
   - **Connections**: network off and on; a machine that is down; a refused sign-in that works by itself about 2 minutes after the key is installed.
3. Tag `v0.30.0` with the RELEASE_NOTES section as its message and watch `release.yml` (`release` skill). Today the notes have an `## 0.30.0` section in both files already.
4. Close #10 and #15. Close #59 too: what is left of it, herdr-core over one channel, was looked at and is not worth it (section 6 says why).
5. Tell the owner in three lines.

**Next:** search in a terminal's output (#14), then the file browser (#11, reuse `backend/SafeGit.kt` ideas: quoting, limits, an honest "cut" notice). Then pick from the issues by value.

**Open questions for the owner** (ask once, do not block on them):
- Did Move to space work on their real Herdr desktop? It was only ever tested against herdr-core.
- #18: should agents of machines that another machine links to be shown? 0.24.0 hides them on purpose, the issue asks for the opposite.

## 2. How the owner wants you to work

The full list is in `docs/agent-memory/`. Put it in your own memory first (section 3). In short:

- They set features and goals. You decide everything else and do it without asking: order of work, design details, agents, reviews, merges, releases, issues.
- **Replies are very short, in plain English.** Status updates: three lines at most, no tables: what changed, what is next, what you need from them. Use a technical word only when it is needed. Never claim an agent is working without checking.
- They send bugs and feature requests in the chat. Log each as a GitHub issue, bugs go first, and say so when it ships.
- Ship each sensible batch without asking. Always: the gate, green CI, the personal-data scan. Close issues once they are in a published release.
- Agents started with `hc run` do the real work. You plan, write briefs, review every diff, merge and release. Small edits you do yourself.

Limits that always hold: only throwaway Herdr hosts, never a real machine; scan every diff before a push, the repo is public; never force-push or move a tag; signing is not touched (the keystore exists only in GitHub secrets); no new dependency or permission without asking.

## 3. Set up this machine

Needs x86_64 Linux with `/dev/kvm`, about 16 GB RAM or more, 40 GB of disk. A build may take 10 GB of memory and 12 cores (`MEM`, `CPUS` in `scripts/docker-gradle.sh`) and the emulator 3 to 4 GB more. With less, lower `MEM` and do not build while the emulator runs.

1. **Tools:** `git`, `gh`, `docker` (your user may use it), `python3`, `node`, `imagemagick` (to join screenshots), a JDK 17 or 21 for `apksigner` and `keytool`. On the laptop `apksigner` was run with JDK 21.
2. **Herdr:** `herdr-core` with `hc` linked to it (the laptop had 0.1.22) and Claude Code. Run yourself inside a Herdr terminal, so that the agents you start show up under you and the owner can watch from the phone.
3. **Logins, done by the owner:** `claude`, `gh auth login` (scopes `repo` and `workflow`), and an SSH key for git on GitHub. Do not copy keys or tokens from the laptop yourself.
4. **Clone and set the git identity of this clone** to the noreply address that the last commits use. Never commit with a private address:

   ```bash
   git clone git@github.com:justinmdickey/herdroid.git && cd herdroid
   git config user.name "$(git log -1 --format=%an)"; git config user.email "$(git log -1 --format=%ae)"   # check: it ends in users.noreply.github.com
   ```
5. **Memory:** copy `docs/agent-memory/*.md` into your own memory folder for this project (Claude Code names it in its instructions: `~/.claude/projects/<path with dashes>/memory/`). `MEMORY.md` is the index. From then on your copy is the live one.
6. **Skills** come with the repo in `.claude/skills/`: `android-dev`, `design-system`, `release`.
7. **The owner's own Claude settings** (short replies, hooks that ask before risky git commands, denied reads) live in their private dotfiles, not here. If this machine has them, good. If not, section 2 and `docs/agent-memory/` say what matters, and you never read `.env` files, keys, or anything named secret or credential.
8. **Android SDK and emulator:** HANDOFF section 4, "Emulator checks". On a server without a screen:

   ```bash
   emulator -avd herdroid -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 2560
   ```
   Keep it running as a background task. Alternative: the emulator in a container, `scripts/start-emu-container.sh`.
9. **Prove the setup:** `scripts/docker-gradle.sh` ends with BUILD SUCCESSFUL. The first run builds the image and fills the cache, so it is slow; after that a full run took 1 to 3 minutes on the laptop (16 threads, 31 GB).

## 4. The release gate, with scripts

```bash
scripts/docker-gradle.sh                      # full build; leaves the unsigned minified APK
scripts/gate/host.sh start                    # throwaway Herdr host in Docker
scripts/gate/install.sh                       # checks, signs with a throwaway key, installs, launches; crash and fatal must be []
scripts/gate/host.sh connect                  # adds the host in the app and checks its key
scripts/gate/host.sh agent tidy approvals.sh  # agents that ask: approvals.sh, question.sh, silent.sh (reports no status), repo.sh (git changes and links)
. scripts/gate/lib.sh                         # in bash: list, tap, hold, tab, shot, home, alerts, shade, press, answers, crash
scripts/gate/host.sh stop                     # when done; also: adb uninstall dev.dickey.herdroid
```

Example: `tab Spaces; list; tap Approve; sleep 6; answers` shows what reached the host. `shot x` writes `build/gate/x.png`: look at it. Things that fooled me:

- The app comes back on the screen where it was left. `tap` says NOT FOUND when you are somewhere else; use `tab` first.
- An alert makes no sound for a prompt that was already on screen. To test alerts, press `home` before the prompt appears.
- Android folds two alerts into one and hides their buttons. Test alert buttons with one waiting agent.
- The scripts are bash. In zsh, `$D cmd` with a command in a variable does not work.
- The app needs some seconds after `home` or a network change. Look again before you call it a bug, and look at the timing before you call it fine.

## 5. Running agents

```bash
git worktree add -b feat/x ../herdroid-x main
hc run --bg --name x --cwd "$(realpath ../herdroid-x)" claude --model opus --permission-mode auto "Read <brief file> and do what it says. It is the full brief."
scripts/wait-agent.sh x        # as a background task: returns when it is done or asks something
hc read x                      # its screen; hc get x for its status; hc keys x ... to answer a prompt; hc kill x when merged
```

- The brief is a file outside the repo. Put `docs/agent-memory/brief-rules.md` at its start, then the goal, numbered points, what is out of scope, and which files another agent is in.
- One build runs at a time for everybody. Three agents that build is the most that helps. Group work that touches the same files.
- Models: haiku for lookups, sonnet for small clear fixes, opus for features and hard bugs, Fable now and then for design and to review risky work, read only.
- **Anything that approves, deletes, sends, opens or runs something gets a second reader (Fable) with a hostile eye before it ships.** It found 10 problems in the approval card and 11 in Changes and links that I had passed.
- Decide your agents' permission prompts yourself after reading the whole command. `hc send` adds an Enter; use `hc keys` for menus.
- Agents do not edit CHANGELOG.md or RELEASE_NOTES.md; they report the lines and you write them. That avoids most merge conflicts.
- Read the diff yourself, look at the new screenshots, then merge with `--no-ff`, run the full build, close the agent, remove the worktree.
- Wait for CI and releases in the background, not in the foreground.

## 6. Known leftovers

- **Approval card:** `$S` is shown unexpanded in "writes"; a long reason on a small screen; commands over 200 screen lines; "Working 41m" can show an old time right after a start.
- **Changes:** the numbers beside the link leave out new files, the list counts them; files ignored by a `.gitignore` that ignores itself are not counted as hidden; a touched Git LFS file can show as changed; edits inside a submodule are not shown; not tried on macOS or with git older than 2.15; no Changes link in the live terminal.
- **Links:** the screen text does not know which lines wrap, so a link that fills its line asks first; termlib drops labelled links over two rows; plain addresses in the live terminal are not underlined.
- **Connections, herdr-core over one channel:** the three channels already share one login, so it would save two handshakes per connect. It needs framed reads and writes, a fallback for older servers, and it is not known whether a framed link takes requests after `events.subscribe`.
- **Not checked on a real phone:** pasting an image in Chat, real speech, retry timing while the phone sleeps.
- **#50:** only the status strip above the reply box is left. The Changes link beside the status covers part of it.
- Two builds at once was never measured. On a bigger machine it may be worth trying.

When 0.30.0 is out, bring section 1 up to date or delete it: an old status is worse than none.
