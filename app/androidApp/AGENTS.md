# Android App Rules (`app/androidApp/`)

- Read relevant `.llm/FEATURE.md` and `.llm/DEV.md` rules (`DEV-C1`, `DEV-K16`, `DEV-K18`, `DEV-Q3`, `DEV-Q4`, `DEV-Q6`); consult Clerk plugin/MCP and Context7 (`/websites/developer_android_develop_ui_compose`).
- Android platform invariants: `applicationId com.vabotham.app`, R8 minification + resource shrinking for `release`, desktop TTF fallback fonts excluded, and `allowBackup=false` (`DEV-K18`).
- Android signing env/props (`VABOTHAM_ANDROID_*` per `.llm/ARCH.md` §7) must fail loudly when missing/incomplete (`DEV-C1`); `.keystore` and `keystore.properties` are also forbidden per root `AGENTS.md` no-secret rules and `DEV-S6`.
- Verify with `./gradlew :app:androidApp:testDebugUnitTest :app:androidApp:lintDebug :app:androidApp:assembleDebug --no-daemon` (add `:app:androidApp:assembleRelease` for release/ProGuard changes).
