# Static Website & Edge Rules (`web/`)

- Load skill `i18n-copy-parity` and follow `.llm/DEV.md` `DEV-Q8`/`DEV-Q9` before editing `web/site/`, `web/Caddyfile`, or `web/Dockerfile`; apply root `AGENTS.md` always-on rules.
- Web-specific gates: plain customer copy, legal-page hygiene, header/CSP parity, and zero-Wasm/no-third-party assets follow `DEV-Q8`/`DEV-Q9`; shared header/footer structure follows `.llm/FEATURE.md` (`FEAT-WEB-01`/`FEAT-WEB-02`) and `.llm/ARCH.md` §7; run `python3 tools/dev/check_site.py` as required by `DEV-Q1`/`DEV-Q8`.
