---
name: herdr-subagents
description: Standing rule: all actual Herdroid work is done by agents started through Herdr (hc), not inline or with the built-in Agent tool
metadata:
  type: feedback
---

Standing rule: do all actual work with Herdr subagents. The main session plans, writes briefs, reviews, merges and reports.

**Why:** the owner asked for it twice and made it a standing rule on 2026-12-16. They can watch those agents in Herdr.
**How to apply:** one git worktree and one brief file per job, started with `hc run --bg`; see docs/TAKEOVER.md section 5. Do not use the built-in Agent tool for this. App testing is separate: only throwaway Herdr containers, never the herdr-core of this machine.
