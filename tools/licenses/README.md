# Canonical license texts

These files contain the canonical license texts referenced by the in-app open-source
license screen generated from the real client dependency graph (`generateOssLicenses`);
`ofl-1.1.txt` combines the three Noto copyright headers with the single OFL 1.1 body:

- `apache-2.0.txt`: https://www.apache.org/licenses/LICENSE-2.0.txt
- `mit.txt`: SPDX license-list-data `text/MIT.txt`
- `bsd-3-clause.txt`: SPDX license-list-data `text/BSD-3-Clause.txt`
- `android-sdk-license.txt`: extracted from https://developer.android.com/studio/terms.html
- `unicode-3.0.txt`: Unicode License V3 for Unicode 18.0 `emoji-test.txt` and CLDR English annotations embedded in `EmojiCatalog` (see https://www.unicode.org/license.txt)
- `ofl-1.1.txt`: SIL Open Font License 1.1 with copyright notices combined from
  `ofl/notosansthai/OFL.txt`, `ofl/notosansbengali/OFL.txt`, and
  `ofl/notosansdevanagari/OFL.txt` in https://github.com/google/fonts (bundled Noto Sans
  Thai/Bengali/Devanagari desktop fallback fonts). The TTF files were copied unmodified from
  Arch package `noto-fonts 1:2026.12.01-1` (Regular/Medium/Bold).

The generator resolves the real desktop + Android client runtime graphs during configuration,
tags platform-specific entries (`desktopOnly` / `androidOnly`) so each Settings license list only
shows artifacts relevant to its app, writes the deterministic source through a cacheable Gradle
task (up-to-date when dependencies and texts are unchanged), maps each POM's license metadata to
one of these texts, and fails the build for an unknown license instead of inventing an entry.

JNA (`net.java.dev.jna:jna` and `net.java.dev.jna:jna-platform`) declares dual
licenses `LGPL-2.1-or-later` and `Apache-2.0` in its POM; the generator deterministically
elects **Apache-2.0** for those coordinates and maps both components to
`apache-2.0` rather than adding an LGPL text.

`mit.txt` and `bsd-3-clause.txt` are the canonical SPDX license templates (with the
placeholder copyright line) because many published POMs/jars do not ship a per-artifact
copyright notice. The in-app license list supplies attribution for every component
(display name, Maven coordinates, version, and project URL from its POM) and displays
the full canonical license text alongside it.

Fork/upstream attribution that is only documented in an upstream README (not in its POM)
is recorded explicitly in `NOTICE`; currently this covers `multiplatform-markdown-renderer`
(Mike Penz, Apache-2.0) and its MIT-licensed `MarkdownComposer` portions (Erik Hellman,
`tools/licenses/mit.txt`).
