---
name: approve-subagent-prompts
description: The main session decides permission prompts of its own Herdr subagents; do not ask the owner each time
metadata:
  type: feedback
---

Decide the permission prompts of the subagents I started myself. From the owner, 2026-12-17.

**Why:** they do not want to babysit, and most prompts were false alarms from a git safety hook that also reacts to sample text in tests.
**How to apply:** read the whole command first. Yes when it is within the agent's brief and stays in its own worktree, scratch folder or throwaway containers. No, and redirect the agent, when it is not. Still ask the owner about losing work that cannot be recovered, real machines, secrets or signing. See [[herdr-subagents]].
