#!/usr/bin/env python3
"""Verifies the deployable Kotlin/Wasm Web App bundle."""

from __future__ import annotations

import argparse
import base64
import hashlib
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "app" / "webApp" / "src" / "wasmJsMain" / "resources"
DEFAULT_DIST = ROOT / "app" / "webApp" / "build" / "webapp"


def csp_style_hash(index_html: str) -> str | None:
    match = re.search(r"<style>(.*?)</style>", index_html, re.S)
    if not match:
        return None
    return base64.b64encode(hashlib.sha256(match.group(1).encode("utf-8")).digest()).decode("ascii")


def read_uleb128(data: bytes, offset: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while offset < len(data):
        byte = data[offset]
        offset += 1
        result |= (byte & 0x7F) << shift
        if not (byte & 0x80):
            return result, offset
        shift += 7
    raise ValueError("truncated LEB128")


def compose_shadow_style_hash(wasm_files: list[Path]) -> str | None:
    """Extracts Compose Web's embedded shadow-DOM <style> block hash so HiDPI/mobile canvas CSS is never CSP-blocked."""
    marker = b" :host {"
    for path in wasm_files:
        data = path.read_bytes()
        idx = data.find(marker)
        if idx == -1:
            continue
        # Scan back 1..4 bytes for the Kotlin/Wasm string byte-length LEB128 prefix.
        for prefix_len in (1, 2, 3, 4):
            try:
                length, start = read_uleb128(data, idx - prefix_len)
            except ValueError:
                continue
            if start == idx and 50 <= length <= 8192 and idx + length <= len(data):
                css = data[idx : idx + length]
                if b"canvas" in css and b"compose-backing-field" in css:
                    return base64.b64encode(hashlib.sha256(css).digest()).decode("ascii")
    return None


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("dist", nargs="?", default=str(DEFAULT_DIST))
    parser.add_argument("--require-br", action="store_true")
    args = parser.parse_args()
    dist = Path(args.dist).resolve()
    errors: list[str] = []

    required = ["index.html", "splash.css", "web-runtime.js", "vabothamWeb.js", "_headers", "_redirects"]
    for name in required:
        if not (dist / name).is_file():
            errors.append(f"missing web bundle file: {name}")
    wasm_files = sorted(dist.glob("*.wasm"))
    if not wasm_files:
        errors.append("missing compiled Wasm module")
    if list(dist.rglob("*.map")):
        errors.append("source maps must not ship in deployable web bundle")

    index_path = dist / "index.html"
    if index_path.is_file():
        html = index_path.read_text(encoding="utf-8")
        for marker in (
            'id="vabotham-splash"',
            'id="vabotham-root"',
            'id="vabotham-public-header"',
            'id="vabotham-public-footer"',
            'href="/assets/css/site.css',
            'aria-label="VaboTham on GitHub"',
            'rel="canonical" href="https://vabotham.com/app/"',
            'property="og:title"',
            'name="twitter:card"',
            'rel="apple-touch-icon"',
            "web-runtime.js",
            "vabothamWeb.js",
            "Boards · Reminders · Focus",
        ):
            if marker not in html:
                errors.append(f"index.html missing splash/app/public-chrome marker: {marker}")
        if not re.search(r"<style>.*?</style>", html, re.S):
            errors.append("index.html missing inline splash style")
        if re.search(r"<script(?![^>]*\bsrc=)[^>]*>", html, re.I):
            errors.append("index.html must not contain inline scripts")
        external_urls = {
            url.rstrip("/")
            for url in re.findall(r"https?://[^\s\"'<>]+", html)
        }
        unexpected_urls = {
            url for url in external_urls
            if url != "https://github.com/vabotham/VaboTham"
            and url != "https://vabotham.com"
            and not url.startswith("https://vabotham.com/")
        }
        if unexpected_urls:
            errors.append(f"index.html must not load third-party URLs: {sorted(unexpected_urls)}")
        header_match = re.search(r'<header id="vabotham-public-header"[^>]*>(.*?)</header>', html, re.S)
        footer_match = re.search(r'<footer id="vabotham-public-footer"[^>]*>(.*?)</footer>', html, re.S)
        if not header_match or not re.search(r"\bhidden\b", html[header_match.start():header_match.end()].split(">", 1)[0]):
            errors.append("index.html public header must exist and start hidden")
        if not footer_match or not re.search(r"\bhidden\b", html[footer_match.start():footer_match.end()].split(">", 1)[0]):
            errors.append("index.html public footer must exist and start hidden")
        elif 'href="/download"' not in footer_match.group(1) or ">Download<" not in footer_match.group(1):
            errors.append("/app/ public footer must include Download link to /download")
        if header_match:
            header_html = header_match.group(1)
            for forbidden in (">Overview<", ">Features<", ">Open Web App<", 'href="/#showcase"', 'href="/#features"'):
                if forbidden in header_html:
                    errors.append(f"/app/ public header must not include site nav/CTA marker: {forbidden}")
            if 'href="/"' not in header_html or ">Home<" not in header_html:
                errors.append("/app/ public header must include Home link to /")
            if 'href="/download"' not in header_html or ">Download<" not in header_html:
                errors.append("/app/ public header must include Download link to /download")
        if not (ROOT / "web" / "site" / "assets" / "css" / "site.css").is_file():
            errors.append("index.html references /assets/css/site.css but web/site/assets/css/site.css is missing")
        if '<base href="/app/">' not in html:
            errors.append('index.html missing <base href="/app/"> for subpath SPA deep links')
        if 'src="/app/brand/vabotham_icon_rounded.svg"' not in html:
            errors.append("index.html missing /app/-prefixed self-hosted brand mark in splash")
        for ref in ('href="/app/brand/vabotham_favicon_64.png"', 'href="/app/splash.css"', 'src="/app/web-runtime.js"', 'src="/app/vabothamWeb.js"'):
            if ref not in html:
                errors.append(f"index.html must use /app/-prefixed asset path for subpath SPA deep links: {ref}")
        style_hash = csp_style_hash(html)
    else:
        style_hash = None

    headers_path = dist / "_headers"
    if headers_path.is_file():
        headers = headers_path.read_text(encoding="utf-8")
        if "Content-Security-Policy:" not in headers:
            errors.append("_headers missing CSP")
        if "'wasm-unsafe-eval'" not in headers:
            errors.append("_headers CSP must allow wasm-unsafe-eval for Kotlin/Wasm")
        if "https://api.vabotham.com" not in headers:
            errors.append("_headers CSP connect-src must allow https://api.vabotham.com")
        if "script-src 'self' 'wasm-unsafe-eval' https://clerk.vabotham.com https://challenges.cloudflare.com https://*.protect.clerk.com" not in headers:
            errors.append("_headers CSP script-src must allow Clerk and challenge origins")
        for csp_token in (
            "https://img.clerk.com",
            "https://accounts.vabotham.com",
            "https://challenges.cloudflare.com",
            "https://*.protect.clerk.com",
            "https://fonts.gstatic.com",
            "frame-src ",
        ):
            if csp_token not in headers:
                errors.append(f"_headers CSP missing required Clerk directive/origin: {csp_token}")
        if "script-src 'self'" not in headers:
            errors.append("_headers CSP should keep script-src 'self'")
        if style_hash:
            token = f"'sha256-{style_hash}'"
            if token not in headers:
                errors.append(f"_headers CSP style hash is stale; expected {token}")
        shadow_style_hash = compose_shadow_style_hash(wasm_files)
        caddyfile = ROOT / "web" / "Caddyfile"
        caddy_text = caddyfile.read_text(encoding="utf-8") if caddyfile.is_file() else ""
        if shadow_style_hash:
            shadow_token = f"'sha256-{shadow_style_hash}'"
            if shadow_token not in headers:
                errors.append(f"_headers CSP missing Compose shadow-DOM style hash; expected {shadow_token}")
            if caddy_text and shadow_token not in caddy_text:
                errors.append(f"web/Caddyfile CSP missing Compose shadow-DOM style hash; expected {shadow_token}")
        if "frame-ancestors 'none'" not in headers or "Referrer-Policy" not in headers:
            errors.append("_headers missing frame-ancestors/referrer policy")
        # Compose .cvr files are unhashed and indexed by byte offset; caching them stale breaks stringResource().
        cvr_blocks = list(re.finditer(r"(?m)^/app/composeResources/[^\s]*\s*\n((?:[ \t]+.*\n?)*)", headers))
        if not cvr_blocks:
            errors.append("_headers missing /app/composeResources/* Cache-Control: no-cache rule")
        for blk in cvr_blocks:
            active_lines = [ln.strip() for ln in blk.group(1).splitlines() if ln.strip() and not ln.strip().startswith("#")]
            if not any(re.fullmatch(r"Cache-Control:[ \t]*no-cache", ln, re.I) for ln in active_lines):
                errors.append("_headers /app/composeResources/* must set exact Cache-Control: no-cache")
            if any("max-age=" in ln.lower() for ln in active_lines):
                errors.append("_headers /app/composeResources/* must not set max-age")
        if caddy_text:
            active_caddy = "\n".join(ln for ln in caddy_text.splitlines() if not ln.lstrip().startswith("#"))
            for matcher in ("@webapp_brand", "@webapp_wasm", "@webapp_unhashed"):
                blk = re.search(rf"{matcher}\s*\{{([^}}]*)\}}", active_caddy)
                single = re.search(rf"(?m)^\s*{matcher}\s+path\s+(.+)$", active_caddy)
                body = blk.group(1) if blk else (single.group(1) if single else None)
                if body is None:
                    errors.append(f"web/Caddyfile missing expected matcher {matcher}")
                elif "/composeResources/" in body:
                    errors.append(f"web/Caddyfile {matcher} must not reference /composeResources/ (must stay no-cache)")
            if not re.search(r'(?m)^\s*header\s+@webapp_unhashed\s+Cache-Control\s+"no-cache"\s*$', active_caddy):
                errors.append('web/Caddyfile must set header @webapp_unhashed Cache-Control "no-cache"')

    runtime_path = dist / "web-runtime.js"
    if runtime_path.is_file() and "clerk.vabotham.com" in runtime_path.read_text(encoding="utf-8"):
        errors.append("web-runtime.js must derive the Clerk host from the publishable key, not a hardcoded fallback")

    redirects_path = dist / "_redirects"
    if redirects_path.is_file() and "/app/* /app/index.html 200" not in redirects_path.read_text(encoding="utf-8"):
        errors.append("_redirects missing subpath SPA fallback '/app/* /app/index.html 200'")

    for brand in ("brand/vabotham_favicon_64.png", "brand/vabotham_icon_rounded.svg"):
        if not (dist / brand).is_file():
            errors.append(f"missing self-hosted brand asset: {brand}")

    if args.require_br:
        for asset in (
            list(wasm_files)
            + list(dist.rglob("*.js"))
            + list(dist.rglob("*.html"))
            + list(dist.rglob("*.css"))
        ):
            if not Path(str(asset) + ".br").is_file():
                errors.append(f"missing Brotli sibling for {asset.relative_to(dist)}")
        for br in dist.rglob("*.br"):
            if br.stat().st_size == 0:
                errors.append(f"empty Brotli sibling: {br.name}")

    if source_hash := csp_style_hash((SOURCE / "index.html").read_text(encoding="utf-8")):
        if style_hash and style_hash != source_hash:
            errors.append("built index.html style differs from source splash style")

    if errors:
        print("WEBAPP CHECK FAILED:", file=sys.stderr)
        for error in errors:
            print(f" - {error}", file=sys.stderr)
        return 1
    wasm_total = sum(p.stat().st_size for p in wasm_files)
    print(
        f"WEBAPP CHECK OK: {len(wasm_files)} wasm module(s) ({wasm_total} bytes raw), "
        f"splash inline CSS, CSP style hash, SPA fallback, self-hosted brand"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
