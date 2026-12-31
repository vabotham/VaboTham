## Summary

<!-- Briefly describe what this PR changes and why. -->

## Linked Issue

<!-- e.g. Closes #123 -->

## Screenshots / Screen Recordings (for UI changes)

<!-- Attach before/after screenshots or recordings for Desktop, Android, Web App, or website UI changes. -->

## Checks Run

- [ ] `git diff --check`
- [ ] **Docs-only PR:** `python3 tools/dev/check_agent_docs.py` (when `.llm/`, `AGENTS.md`, bridges, or skills changed)
- [ ] **Code / Resource / Build PR (`DEV-Q1`):** relevant Gradle tests, lint, and builds ran locally and passed
- [ ] **User-facing strings changed (`DEV-Q6`):** updated English + all 8 locales and ran `python3 tools/parity/i18n_parity.py`
- [ ] **Website or legal/privacy disclosure changed (`DEV-Q8`):** updated `web/site/` and ran `python3 tools/dev/check_site.py`

## Confirmation

- [ ] For new features or non-trivial changes, scope was discussed in an Issue or Discussions first
- [ ] No secrets, credentials, `.env` files, or hardcoded fallback endpoints (`DEV-S6` / `DEV-C1`)
- [ ] Docs (`.llm/FEATURE.md`, `.llm/ARCH.md`, `.llm/DEV.md`) synced if behavior, API/schema, or rules changed
- [ ] By submitting this PR, I agree that my contributions are licensed under **AGPL-3.0-or-later** ([`LICENSE`](LICENSE)) with the Android permission in [`NOTICE`](NOTICE)
