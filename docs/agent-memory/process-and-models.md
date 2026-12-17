---
name: process-and-models
description: Review my own process regularly, use subagents only where they help, right-sized models, Fable now and then for reviews and design
metadata:
  type: feedback
---

From the owner, 2026-12-17: regularly review and improve my own process; subagents are good as long as they help and do not hinder; right-sized models; call in Fable on occasion for reviews or design.

**Why:** that night five agents shared one build slot and waited 5 to 10 minutes each, so more agents made it slower.
**How to apply:**
- After each release, look back briefly: what waited, what was redone, what to change. Put lasting changes in the repo docs or here.
- At most 3 agents that need builds at once while one build can run. Group changes to the same files in one agent.
- haiku for lookups and mechanical edits, sonnet for small well-described fixes and checks, opus for hard features and bugs, Fable for design and for reviewing risky work (read only, no builds).
- Tiny edits such as merge fixes, changelog lines and docs I do myself.
- Agents never hold the build lock themselves or run timing loops: one such script blocked all builds for 30 minutes. End an agent once its useful part is merged.
- A second reader found real safety holes I had passed, twice. Always get one for anything that approves, deletes, sends, opens or runs something.
