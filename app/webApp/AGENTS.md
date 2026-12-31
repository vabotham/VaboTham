# Kotlin/Wasm Web App Rules (`app/webApp/`)

- Follow `.llm/DEV.md` `DEV-Q9`/`DEV-C1` and root `AGENTS.md` for wasm common-source boundaries, font/CSP rules, Clerk token handling, and bundle contents.
- Build and verify with `./tools/dev/build-webapp.sh` and `python3 tools/dev/check_webapp.py --require-br` (`DEV-Q9`).
