# Security Policy

## Supported Versions

| Target | Supported |
| --- | --- |
| Hosted service (`vabotham.com`) | Yes |
| `main` branch & latest non-prerelease release | Yes |
| Historical `*-preview` tags | No |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, Discussions, or pull requests.**

Report vulnerabilities privately using one of these channels:

1. **GitHub Private Vulnerability Reporting (preferred):**
   [Open a private security advisory](https://github.com/vabotham/VaboTham/security/advisories/new)
2. **Email fallback (if you cannot use GitHub Advisories):**
   Send details to `support@vabotham.com` with subject `Security report: VaboTham`.

### What to Include

- Affected component (`server/`, `app/androidApp/`, `app/desktopApp/`, `app/webApp/`, `web/`, or `vabotham.com`)
- Steps to reproduce or proof-of-concept
- Potential impact (e.g., auth bypass, cross-tenant data access, secret exposure, XSS/CSP bypass)
- Any suggested remediation if known

### Response Expectations

- We aim to acknowledge reports within **72 hours** and provide status updates as we investigate and prepare a fix.
- Please allow reasonable time for coordinated remediation and release before public disclosure.

## Self-Hosting Security Notes

When self-hosting `server/`, keep secrets strictly in runtime environment variables or gitignored `.env` files (never in git or client binaries), terminate TLS in front of the server, keep `CLERK_SECRET_KEY`, `DATABASE_URL`, `METRICS_TOKEN`, and `ALERT_WEBHOOK_URL` private, optionally configure `CLERK_AUDIENCE`/`CLERK_AZP` if sharing one Clerk instance across multiple apps, require TLS on non-local database URLs (`sslmode=require` or stronger), and run behind `TRUST_PROXY_HOPS` matching your reverse-proxy setup.
