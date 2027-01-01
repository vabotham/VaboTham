#!/usr/bin/env python3
"""Static integrity checks for web/site."""

from __future__ import annotations

import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
SITE = ROOT / "web" / "site"
REQUIRED_ROUTES = {
    "/": SITE / "index.html",
    "/download": SITE / "download" / "index.html",
    "/privacy": SITE / "privacy" / "index.html",
    "/terms": SITE / "terms" / "index.html",
    "/delete-account": SITE / "delete-account" / "index.html",
}
DOWNLOAD_PAGE = SITE / "download" / "index.html"
APP_SHELL = ROOT / "app" / "webApp" / "src" / "wasmJsMain" / "resources" / "index.html"
SOCIAL_IMAGE_URL = "https://vabotham.com/assets/brand/vabotham-social-preview-1280x640.png"
SOCIAL_IMAGE_PATH = SITE / "assets" / "brand" / "vabotham-social-preview-1280x640.png"
ROOT_SOCIAL_IMAGE_PATH = ROOT / "assets" / "brand" / "vabotham-social-preview-1280x640.png"
EXPECTED_CANONICALS = {
    SITE / "index.html": "https://vabotham.com/",
    DOWNLOAD_PAGE: "https://vabotham.com/download",
    SITE / "privacy" / "index.html": "https://vabotham.com/privacy",
    SITE / "terms" / "index.html": "https://vabotham.com/terms",
    SITE / "delete-account" / "index.html": "https://vabotham.com/delete-account",
}
REQUIRED_SOCIAL_PROPS = (
    "og:type",
    "og:site_name",
    "og:title",
    "og:description",
    "og:url",
    "og:image",
    "og:image:type",
    "og:image:width",
    "og:image:height",
    "og:image:alt",
    "twitter:card",
    "twitter:title",
    "twitter:description",
    "twitter:image",
    "twitter:image:alt",
)
VERIFY_PUBLIC_KEY = SITE / "vabotham-minisign.pub"
REPO_PUBLIC_KEY = ROOT / "tools" / "release" / "vabotham-minisign.pub"
GLOBAL_EXTERNAL_ALLOWLIST = {
    "https://github.com/vabotham/VaboTham",
    "https://developers.google.com/terms/api-services-user-data-policy",
    "https://myaccount.google.com/permissions",
}
HOMEPAGE_PAGE = SITE / "index.html"
HOMEPAGE_EXTERNAL_ALLOWLIST = GLOBAL_EXTERNAL_ALLOWLIST | {
    "https://github.com/vabotham/VaboTham#self-hosting-the-server",
}
HOMEPAGE_SHOTS = (
    "/assets/img/vabotham-desktop-board.webp",
    "/assets/img/vabotham-desktop-agenda.webp",
    "/assets/img/vabotham-desktop-focus.webp",
    "/assets/img/vabotham-desktop-insights.webp",
    "/assets/img/vabotham-desktop-task-detail.webp",
    "/assets/img/vabotham-desktop-board-dark.webp",
    "/assets/img/vabotham-desktop-agenda-dark.webp",
    "/assets/img/vabotham-desktop-focus-dark.webp",
    "/assets/img/vabotham-desktop-insights-dark.webp",
    "/assets/img/vabotham-desktop-task-detail-dark.webp",
    "/assets/img/vabotham-android-board-dark.webp",
    "/assets/img/vabotham-android-board.webp",
    "/assets/img/vabotham-mobile-checklist.webp",
    "/assets/img/vabotham-mobile-checklist-dark.webp",
    "/assets/img/vabotham-mobile-reminder.webp",
    "/assets/img/vabotham-mobile-reminder-dark.webp",
    "/assets/img/vabotham-mobile-insights.webp",
    "/assets/img/vabotham-mobile-insights-dark.webp",
    "/assets/img/vabotham-mobile-new-board.webp",
    "/assets/img/vabotham-mobile-new-board-dark.webp",
)
HOMEPAGE_THEME_PAIRS = (
    ("/assets/img/vabotham-desktop-board.webp", "/assets/img/vabotham-desktop-board-dark.webp"),
    ("/assets/img/vabotham-desktop-agenda.webp", "/assets/img/vabotham-desktop-agenda-dark.webp"),
    ("/assets/img/vabotham-desktop-focus.webp", "/assets/img/vabotham-desktop-focus-dark.webp"),
    ("/assets/img/vabotham-desktop-insights.webp", "/assets/img/vabotham-desktop-insights-dark.webp"),
    ("/assets/img/vabotham-desktop-task-detail.webp", "/assets/img/vabotham-desktop-task-detail-dark.webp"),
    ("/assets/img/vabotham-android-board.webp", "/assets/img/vabotham-android-board-dark.webp"),
    ("/assets/img/vabotham-mobile-insights.webp", "/assets/img/vabotham-mobile-insights-dark.webp"),
    ("/assets/img/vabotham-mobile-checklist.webp", "/assets/img/vabotham-mobile-checklist-dark.webp"),
    ("/assets/img/vabotham-mobile-reminder.webp", "/assets/img/vabotham-mobile-reminder-dark.webp"),
    ("/assets/img/vabotham-mobile-new-board.webp", "/assets/img/vabotham-mobile-new-board-dark.webp"),
)
HOMEPAGE_SECTION_IDS = (
    "showcase",
    "focus",
    "insights",
    "task-editor",
    "sync",
    "new-board",
    "on-your-phone",
    "features",
    "small-details",
    "why-vabotham",
    "open-source",
    "faq",
)
RELEASE_LATEST_DOWNLOAD = "https://github.com/vabotham/VaboTham/releases/latest/download/"
DOWNLOAD_DIRECT_FILES = (
    "vabotham-windows-x86_64.msi",
    "vabotham-windows-x86_64.exe",
    "vabotham-linux-x86_64.deb",
    "vabotham-linux-x86_64.rpm",
    "vabotham-linux-x86_64.pkg.tar.zst",
    "vabotham-linux-x86_64.tar.gz",
    "vabotham-android.apk",
    "SHA256SUMS.txt",
    "SHA256SUMS.txt.minisig",
)
DOWNLOAD_EXTERNAL_ALLOWLIST = GLOBAL_EXTERNAL_ALLOWLIST | {
    "https://github.com/vabotham/VaboTham/releases",
    "https://github.com/vabotham/VaboTham/releases/latest",
    "https://github.com/vabotham/VaboTham#verifying-downloads",
    "https://github.com/vabotham/VaboTham/blob/main/packaging/windows/README.md",
    "https://github.com/vabotham/VaboTham/blob/main/packaging/linux/README.md",
    "https://play.google.com/apps/testing/com.vabotham.app",
    "https://groups.google.com/g/vabotham-app-testers",
} | {RELEASE_LATEST_DOWNLOAD + name for name in DOWNLOAD_DIRECT_FILES}
EXPECTED_PAGES = list(REQUIRED_ROUTES.values()) + [SITE / "404.html"]
FORBIDDEN_PLACEHOLDERS = (
    "example.com",
    "placeholder",
    "your-domain",
    "TODO",
    "FIXME",
    "lorem ipsum",
)
FORBIDDEN_HOMEPAGE = (".wasm", "skiko", "composeApp.js", "vabothamWeb.js", "app.vabotham.com/api")
FORBIDDEN_CUSTOMER_JARGON = (
    "v1.0",
    "kotlin",
    "wasm",
    "compose desktop",
    "glance home-screen",
    "glance widget",
    "2-tier rail",
    "sync_rev",
    "delta sync",
    "over sse",
    "api.vabotham.com/health",
    "api health",
    "mcp",
    "wip limit",
    "telemetry",
    "mockups",
    "month-end clamping",
    "foreground focus",
    "fallback fonts",
    "json",
    "vision board",
)


class PageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.ids: set[str] = set()
        self.links: list[tuple[str, str, str]] = []
        self.images: list[tuple[str, str]] = []
        self.inline_scripts: list[str] = []
        self.inline_styles: list[str] = []
        self.meta: dict[str, str] = {}
        self.title: str = ""
        self.canonical: str = ""
        self._in_title: bool = False
        self.landmark_links: dict[str, list[str]] = {"main": [], "header": [], "footer": []}
        self.main_anchor_targets: list[tuple[str, str]] = []
        self.text_parts: list[str] = []
        self.customer_text_parts: list[str] = []
        self._landmark_stack: list[str] = []
        self._in_script = False
        self._script_has_src = False
        self._script_buffer = ""
        self._in_style = False

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr = {k: v or "" for k, v in attrs}
        if "id" in attr:
            self.ids.add(attr["id"])
        if "style" in attr:
            self.inline_styles.append(f"tag:{tag}")
        if tag in {"main", "header", "footer"}:
            self._landmark_stack.append(tag)
        if tag == "title":
            self._in_title = True
        if tag in {"a", "link", "script", "img"}:
            key = "src" if tag in {"script", "img"} else "href"
            if tag == "img":
                self.images.append((attr.get("src", ""), attr.get("alt", "")))
            if tag == "link" and attr.get("rel") == "canonical":
                self.canonical = attr.get("href", "")
            if key in attr:
                self.links.append((tag, key, attr[key]))
                if tag == "a":
                    for lm in self._landmark_stack:
                        self.landmark_links[lm].append(attr[key].strip())
                    if "main" in self._landmark_stack:
                        self.main_anchor_targets.append((attr[key].strip(), attr.get("target", "").strip()))
        for text_attr in ("alt", "title", "aria-label"):
            if attr.get(text_attr, "").strip():
                self.customer_text_parts.append(attr[text_attr])
        if tag == "meta":
            name = attr.get("name") or attr.get("property") or ""
            content = attr.get("content", "")
            if name:
                self.meta[name.lower()] = content
            if content.strip():
                self.customer_text_parts.append(content)
        if tag == "script":
            self._in_script = True
            self._script_has_src = "src" in attr and bool(attr["src"])
            self._script_buffer = ""
        if tag == "style":
            self._in_style = True

    def handle_endtag(self, tag: str) -> None:
        if tag in {"main", "header", "footer"} and tag in self._landmark_stack:
            for idx in range(len(self._landmark_stack) - 1, -1, -1):
                if self._landmark_stack[idx] == tag:
                    del self._landmark_stack[idx]
                    break
        if tag == "title":
            self._in_title = False
        if tag == "script":
            if self._in_script and not self._script_has_src and self._script_buffer.strip():
                self.inline_scripts.append(self._script_buffer.strip()[:80])
            self._in_script = False
            self._script_buffer = ""
        if tag == "style":
            self._in_style = False

    def handle_data(self, data: str) -> None:
        if self._in_script:
            self._script_buffer += data
        elif self._in_title:
            self.title += data
        elif self._in_style and data.strip():
            self.inline_styles.append("style-tag")
        elif data.strip():
            self.text_parts.append(data)


