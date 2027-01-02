# Backend Security Hardening Checklist

## Automated checks

- `tools/security/osv_scan.py` queries OSV (batch API with bounded retries/backoff) for the
  resolved Maven dependency graph dumped by `./gradlew dumpResolvedDependencies`
  (`build/resolved-dependencies.txt`: BOM-managed versions, transitives, and Gradle plugin
  artifacts). When `--resolved-deps` is supplied the dump must exist, be non-empty, and is scanned
  exclusively; when the flag is omitted and no dump exists it falls back to pinned catalog entries
  in `gradle/libs.versions.toml`. CI job `security-scan` runs the resolved-graph scan and fails on
  any known vulnerability finding.
- `build.gradle.kts` `buildscript` security overrides force patched releases of build-plugin
  transitive dependencies (Guava, Commons Lang, jose4j, Bouncy Castle, JDOM) so the resolved
  graph is clean of critical/high OSV advisories.
- Server test suites cover:
  - **Auth/JWT/JWKS:** valid/invalid/expired/nbf/iss/aud/azp/malformed/opaque/alg-none/oversized/
    unknown-kid/rotation/timeout; RS256 only; JWKS single-flight/backoff/cooldown.
  - **Edge protection:** CORS allowlist/preflight, security/cache headers, global + import body
    caps (including chunked receive), strict JSON content-type/malformed body envelopes,
    trusted-proxy right-most XFF hop spoof resistance, rate-limit buckets + Retry-After.
  - **Tenant isolation / SQL:** all route queries are parameterized (JDBC `$n` binding outside
    literals/comments); cross-user access returns 404; SQLi/XSS-style input is stored verbatim as
    data (`sqlInjectionAndXssPayloadsAreStoredAsData`).
  - **No internals in responses:** 404/400/409/413/415/429/500 use the JSON error envelope; 500
    hides SQL/paths/stack traces.
  - **Log redaction:** structured JSON logs never include JWTs, Authorization headers, DB URLs,
    or DB passwords; `LogRedactor` scrubs message/MDC/exception/stacktrace fields as
    defense-in-depth (unit-tested); config/URL parse errors are secret-free (unit-tested); auth
    logs only key counts/error categories.
  - **Markdown XSS:** shared `MarkdownPreview` uses the maintained Compose Multiplatform renderer
    (`multiplatform-markdown-renderer`) with a strict custom annotator/components: raw HTML stays
    literal, images are inert with no remote/Coil loading, and only validated `http(s)` links are
    styled/clickable (unsafe schemes, email autolinks, and unsafe reference definitions render plain
    text); core URL/link/toggle/list helpers are covered by `MarkdownCoreParityTest`.

## Runtime posture

- Only `GET /health` and `HEAD /health` are public; `OPTIONS` preflight is handled before auth;
  `GET /metrics` returns `404` when `METRICS_TOKEN` is unset and requires a dedicated
  constant-time Bearer `METRICS_TOKEN` (with per-IP unauth rate limiting; Clerk JWTs rejected)
  when set; all API and `/events` routes require verified Clerk RS256 bearer tokens.
- No debug/actuator endpoints are exposed.
- `TRUST_PROXY_HOPS` defaults to `0`; set `1` behind one reverse proxy (and `2` behind CDN + reverse proxy) so client IP
  is taken from the right-most trusted `X-Forwarded-For` hop only. Out-of-range/invalid values fail
  startup instead of clamping.
- Non-local `DATABASE_URL` hosts must set `sslmode=require`/`verify-ca`/`verify-full`; loopback
  local development URLs may omit TLS.
- JWT validation failures return the same generic `invalid bearer token` 401 response; detailed
  verification reasons are only logged internally. JWKS downloads are capped at 256 KiB while
  streaming, cancelling oversized responses immediately.
- `ALLOWED_ORIGINS` defaults to `https://vabotham.com` only; localhost dev origins must be set
  explicitly.
- `CLERK_AUDIENCE`/`CLERK_AZP` stay optional (set only if sharing a Clerk instance across apps,
  since Desktop OAuth PKCE tokens emit `client_id` without `aud`/`azp`).
- Secrets are read from host environment variables or gitignored local `.env`; `.env.example`
  files contain placeholders only. `.dockerignore` excludes all `.env`/`.env.*` files from the
  Docker build context. CI uses the short-lived read-only `GITHUB_TOKEN` (`permissions:
  contents: read`); no long-lived PATs or deployment secrets are stored in the repository.
- TLS is terminated at the edge proxy (`Caddy` or upstream HTTPS terminator); keep `TRUST_PROXY_HOPS`
  matched to your proxy count so rate limiting uses the right-most trusted `X-Forwarded-For` hop
  and never the spoofable left-most value.
- Without `REDIS_URL`, rate limits and `EventHub` SSE stay in-memory (single-replica mode); setting
  `REDIS_URL` + `REDIS_IP_HMAC_SECRET` enables shared Redis/Valkey state for multi-node deployments.

## Client credential handling status

- Android (`app/androidApp`) uses Clerk Android SDK `AuthView`/`UserButton` with
  `AndroidClerkAuth` bridging Clerk's session token cache to the shared Ktor client; only the
  public `CLERK_PUBLISHABLE_KEY` is shipped via `BuildConfig` (no client secrets).
- Desktop (`app/desktopApp`, Windows and Linux) uses Clerk OAuth PKCE in the system browser with
  CSRF state validation and stores `access_token`/`refresh_token` in the OS keyring: Windows
  Credential Manager via a custom JNA `advapi32` binding (`vabotham:*` targets, ≤2560-byte UTF-8
  blobs) or Linux `secret-tool` under schema `com.vabotham.auth` (never plaintext prefs/files);
  UI prefs live in `%APPDATA%\VaboTham` on Windows or XDG config on Linux. Secret-store reads
  distinguish `Missing` from `Unavailable`; unavailable storage surfaces `AuthKeyringUnavailable` (Windows) or
  `AuthKeyringUnavailableLinux` with package hints (Linux) and never clears stored tokens.
- Shared `MarkdownPreview`/`MarkdownDescription` render via Compose text/annotated strings (never
  WebView/raw HTML/JS): the maintained Compose Multiplatform Markdown renderer runs through a
  strict custom annotator/components that keep raw HTML literal, keep images inert with zero
  network loading, and restrict clickable links to validated `http(s)` (unsafe schemes/email
  autolinks/unsafe reference definitions render plain text). Core pure helpers (`MarkdownEdits`)
  cover URL validation, link/reference/image scanning, selection toggles, and list continuation
  (`MarkdownCoreParityTest`).
