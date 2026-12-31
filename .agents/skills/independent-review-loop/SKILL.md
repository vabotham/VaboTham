---
name: independent-review-loop
description: Run VaboTham's mandatory implement, independent read-only review, fix, and re-review loop. Use for every PR-sized code or instruction item before closing it or pushing.
---

# Independent Review Loop

Use this skill for `DEV-Q5`. Work on **one checklist item at a time**.

1. Implement the smallest complete change for the current item, preserving unrelated work.
2. Run focused validation for the item (use `client-quality-gate` for code changes, `i18n-copy-parity` for copy, `db-contract-parity` for schema/API).
3. Launch an independent read-only reviewer subagent. Do not let the reviewer edit, commit, or push.
4. Give the reviewer: the task requirement, relevant `.llm` docs/rule IDs, the base/head diff, exact test evidence, and explicit criteria (existing-code reuse, avoidable duplication, justified abstraction, dead code/unused deps, boilerplate vs clarity, stack idioms, official-reference use).
5. Require findings by severity with file/line references and concrete fixes. Separately note invalid findings and why.
6. Fix every valid finding. Re-run affected checks after each fix.
7. Send the updated diff back to the reviewer; repeat until clean or only explicitly accepted non-blocking notes remain.
8. Only then close the item and move to the next one. Record any intentionally deferred minors in the PR description.

References (read only as needed): `.llm/DEV.md` (`DEV-Q5`; also `DEV-Q1`/`DEV-Q7` for validation/artifact evidence), `.llm/AGENTS.md`.