def resolve_route(path: str) -> Path | None:
    clean = urlsplit(path).path
    if clean == "/":
        return SITE / "index.html"
    if clean.endswith("/"):
        candidate = SITE / clean.strip("/") / "index.html"
        if candidate.exists():
            return candidate
        return None
    file_candidate = SITE / clean.lstrip("/")
    if file_candidate.is_file():
        return file_candidate
    dir_candidate = SITE / clean.lstrip("/") / "index.html"
    if dir_candidate.is_file():
        return dir_candidate
    return None


def is_mounted_external_route(path: str) -> bool:
    clean = urlsplit(path).path
    return clean == "/app" or clean.startswith("/app/")


def check_page_metadata(
    parser: PageParser,
    page_text: str,
    label: str,
    expected_canonical: str | None,
    errors: list[str],
    *,
    noindex: bool = False,
    require_manifest: bool = True,
) -> None:
    title = parser.title.strip()
    desc = parser.meta.get("description", "").strip()
    if not title:
        errors.append(f"missing <title> in {label}")
    elif not 10 <= len(title) <= 65:
        errors.append(f"title length {len(title)} out of target range (10-65) in {label}: {title!r}")
    if not desc:
        errors.append(f"missing meta description in {label}")
    elif not 50 <= len(desc) <= 165:
        errors.append(f"meta description length {len(desc)} out of target range (50-165) in {label}")
    if not parser.meta.get("viewport"):
        errors.append(f"missing viewport meta in {label}")
    if not re.search(r'<meta\s+name="theme-color"\s+content="#0B0D12"\s+media="\(prefers-color-scheme: dark\)"', page_text) or not re.search(r'<meta\s+name="theme-color"\s+content="#F5F7FA"\s+media="\(prefers-color-scheme: light\)"', page_text):
        errors.append(f"missing or invalid light/dark theme-color metas in {label}")
    if 'rel="apple-touch-icon"' not in page_text:
        errors.append(f"missing apple-touch-icon link in {label}")
    if require_manifest and 'rel="manifest"' not in page_text:
        errors.append(f"missing manifest link in {label}")
    if noindex:
        if parser.meta.get("robots", "").strip().lower() != "noindex":
            errors.append(f"404 page must declare meta robots noindex in {label}")
        return
    if not expected_canonical:
        errors.append(f"missing expected canonical mapping for {label}")
    elif parser.canonical != expected_canonical:
        errors.append(f"canonical mismatch in {label}: expected {expected_canonical!r}, got {parser.canonical!r}")
    for prop in REQUIRED_SOCIAL_PROPS:
        if not parser.meta.get(prop, "").strip():
            errors.append(f"missing {prop} metadata in {label}")
    if parser.meta.get("og:type") != "website":
        errors.append(f"og:type must be 'website' in {label}")
    if parser.meta.get("og:site_name") != "VaboTham":
        errors.append(f"og:site_name must be 'VaboTham' in {label}")
    if expected_canonical and parser.meta.get("og:url") != expected_canonical:
        errors.append(f"og:url must match canonical in {label}")
    if parser.meta.get("og:title") != title or parser.meta.get("twitter:title") != title:
        errors.append(f"og:title/twitter:title must match <title> in {label}")
    if parser.meta.get("og:description") != desc or parser.meta.get("twitter:description") != desc:
        errors.append(f"og:description/twitter:description must match meta description in {label}")
    if parser.meta.get("og:image") != SOCIAL_IMAGE_URL or parser.meta.get("twitter:image") != SOCIAL_IMAGE_URL:
        errors.append(f"og:image/twitter:image must reference {SOCIAL_IMAGE_URL} in {label}")
    if parser.meta.get("og:image:type") != "image/png" or parser.meta.get("og:image:width") != "1280" or parser.meta.get("og:image:height") != "640":
        errors.append(f"og:image dimensions/type invalid in {label}")
    if not parser.meta.get("og:image:alt", "").strip() or not parser.meta.get("twitter:image:alt", "").strip():
        errors.append(f"missing social image alt text in {label}")
    if parser.meta.get("twitter:card") != "summary_large_image":
        errors.append(f"twitter:card must be 'summary_large_image' in {label}")


