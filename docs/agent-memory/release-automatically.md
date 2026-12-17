---
name: release-automatically
description: Standing permission to push main and tag a release for each sensible batch, without asking
metadata:
  type: feedback
---

Ship a release for each sensible batch of finished work without asking first. Pushing `main` and the new tag is covered. From the owner, 2026-12-16; it replaces an earlier "ask me before pushing or tagging", and the "unless asked" lines in AGENTS.md, HANDOFF and the skills.

**Why:** they want regular updates on their phone.
**How to apply:** batch = a few merged, reviewed changes a user would notice, or one important fix. Never skip the release gate (minified build launched on the emulator), the green CI run on `main`, or the personal-data scan. Keep release notes brief. Say what shipped. Force pushes and moving tags are still not allowed. See [[close-shipped-issues]].
