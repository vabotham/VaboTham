# VaboTham — Brand Assets

| Field | Value |
| --- | --- |
| Status | • Finalized **Concept 1** (`Folded Ribbon V-Check`) vector masters & PNG exports<br>• Wired live across Android, Windows & Linux Desktop, Web, and Clerk (see [`.llm/FEATURE.md`](../../.llm/FEATURE.md) §2) |
| Source of Truth | • SVGs in this directory are canonical; regenerate via `generate_brand_assets.py` |
| Feature/Design Doc | • [`.llm/FEATURE.md`](../../.llm/FEATURE.md) §2 |

## 1. Asset Inventory

| File | Format / Size | Background | Intended Usage |
| --- | --- | --- | --- |
| [`vabotham_icon_rounded.svg`](vabotham_icon_rounded.svg) | • SVG (`512×512` viewBox) | • Rounded squircle (`rx="112"`) Indigo gradient | • Master rounded app icon (Linux `.desktop` / Wayland, docs, web embeds) |
| [`vabotham_icon_fullbleed.svg`](vabotham_icon_fullbleed.svg) | • SVG (`512×512` viewBox) | • Full-bleed square (`rx="0"`) Indigo gradient | • Master square icon for store masks, favicons, and future `.ico`/`.icns` exports |
| [`vabotham_mark_white.svg`](vabotham_mark_white.svg) | • SVG (`512×512` viewBox) | • Transparent | • Foreground mark for Android adaptive icon (scale into `66dp` safe zone) and Compose brand mark |
| [`vabotham_logo_512.png`](vabotham_logo_512.png) | • PNG (`512×512` RGBA) | • Rounded squircle, transparent corners | • Clerk Dashboard **Logo**, marketing headers, GitHub/README badges |
| [`vabotham_favicon_64.png`](vabotham_favicon_64.png) | • PNG (`64×64` RGBA) | • Rounded squircle, transparent corners | • Clerk Dashboard **Favicon**, web `<link rel="icon">` |
| [`../../app/desktopApp/src/main/resources/vabotham.ico`](../../app/desktopApp/src/main/resources/vabotham.ico) | • ICO (multi-size `16, 24, 32, 48, 64, 128, 256`) | • Rounded squircle, transparent corners | • Windows MSI/EXE installer and launcher icon (generated from the rounded PNG master) |
| [`vabotham_playstore_1024.png`](vabotham_playstore_1024.png) | • PNG (`1024×1024` RGB) | • Full-bleed opaque Indigo gradient (no alpha) | • High-res App Store–style master icon |
| [`vabotham-play-icon-512.png`](vabotham-play-icon-512.png) | • PNG (`512×512` RGB) | • Full-bleed opaque Indigo gradient (no alpha) | • Google Play Console **App icon** |
| [`vabotham-feature-graphic-1024x500.png`](vabotham-feature-graphic-1024x500.png) | • PNG (`1024×500` RGB) | • Dark hero canvas (`#0B0D12`) | • Google Play Console **Feature graphic** |
| [`vabotham-social-preview-1280x640.png`](vabotham-social-preview-1280x640.png) | • PNG (`1280×640` RGB) | • Dark hero canvas (`#0B0D12`) | • GitHub repository **Social preview** and `vabotham.com` **Open Graph / Twitter card** image (copy mirrored in `web/site/assets/brand/`) |
| [`vabotham-phone-1-boards-1080x1920.png`](vabotham-phone-1-boards-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #1** (Kanban Boards & Checklists) |
| [`vabotham-phone-2-agenda-1080x1920.png`](vabotham-phone-2-agenda-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #2** (Unified Agenda & Reminders) |
| [`vabotham-phone-3-task-editor-1080x1920.png`](vabotham-phone-3-task-editor-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #3** (Rich Notes & Checklists, Light mode) |
| [`vabotham-phone-4-focus-session-1080x1920.png`](vabotham-phone-4-focus-session-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #4** (Focus Timer, Light mode) |
| [`vabotham-phone-5-insights-1080x1920.png`](vabotham-phone-5-insights-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #5** (Focus Insights & Breakdown) |
| [`vabotham-phone-6-history-1080x1920.png`](vabotham-phone-6-history-1080x1920.png) | • PNG (`1080×1920` RGB, `9:16`) | • Dark hero canvas frame (`#0B0D12`) | • Google Play Console **Phone screenshot #6** (Complete Focus History) |
| [`generate_brand_assets.py`](generate_brand_assets.py) | • Python 3 script | — | • Reproducibly regenerates all 3 SVGs (and the 3 icon PNG exports above with `--render-png` using `rsvg-convert`) |

## 2. Brand Identity & Tokens

| Token / Attribute | Value |
| --- | --- |
| Name | • **`VaboTham`** (*Bengali* ভাবো *think* + *Thai* ทำ *do*) |
| Tagline | • `Boards · Reminders · Focus` |
| Subtitle | • `Simple boards, repeating reminders, and focus timer` |
| Domain | • `https://vabotham.com` (API: `https://api.vabotham.com`) |
| Support Email | • `support@vabotham.com` |
| Icon Gradient (135°) | • `#6366F1` (top-left) → `#4F46E5` (bottom-right) |
| Mark Foreground | • Primary ribbon arms: `#FFFFFF`<br>• Fold shadow seam: `#C7D2FE` |
| Complementary Palette | • Success / Done: `#10B981`<br>• Dark hero base: `#0B0D12` |
| Wordmark Styling | • Title case `VaboTham`, weight `700`, tracking `-0.01em` |

## 3. Clerk Dashboard Manual Branding Checklist

| Setting | Value |
| --- | --- |
| Application Name | • `VaboTham` |
| Home URL | • `https://vabotham.com` |
| Brand / Accent Color | • `#6366F1` |
| Support Email | • `support@vabotham.com` |
| Logo | • Upload [`vabotham_logo_512.png`](vabotham_logo_512.png) |
| Favicon | • Upload [`vabotham_favicon_64.png`](vabotham_favicon_64.png) |

## 4. Regenerating Assets

- SVGs only (no external deps):
  - `python3 assets/brand/generate_brand_assets.py`
- SVGs + PNG exports (requires `rsvg-convert`, optional `Pillow` for Play Store RGB flattening):
  - `python3 assets/brand/generate_brand_assets.py --render-png`
- Windows `.ico` regeneration (from `vabotham_logo_512.png` with Pillow): generate 16–256px multi-size ICO at `app/desktopApp/src/main/resources/vabotham.ico`.

## 5. Code Integration

- Live icons, Compose `KntBrandMark`, Windows ICO + Windows/Linux desktop tray icons, package ID (`com.vabotham.app`), URI scheme (`vabotham://`), env vars (`VABOTHAM_*`), and desktop XDG/entry/Windows MSI/EXE packaging paths are wired to **VaboTham** Concept 1 (`Folded Ribbon V-Check`).
