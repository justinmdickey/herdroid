# Working rules for every agent brief

Not a memory: copy this to the start of a brief, or point the agent at it.

Read AGENTS.md, docs/HANDOFF.md sections 2, 3, 4, 7 and 10, .claude/skills/android-dev/SKILL.md, and for UI .claude/skills/design-system/SKILL.md. Check the claims in this brief against the code before you build on them.

- Build with scripts/docker-gradle.sh quick (or quick '*SomeTest') while iterating, and with no arguments once at the end. One build runs at a time for all agents: never take or hold the build lock yourself, and run no timing loops. Do not edit files while your build runs.
- Re-record screenshots you changed on purpose, look at them, commit them.
- Write files with your Write and Edit tools, not Bash heredocs. No rm with wildcards. Both stop at the owner's safety prompt.
- The emulator is not yours unless told. List what needs an emulator check.
- Never connect to a real machine or to the herdr-core on this machine. Do not start agents. Do not push, tag, or touch GitHub issues. No new dependencies or permissions.
- Small commits, Conventional Commits, subject 50 characters at most; the git identity is set. Public repo: no personal data anywhere. Never loosen an existing test. Tests with every change.
- Do not edit CHANGELOG.md or RELEASE_NOTES.md: put the lines in your report.
- If main moves, merge it before your final full run.
- Finish with a report of at most 30 lines: what changed, test command and last line, screenshot paths, what is not verified, changelog lines.
