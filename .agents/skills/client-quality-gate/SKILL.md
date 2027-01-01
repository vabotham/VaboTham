---
name: client-quality-gate
description: Run VaboTham's local verification and fresh-artifact checks after code, resource, build, test, or script changes. Use before committing or pushing code changes and after review fixes.
---

# Client Quality Gate

Read `.llm/DEV.md` `DEV-Q1`, `DEV-Q7`, and only the `DEV-*` rules relevant to the touched modules.

1. Classify the change:
   - **Docs-only** (`.llm/**`, `*.md`, `**/AGENTS.md`, `.agents/skills/**`, `assets/brand/**` with no code/resource changes): run `python3 tools/dev/check_agent_docs.py` (when agent docs/skills changed) and `git diff --check`; skip Gradle and artifact builds.
   - **Code/resource/build/script change:** run affected checks locally before push.
2. Run the relevant Gradle matrix from `DEV-Q1`; for cross-cutting/shared/client changes use the full matrix:
   ```bash
   ./gradlew :core:jvmTest :shared:desktopTest :server:test :app:desktopApp:test :app:androidApp:testDebugUnitTest :app:androidApp:lintDebug :app:androidApp:assembleDebug :app:desktopApp:createDistributable :app:webApp:compileKotlinWasmJs :server:installDist --no-daemon --console=plain
   ```
3. If strings/plurals changed, also run `python3 tools/parity/i18n_parity.py`. If site/privacy copy changed, run `python3 tools/dev/check_site.py`. Run `python3 tools/dev/check_release_workflow.py` when CI/release workflows change. If `app/webApp/` bundle/runtime changed, also run `./tools/dev/build-webapp.sh` + `python3 tools/dev/check_webapp.py --require-br` (`DEV-Q9`).
4. If Android release/ProGuard/build config changed, run `:app:androidApp:assembleRelease` with production-shaped config and smoke-test the minified APK. Never upload to Play while a prior review is active.
5. For code PRs/handoffs, rebuild fresh testable artifacts with `tools/dev/build-client-artifacts.sh` per `DEV-Q7` and report exact fresh paths; verify OSS license registry/font packaging and zero repo secrets. Windows desktop changes (`app/desktopApp`, `shared/src/desktopMain`, packaging, CI/release) are additionally verified by the `Windows Desktop Build & Tests` `windows-2025` CI job and `Windows Desktop Release (MSI/EXE)`; Linux hosts cannot build MSI/EXE locally. Never publish Windows installers without minisign-signed `SHA256SUMS.txt` and provenance attestations, and state only current Authenticode status in public copy.
6. Run `git diff --check` and report exact commands/results. Only claim checks you actually ran.

References: `.llm/DEV.md` (`DEV-Q1`, `DEV-Q7`, `DEV-K18`), `tools/dev/build-client-artifacts.sh`.
