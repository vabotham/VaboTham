---
name: i18n-copy-parity
description: Update VaboTham user-facing copy across all nine locales and run parity, glossary, and legal-site checks. Use when adding or changing strings, plurals, locale metadata, or privacy/legal wording.
---

# i18n & Copy Parity

1. Find the canonical base key in `shared/src/commonMain/composeResources/values/strings.xml` (or `plurals.xml`).
2. Update every translated resource under `values-es`, `values-zh-rCN`, `values-hi`, `values-fr`, `values-pt-rBR`, `values-th`, `values-bn`, and `values-ja`; never hardcode strings or concatenate fragments.
3. Follow `.llm/DEV.md` `DEV-Q6`: natural local-first wording, native names, glossary consistency, and unchanged Western digits for timers/counters. Keep keys and printf/plural signatures identical.
4. Run `python3 tools/parity/i18n_parity.py` until it passes. Check `SupportedLocales` and Android `locales_config.xml` only when adding/removing locales.
5. If privacy/storage/provider/behavior disclosures changed, update the relevant `web/site/` legal pages and `tools/dev/check_site.py` in the same PR (`DEV-Q8`), then run `python3 tools/dev/check_site.py`.
6. If code or resources changed, run `client-quality-gate`; no Gradle matrix is required only when the diff is strictly docs/markdown.

References: `.llm/DEV.md` (`DEV-Q6`, `DEV-Q8`), `.llm/FEATURE.md` copy standards, `tools/parity/i18n_parity.py`, `tools/dev/check_site.py`.