def png_dimensions(path: Path) -> tuple[int, int] | None:
    data = path.read_bytes()[:24]
    if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")


def main() -> int:
    errors: list[str] = []
    seen_titles: dict[str, str] = {}
    seen_descriptions: dict[str, str] = {}

    def record_unique_metadata(parser: PageParser, label: str) -> None:
        title = parser.title.strip()
        if title:
            if title in seen_titles:
                errors.append(f"duplicate page title in {label} and {seen_titles[title]}: {title!r}")
            else:
                seen_titles[title] = label
        desc = parser.meta.get("description", "").strip()
        if desc:
            if desc in seen_descriptions:
                errors.append(f"duplicate meta description in {label} and {seen_descriptions[desc]}")
            else:
                seen_descriptions[desc] = label
    pages: dict[Path, PageParser] = {}
    for page in EXPECTED_PAGES:
        if not page.is_file():
            errors.append(f"missing page: {page.relative_to(ROOT)}")
            continue
        parser = PageParser()
        text = page.read_text(encoding="utf-8")
        parser.feed(text)
        pages[page] = parser
        is_404 = page == SITE / "404.html"
        check_page_metadata(
            parser,
            text,
            str(page.relative_to(ROOT)),
            EXPECTED_CANONICALS.get(page),
            errors,
            noindex=is_404,
        )
        record_unique_metadata(parser, str(page.relative_to(ROOT)))
        if parser.inline_scripts:
            errors.append(f"inline script violates CSP in {page.relative_to(ROOT)}: {parser.inline_scripts}")
        if parser.inline_styles:
            errors.append(f"inline style violates CSP in {page.relative_to(ROOT)}: {parser.inline_styles[:3]}")
        if "style=" in text:
            errors.append(f"style attribute violates CSP in {page.relative_to(ROOT)}")

    for route, expected in REQUIRED_ROUTES.items():
        if resolve_route(route) != expected:
            errors.append(f"route {route} does not resolve to {expected.relative_to(ROOT)}")
    if not SOCIAL_IMAGE_PATH.is_file():
        errors.append(f"missing social preview image: {SOCIAL_IMAGE_PATH.relative_to(ROOT)}")
    else:
        dims = png_dimensions(SOCIAL_IMAGE_PATH)
        if dims != (1280, 640):
            errors.append(f"social preview image must be 1280x640 PNG, got {dims}")
        if not ROOT_SOCIAL_IMAGE_PATH.is_file():
            errors.append(f"missing root social preview asset: {ROOT_SOCIAL_IMAGE_PATH.relative_to(ROOT)}")
        elif SOCIAL_IMAGE_PATH.read_bytes() != ROOT_SOCIAL_IMAGE_PATH.read_bytes():
            errors.append("web/site social preview image must match root brand asset byte-for-byte")

    all_ids = {page: parser.ids for page, parser in pages.items()}
    for page, parser in pages.items():
        page_text = page.read_text(encoding="utf-8")
        for forbidden in FORBIDDEN_PLACEHOLDERS:
            if forbidden.lower() in page_text.lower():
                errors.append(f"forbidden placeholder '{forbidden}' in {page.relative_to(ROOT)}")
        lowered = page_text.lower()
        for jargon in FORBIDDEN_CUSTOMER_JARGON:
            if jargon in lowered:
                errors.append(f"customer-facing page must not expose internal/dev jargon '{jargon}' in {page.relative_to(ROOT)}")
        if page == SITE / "index.html":
            for forbidden in FORBIDDEN_HOMEPAGE:
                if forbidden.lower() in page_text.lower():
                    errors.append(f"homepage must not load app runtime '{forbidden}'")
        for tag, key, raw in parser.links:
            link = raw.strip()
            if not link:
                continue
            lowered_link = link.lower()
            if lowered_link.startswith("#"):
                if link[1:] and link[1:] not in parser.ids:
                    errors.append(f"broken in-page anchor {link} in {page.relative_to(ROOT)}")
                continue
            if lowered_link.startswith(("mailto:", "tel:")):
                continue
            if lowered_link.startswith(("data:", "javascript:")):
                errors.append(f"forbidden link scheme '{link}' in {page.relative_to(ROOT)}")
                continue
            parts = urlsplit(link)
            protocol_relative = link.startswith("//")
            if protocol_relative or parts.scheme in {"http", "https"}:
                if not protocol_relative and parts.netloc == "vabotham.com":
                    target_path = parts.path or "/"
                    anchor = parts.fragment
                    target = resolve_route(target_path)
                    if target is None and not (tag == "a" and is_mounted_external_route(target_path)):
                        errors.append(f"broken internal URL {link} in {page.relative_to(ROOT)}")
                    elif target is not None and anchor and anchor not in all_ids.get(target, set()):
                        errors.append(f"broken anchor {link} in {page.relative_to(ROOT)}")
                else:
                    allowed_external = (
                        DOWNLOAD_EXTERNAL_ALLOWLIST if page == DOWNLOAD_PAGE
                        else HOMEPAGE_EXTERNAL_ALLOWLIST if page == HOMEPAGE_PAGE
                        else GLOBAL_EXTERNAL_ALLOWLIST
                    )
                    if link not in allowed_external:
                        errors.append(f"external link not allowed '{link}' in {page.relative_to(ROOT)}")
                continue
            if parts.scheme:
                errors.append(f"unsupported link scheme '{link}' in {page.relative_to(ROOT)}")
                continue
            target = resolve_route(parts.path)
            if target is None:
                if not (tag == "a" and is_mounted_external_route(parts.path)):
                    errors.append(f"broken local link {link} in {page.relative_to(ROOT)}")
                continue
            if parts.fragment and parts.fragment not in all_ids.get(target, set()):
                errors.append(f"broken anchor {link} in {page.relative_to(ROOT)}")
            if tag == "script" and parts.path.endswith(".js") and not target.is_file():
                errors.append(f"missing script {link} in {page.relative_to(ROOT)}")

    css = (SITE / "assets" / "css" / "site.css").read_text(encoding="utf-8")
    if re.search(r"@import|https?://|url\(\s*['\"]?https?://", css):
        errors.append("site CSS must not load external resources")
    for asset in ("assets/js/site.js", "assets/js/theme-init.js", "assets/css/site.css", "_headers", "robots.txt", "sitemap.xml", "site.webmanifest"):
        if not (SITE / asset).is_file():
            errors.append(f"missing site asset: {asset}")
    try:
        manifest_text = (SITE / "site.webmanifest").read_text(encoding="utf-8")
        json.loads(manifest_text)
        if "vision board" in manifest_text.lower():
            errors.append("site.webmanifest must not mention 'vision board'")
    except Exception as exc:  # noqa: BLE001
        errors.append(f"invalid site.webmanifest: {exc}")

    privacy = (SITE / "privacy" / "index.html").read_text(encoding="utf-8").lower()
    for needle in ("clerk", "railway", "united states", "google fonts", "cookies", "notifications", "consent", "troubleshooting", "portability", "object", "support@vabotham.com", "do not sell", "delete your account", "settings → data → export your data", "export requests", "windows desktop"):
        if needle not in privacy:
            errors.append(f"privacy policy missing required disclosure: {needle}")
    for tech_detail in ("postgresql", "clerk.vabotham.com", "accounts.vabotham.com", "cloudfront", "amazon web services"):
        if tech_detail in privacy:
            errors.append(f"privacy policy must not expose internal tech detail '{tech_detail}'")
    region_match = re.search(r"\b[a-z]{2}-[a-z]+\d+-[a-z0-9]+\b", privacy)
    if region_match is not None:
        errors.append(f"privacy policy must not expose internal region id '{region_match.group(0)}'")
    terms = (SITE / "terms" / "index.html").read_text(encoding="utf-8").lower()
    for needle in ("13 years", "16", "governing law", "limitation of liability", "support@vabotham.com", "acceptable use", "settings → data → export your data", "windows desktop"):
        if needle not in terms:
            errors.append(f"terms page missing required section: {needle}")
    for terms_vendor in ("postgresql", "clerk.vabotham.com", "accounts.vabotham.com", "railway", "amazon web services"):
        if terms_vendor in terms:
            errors.append(f"terms page must not expose internal vendor/infra detail '{terms_vendor}'")
    delete = (SITE / "delete-account" / "index.html").read_text(encoding="utf-8").lower()
    for needle in ("settings", "delete", "boards", "lists", "tasks", "checklists", "tags", "reminders", "focus", "sign-in account", "30 days", "support@vabotham.com", "export your data", "export request history", "windows desktop"):
        if needle not in delete:
            errors.append(f"delete-account page missing required disclosure: {needle}")
    for raw_table in ("checklist_items", "focus_sessions", "card_tags", "postgresql"):
        if raw_table in delete:
            errors.append(f"delete-account page must not expose raw dev term '{raw_table}'")
    for page_path, page_parser in pages.items():
        visible_text = " ".join(page_parser.text_parts + page_parser.customer_text_parts).lower()
        for legacy_word in ("lane", "lanes", "card", "cards", "label", "labels", "workspace", "workspaces", "sprint", "sprints", "scrubbed"):
            if re.search(rf"\b{legacy_word}\b", visible_text):
                errors.append(f"site page should avoid legacy/internal term '{legacy_word}' in {page_path.relative_to(ROOT)}")

    homepage_parser = pages.get(SITE / "index.html")
    if homepage_parser is not None:
        if "/app/" not in homepage_parser.landmark_links["main"]:
            errors.append("homepage must include '/app/' CTA inside <main>")
        if "/app/" in homepage_parser.landmark_links["footer"]:
            errors.append("homepage footer should not duplicate '/app/' CTA")
        homepage_text = " ".join(homepage_parser.text_parts).lower()
        for needle in ("personal task organizer", "sign in with email", "google", "windows"):
            if needle not in homepage_text:
                errors.append(f"homepage missing clear app/sign-in description: {needle}")
        img_srcs = {"/" + raw.strip().lstrip("/") for tag, _, raw in homepage_parser.links if tag == "img"}
        for shot in HOMEPAGE_SHOTS:
            if shot not in img_srcs:
                errors.append(f"homepage missing real app screenshot: {shot}")
    for needle in ("google api services user data policy", "limited use"):
        if needle not in privacy:
            errors.append(f"privacy policy missing Google Limited Use disclosure: {needle}")
    if "non-consensual intimate imagery" not in terms or "ncii" not in terms or "google api terms" not in terms:
        errors.append("terms page acceptable use must explicitly prohibit non-consensual intimate imagery (NCII) and Google API violations")
    privacy_ids = all_ids.get(SITE / "privacy" / "index.html", set())
    terms_ids = all_ids.get(SITE / "terms" / "index.html", set())
    if "google-data" not in privacy_ids:
        errors.append("privacy page missing #google-data anchor")
    if "acceptable" not in terms_ids:
        errors.append("terms page missing #acceptable anchor")
    if homepage_parser is not None:
        homepage_text = " ".join(homepage_parser.text_parts).lower()
        for overclaim in ("peak focus hours", "weekly completion totals", "nested checklists", "peak productivity hours"):
            if overclaim in homepage_text:
                errors.append(f"homepage must not advertise unshipped/removed capability '{overclaim}'")
    for legal_path in (SITE / "privacy" / "index.html", SITE / "terms" / "index.html", SITE / "delete-account" / "index.html"):
        legal_parser = pages.get(legal_path)
        if legal_parser is not None and "/app/" not in legal_parser.landmark_links["header"]:
            errors.append(f"legal page header must include '/app/' CTA in {legal_path.relative_to(ROOT)}")
    for page_path, page_parser in pages.items():
        page_text = page_path.read_text(encoding="utf-8")
        if "https://github.com/vabotham/VaboTham" not in page_parser.landmark_links["footer"]:
            errors.append(f"site footer must link to 'https://github.com/vabotham/VaboTham' in {page_path.relative_to(ROOT)}")
        footer_links = set(page_parser.landmark_links["footer"])
        for required_footer in ("/privacy", "/terms", "/delete-account", "mailto:support@vabotham.com"):
            if required_footer not in footer_links:
                errors.append(f"site footer must link to '{required_footer}' in {page_path.relative_to(ROOT)}")
        header_links = page_parser.landmark_links["header"]
        if "/app/" not in header_links:
            errors.append(f"site header must include the '/app/' CTA in {page_path.relative_to(ROOT)}")
        if 'class="nav-dropdown-button"' not in page_text or 'class="nav-dropdown-menu"' not in page_text:
            errors.append(f"site header must include shared Features dropdown in {page_path.relative_to(ROOT)}")
        for anchor_id in HOMEPAGE_SECTION_IDS:
            if f"/#{anchor_id}" not in header_links:
                errors.append(f"site header missing Features menu link '/#{anchor_id}' in {page_path.relative_to(ROOT)}")
        for link in header_links:
            header_path = urlsplit(link).path.rstrip("/") or "/"
            if header_path in ("/privacy", "/terms"):
                errors.append(f"header must not link to privacy/terms (footer only) in {page_path.relative_to(ROOT)}")
        if 'class="footer-icon-link"' not in page_text or 'aria-label="VaboTham on GitHub"' not in page_text:
            errors.append(f"site footer must include accessible icon-only GitHub link in {page_path.relative_to(ROOT)}")
        if 'class="github-icon" viewBox="0 0 16 16" width="18" height="18" fill="currentColor"' not in page_text:
            errors.append(f"site footer must use canonical 16x16 18px GitHub SVG in {page_path.relative_to(ROOT)}")
        if ">Source code<" in page_text:
            errors.append(f"site footer must not show visible 'Source code' text in {page_path.relative_to(ROOT)}")
        for tag, key, raw in page_parser.links:
            if "github.com" in raw.lower() and (tag != "a" or key != "href" or raw.strip() != "https://github.com/vabotham/VaboTham"):
                if not (
                    (
                        page_path == DOWNLOAD_PAGE
                        and raw.strip() in DOWNLOAD_EXTERNAL_ALLOWLIST
                    ) or (
                        page_path == HOMEPAGE_PAGE
                        and raw.strip() in HOMEPAGE_EXTERNAL_ALLOWLIST
                    )
                ):
                    errors.append(f"non-canonical github.com reference '{raw}' in {page_path.relative_to(ROOT)}")
        for lm in ("header", "main"):
            for link in page_parser.landmark_links[lm]:
                if "github.com" in link.lower():
                    if page_path == DOWNLOAD_PAGE and link.strip() in DOWNLOAD_EXTERNAL_ALLOWLIST:
                        continue
                    if page_path == HOMEPAGE_PAGE and link.strip() in HOMEPAGE_EXTERNAL_ALLOWLIST:
                        continue
                    errors.append(f"github.com link '{link}' must stay in footer only in {page_path.relative_to(ROOT)}")
        if "/download" not in header_links:
            errors.append(f"site header must include '/download' link in {page_path.relative_to(ROOT)}")
        if "/download" not in footer_links:
            errors.append(f"site footer must include '/download' link in {page_path.relative_to(ROOT)}")
        page_img_srcs = [raw.strip() for tag, _, raw in page_parser.links if tag == "img"]
        if len(page_img_srcs) != len(set(page_img_srcs)):
            errors.append(f"page must not reuse the same image in multiple places: {page_path.relative_to(ROOT)}")

    asset_versions: set[str] = set()
    for page, parser in pages.items():
        for tag, _, raw in parser.links:
            if tag in {"link", "script"} and any(a in raw for a in ("site.css", "site.js", "theme-init.js")):
                qs = urlsplit(raw).query
                asset_versions.add(qs)
    if len(asset_versions) != 1 or "" in asset_versions:
        errors.append(f"inconsistent or missing asset cache-bust versions across site pages: {sorted(asset_versions)}")
    if APP_SHELL.is_file():
        app_shell_text = APP_SHELL.read_text(encoding="utf-8")
        app_css_match = re.search(r'/assets/css/site\.css\?([^"\']+)', app_shell_text)
        if app_css_match is None:
            errors.append("Web App shell missing versioned /assets/css/site.css reference")
        elif app_css_match.group(1) not in asset_versions:
            errors.append(f"Web App shell site.css version mismatch: {app_css_match.group(1)}")
        app_parser = PageParser()
        app_parser.feed(app_shell_text)
        check_page_metadata(
            app_parser,
            app_shell_text,
            str(APP_SHELL.relative_to(ROOT)),
            "https://vabotham.com/app/",
            errors,
            require_manifest=False,
        )
        record_unique_metadata(app_parser, str(APP_SHELL.relative_to(ROOT)))
        header_match = re.search(r'<header id="vabotham-public-header".*?</header>', app_shell_text, re.S)
        footer_match = re.search(r'<footer id="vabotham-public-footer".*?</footer>', app_shell_text, re.S)
        if header_match is None:
            errors.append("Web App shell missing public header")
        else:
            header_html = header_match.group(0)
            for marker in ('href="/"', ">Home<", 'href="/download"', ">Download<"):
                if marker not in header_html:
                    errors.append(f"Web App public header missing marker: {marker}")
            if ">Features<" in header_html or 'href="/app/"' in header_html:
                errors.append("Web App public header must not include Features dropdown or Open Web App CTA")
        if footer_match is None:
            errors.append("Web App shell missing public footer")
        elif 'href="/download"' not in footer_match.group(0) or ">Download<" not in footer_match.group(0):
            errors.append("Web App public footer must include Download link")

    site_headers = (SITE / "_headers").read_text(encoding="utf-8") if (SITE / "_headers").is_file() else ""
    root_hdr = re.search(r"(?m)^/\*\s*\n((?:[ \t]+.*\n?)*)", site_headers)
    if not root_hdr or not re.search(r"(?m)^[ \t]*Cache-Control:[ \t]*no-cache[ \t]*$", root_hdr.group(1)):
        errors.append("web/site/_headers /* must default to Cache-Control: no-cache")
    caddyfile = ROOT / "web" / "Caddyfile"
    if caddyfile.is_file():
        caddy_text = caddyfile.read_text(encoding="utf-8")
        if 'header @site_dynamic Cache-Control "no-cache"' not in caddy_text:
            errors.append('web/Caddyfile must set header @site_dynamic Cache-Control "no-cache"')

    download_parser = pages.get(DOWNLOAD_PAGE)
    if download_parser is not None:
        download_text = DOWNLOAD_PAGE.read_text(encoding="utf-8")
        download_visible = " ".join(download_parser.text_parts + download_parser.customer_text_parts).lower()
        for needle in (
            "windows 11",
            "10 22h2",
            "linux",
            "android",
            "google play",
            "signed apk",
            "download .apk",
            "minisign",
            "vabotham-minisign.pub",
            "not yet authenticode-signed",
        ):
            if needle not in download_visible:
                errors.append(f"/download missing required content: {needle}")
        for forbidden in ("authenticode pending", "coming soon", "debug apk", "app-debug.apk"):
            if forbidden in download_text.lower():
                errors.append(f"/download must not include '{forbidden}'")
        download_links = [raw.strip() for _, _, raw in download_parser.links]
        for href, target in download_parser.main_anchor_targets:
            if href and target != "_blank":
                errors.append(f"/download link must open in a new tab/window: {href}")
        for tag, key, raw in download_parser.links:
            link = raw.strip()
            parts = urlsplit(link)
            if parts.scheme in {"http", "https"} and parts.netloc != "vabotham.com":
                if link not in DOWNLOAD_EXTERNAL_ALLOWLIST:
                    errors.append(f"/download external link not allowed: {link}")
            if tag == "a" and link.lower().endswith(".apk") and link != RELEASE_LATEST_DOWNLOAD + "vabotham-android.apk":
                errors.append(f"/download APK link must use the signed release alias: {link}")
        for required_link in (
            "https://groups.google.com/g/vabotham-app-testers",
            "https://play.google.com/apps/testing/com.vabotham.app",
            "https://github.com/vabotham/VaboTham/releases",
            "https://github.com/vabotham/VaboTham#verifying-downloads",
            "https://github.com/vabotham/VaboTham/blob/main/packaging/windows/README.md",
            "https://github.com/vabotham/VaboTham/blob/main/packaging/linux/README.md",
            "/vabotham-minisign.pub",
        ) + tuple(RELEASE_LATEST_DOWNLOAD + name for name in DOWNLOAD_DIRECT_FILES):
            if required_link not in download_links:
                errors.append(f"/download missing link: {required_link}")
    if homepage_parser is not None:
        homepage_text_all = " ".join(homepage_parser.text_parts + homepage_parser.customer_text_parts).lower()
        for needle in (
            "open source",
            "self-host",
            "windows",
            "linux",
            "android",
            "web",
            "repeating reminders",
            "focus",
            "privacy",
            "no ads",
            "why one app",
            "common questions",
        ):
            if needle not in homepage_text_all:
                errors.append(f"homepage missing required content: {needle}")
        for anchor_id in HOMEPAGE_SECTION_IDS:
            if anchor_id not in homepage_parser.ids:
                errors.append(f"homepage missing section anchor id: #{anchor_id}")
        for required_link in (
            "/app/",
            "/download",
            "/privacy",
            "https://github.com/vabotham/VaboTham",
            "https://github.com/vabotham/VaboTham#self-hosting-the-server",
        ):
            if required_link not in [raw.strip() for _, _, raw in homepage_parser.links]:
                errors.append(f"homepage missing link: {required_link}")
        homepage_img_srcs = ["/" + raw.strip().lstrip("/") for tag, _, raw in homepage_parser.links if tag == "img"]
        for img_src, img_alt in homepage_parser.images:
            norm_src = "/" + img_src.strip().lstrip("/")
            if norm_src in HOMEPAGE_SHOTS and not img_alt.strip():
                errors.append(f"homepage screenshot missing non-empty alt: {img_src}")
        for shot in HOMEPAGE_SHOTS:
            if shot not in homepage_img_srcs:
                errors.append(f"homepage missing real app screenshot: {shot}")
            if not (SITE / shot.lstrip("/")).is_file():
                errors.append(f"homepage screenshot file missing: {shot}")
        for light_shot, dark_shot in HOMEPAGE_THEME_PAIRS:
            if light_shot not in homepage_img_srcs or dark_shot not in homepage_img_srcs:
                errors.append(f"homepage missing light/dark screenshot pair: {light_shot} + {dark_shot}")
        homepage_html = (SITE / "index.html").read_text(encoding="utf-8")
        if "theme-shot-light" not in homepage_html or "theme-shot-dark" not in homepage_html:
            errors.append("homepage missing theme-aware screenshot classes")
    if not VERIFY_PUBLIC_KEY.is_file() or not REPO_PUBLIC_KEY.is_file():
        errors.append("minisign public key must exist in both web/site and tools/release")
    elif VERIFY_PUBLIC_KEY.read_bytes() != REPO_PUBLIC_KEY.read_bytes():
        errors.append("web/site/vabotham-minisign.pub must match tools/release/vabotham-minisign.pub byte-for-byte")
    else:
        key_text = VERIFY_PUBLIC_KEY.read_text(encoding="utf-8")
        key_lines = key_text.strip().splitlines()
        if (
            len(key_lines) < 2
            or not key_lines[0].startswith("untrusted comment: minisign public key")
            or not key_lines[1].startswith(("RW", "RWT"))
        ):
            errors.append("invalid minisign public key format")

    if errors:
        print("SITE CHECK FAILED:", file=sys.stderr)
        for error in errors:
            print(f" - {error}", file=sys.stderr)
        return 1
    print(f"SITE CHECK OK: {len(pages)} HTML pages, legal routes, CSP-safe scripts/styles, internal links, manifest")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
