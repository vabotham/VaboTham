# VaboTham Website (`vabotham.com`)

Static, zero-Wasm public product site and legal pages for **VaboTham**.

## Preview locally

```bash
python3 -m http.server 8788 --directory web/site
# open http://127.0.0.1:8788/
```

Run the static site integrity check:

```bash
python3 tools/dev/check_site.py
```

## Structure

| Path | Purpose |
| --- | --- |
| `web/site/index.html` | Single public product homepage: shared sticky header (`Features` dropdown (section anchors including `FAQ`), `Download`, theme toggle, `Open Web App`) and shared compact footer (`Download`, `Privacy Policy`, `Terms of Service`, `Delete Account`, GitHub icon link, support email), `VaboTham — Boards · Reminders · Focus` hero, theme-aware light/dark showcase sections (Agenda, Focus, Insights, Task Editor, Everywhere Sync, New board), 3-card theme-aware mobile details gallery, 6 feature tiles, small-details cards (filter/colored tags, drag/reorder, focus history), category comparison, open-source/self-hosting card, FAQ, and closing CTA |
| `web/site/download/index.html` | Public Download page (`/download`): compact platform cards with real brand icons and direct stable-name GitHub download links for Windows MSI/EXE, Linux `.deb`/`.rpm`/Arch/portable packages, Google Play testing opt-in, and the signed Android APK; all main download/help/verification links open in a new tab/window; checksum/minisign links and GitHub install/verification guide |
| `web/site/vabotham-minisign.pub` | Minisign Ed25519 public key mirror (must match `tools/release/vabotham-minisign.pub` byte-for-byte) |
| `web/site/privacy/index.html` | Privacy Policy (`/privacy`) |
| `web/site/terms/index.html` | Terms of Service (`/terms`) |
| `web/site/delete-account/index.html` | Public account deletion instructions (`/delete-account`) |
| `web/site/assets/css/site.css` | Design tokens (Light/Dark), layout, responsive rules, reduced-motion support |
| `web/site/assets/js/theme-init.js` | Pre-paint theme preference (no inline scripts; CSP safe) |
| `web/site/assets/js/site.js` | Theme toggle |
| `web/site/assets/brand/` | Copied Concept 1 brand assets plus self-hosted OS/brand icons under `assets/brand/os/` (Simple Icons, CC0-1.0) for standalone deployment |
| `web/site/_headers` | Primary security headers + caching source of truth |
| `web/site/sitemap.xml`, `robots.txt`, `site.webmanifest` | SEO, crawler, and install metadata |

## Deploy (`web/Dockerfile` + `web/Caddyfile`)

For container deployment, [web/Dockerfile](Dockerfile) and [web/Caddyfile](Caddyfile) serve both `web/site/` and `/app/`:

1. Build and run a container service from **Dockerfile Path** = `web/Dockerfile` with **Healthcheck Path** = `/healthz`.
2. Pass build-time variables (`DEV-C1`): `VABOTHAM_CLERK_PUBLISHABLE_KEY`, `VABOTHAM_API_BASE_URL`, `VABOTHAM_ACCOUNT_PORTAL_URL`, and `VABOTHAM_REQUIRE_PROD=true` for production (`pk_live_` + HTTPS enforced).
3. Attach your custom domain and ensure the API server's `ALLOWED_ORIGINS` includes that origin.
4. Verify `/download`, `/vabotham-minisign.pub`, `/privacy`, `/terms`, and `/delete-account` return `200` with strict CSP/security headers, `/healthz` returns `200 ok`, `/_headers`, `/_redirects`, `/app/_headers`, and `/app/_redirects` return `404`, `/app` redirects `308` to `/app/`, and `/app/` serves content-hashed `/app/*.wasm` as `immutable` and unhashed `.js`/CSS/HTML as `no-cache`.

The marketing site loads **zero Wasm and zero third-party scripts/fonts**.

## Self-hosting Clerk notes

- Configure Home URL, allowed origin, and redirect URL (`/app/`) in Clerk for your domain.
- Ensure your web origin is included in the API server's `ALLOWED_ORIGINS` env var.

## Web App (`vabotham.com/app/`)

The Kotlin/Wasm Compose Web app lives in `app/webApp/` and builds a static SPA bundle:

```bash
./tools/dev/build-webapp.sh
# deployable output: app/webApp/build/webapp/
```

The bundle includes an inline HTML/CSS splash, signed-out public site header/footer shell (header/footer hidden while signed in; reuses `/assets/css/site.css` from the same origin; `/app/` header shows brand + `Home` and `Download` nav links + theme toggle, no `Features` dropdown/`Open Web App` CTA), in-tab offline read-only shared workspace UI, `web-runtime.js` browser bridge (Clerk JS auth from `clerk.vabotham.com`, streaming fetch SSE, notifications, file picker, crash/visibility hooks, public chrome/theme bridge), automatic Compose Multiplatform `1.13.0` on-demand font/emoji fallback (`fonts.gstatic.com`, allowed in `/app/` CSP only), Brotli `.br` siblings (Wasm + JS + HTML + CSS), `_redirects` SPA fallback, and excludes source maps. Run local builds with the required `VABOTHAM_*` environment variables above; `tools/dev/check_webapp.py app/webApp/build/webapp --require-br` verifies the output.

Browser notifications are opt-in (permission is requested only from Settings → Send test notification) and only fire while the tab is open. No reminder or focus alarms run after the tab/browser is closed; in-app banners/toasts remain the fallback. Focus countdown appears in the document title (`MM:SS · VaboTham`).
