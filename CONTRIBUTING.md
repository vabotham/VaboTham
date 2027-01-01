# Contributing to VaboTham

Thank you for your interest in contributing! Please read the guidelines below before opening a pull request.

## Quick Start

1. Read [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md) and work from a feature branch (never push directly to `main`).
2. Make the smallest focused change that solves the issue, then run the relevant checks from [Local Verification Before Pushing](#local-verification-before-pushing).
3. Open a pull request using the template. For larger features, UI redesigns, or API/schema changes, start a thread in [GitHub Discussions (Ideas)](https://github.com/vabotham/VaboTham/discussions/categories/ideas) or open an issue first.
4. For questions, setup help, or self-hosting guidance, use [GitHub Discussions](https://github.com/vabotham/VaboTham/discussions).

## Repository Map & Agent Docs

- **New to the codebase?** Start with [`README.md`](README.md), then read the relevant sections of [`.llm/ARCH.md`](.llm/ARCH.md) and [`.llm/FEATURE.md`](.llm/FEATURE.md).
- **Detailed engineering rules:** See [`.llm/DEV.md`](.llm/DEV.md); use [`.llm/AGENTS.md`](.llm/AGENTS.md) as the section map and boundary reference.
- **Using an AI coding agent?** Follow the root [`AGENTS.md`](AGENTS.md) always-on contract and matching skill in [`.agents/skills/`](.agents/skills/). Nested `AGENTS.md` files also apply inside `server/`, `app/androidApp/`, `web/`, and `app/webApp/`.

## Scope & Review Policy

VaboTham aims to stay focused, clear, and maintainable across Web, Android, and Windows & Linux Desktop. Opening an issue or pull request does not guarantee implementation or acceptance:

- **Discuss larger changes first:** Before working on a new feature, UI redesign, or API/schema change, open an issue or start a thread in [GitHub Discussions (Ideas)](https://github.com/vabotham/VaboTham/discussions/categories/ideas) to confirm it fits VaboTham's scope and design direction.
- **Small fixes welcome directly:** Clear bug fixes, documentation updates, and translation fixes can go straight to a PR.
- **Product & quality bar:** Pull requests must preserve existing UX contracts ([`.llm/FEATURE.md`](.llm/FEATURE.md)), 9-locale parity, and verification gates (`DEV-Q1`). Changes that fall outside the project's scope or add excessive maintenance overhead may be closed without merging.
- **Review cadence:** Issues and PRs are reviewed as maintainer capacity allows; thank you for your patience.

## Key Rules

- **No secrets in git:** Never commit `.env` files, keystores, API keys, webhook URLs, or personal PII.
- **No hardcoded fallback endpoints:** Missing Clerk or server configuration must fail loudly (`DEV-C1`).
- **Official Material Symbols Rounded only:** New icons must use Material Symbols Rounded vector drawables via `KntIcons` rather than adding `material-icons-extended` (`DEV-ICON1`).
- **Localization parity:** Any UI copy change must update English and all 8 translated locales (`es`, `zh-rCN`, `hi`, `fr`, `pt-rBR`, `th`, `bn`, `ja`) in `shared/src/commonMain/composeResources/` and pass `python3 tools/parity/i18n_parity.py`.
- **Agent docs & skills:** `.llm/` reference docs use headings, tables, diagrams, or bullets only (zero prose paragraphs, `DEV-DOC1`); root `AGENTS.md` holds always-on rules and triggers; repeatable procedures live in `.agents/skills/<id>/SKILL.md` (`DEV-DOC2`).

## Local Verification Before Pushing

Run the checks relevant to your change locally before pushing:

```bash
git diff --check
python3 tools/parity/i18n_parity.py
python3 tools/dev/check_site.py
python3 tools/dev/check_release_workflow.py
./gradlew :core:jvmTest :shared:desktopTest :server:test --no-daemon --console=plain
./gradlew :app:androidApp:testDebugUnitTest :app:androidApp:lintDebug --no-daemon --console=plain
```

Windows desktop changes are additionally verified by the `Windows Desktop Build & Tests` CI job on `windows-2025` (MSI/EXE build and packaged license/notice assertions); Linux hosts can run all cross-platform tests locally but cannot build Windows installers. Release integrity requires minisign-signed `SHA256SUMS.txt` and GitHub build provenance attestations; never publish Windows installers without them. Windows installers are not yet Authenticode-signed, and public docs should state only current shipped status.

## License

By contributing to VaboTham, you agree that your contributions will be licensed under the **GNU Affero General Public License v3.0 or later** ([`LICENSE`](LICENSE)) with the Android linking permission described in [`NOTICE`](NOTICE).
