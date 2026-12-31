#!/usr/bin/env python3
"""Post-cutover smoke checks for the VaboTham backend.

Usage:
  python3 tools/cutover/smoke.py --base-url https://api.vabotham.com
  VABOTHAM_SMOKE_TOKEN='<clerk bearer token>' python3 tools/cutover/smoke.py --base-url ...

The token is optional; when omitted only unauthenticated checks run. The token is never printed.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request


def request(
    base_url: str,
    method: str,
    path: str,
    token: str | None = None,
    body: dict | None = None,
    headers: dict[str, str] | None = None,
) -> tuple[int, dict[str, str], str]:
    req_headers = dict(headers or {})
    if token:
        req_headers["Authorization"] = f"Bearer {token}"
    data = None
    if body is not None:
        data = json.dumps(body, separators=(",", ":")).encode("utf-8")
        req_headers.setdefault("Content-Type", "application/json")
    req = urllib.request.Request(f"{base_url}{path}", data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            return resp.status, {k.lower(): v for k, v in resp.headers.items()}, resp.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        return err.code, {k.lower(): v for k, v in err.headers.items()}, err.read().decode("utf-8")
    except urllib.error.URLError as err:
        return 0, {}, f"network error: {err.reason}"
    except (TimeoutError, OSError) as err:
        return 0, {}, f"network error: {err}"


def check(name: str, ok: bool, detail: str = "") -> bool:
    status = "PASS" if ok else "FAIL"
    print(f"[{status}] {name}{(': ' + detail) if detail else ''}")
    return ok


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--origin", default="https://vabotham.com")
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    token = os.environ.get("VABOTHAM_SMOKE_TOKEN", "").strip() or None
    failures = 0

    status, headers, text = request(base, "GET", "/health")
    try:
        health = json.loads(text)
    except json.JSONDecodeError:
        health = None
    if not check("health 200 status=ok", status == 200 and health == {"status": "ok"}, f"status={status}"):
        failures += 1
    if not check("health json content-type", "application/json" in headers.get("content-type", ""), headers.get("content-type", "")):
        failures += 1
    if not check("health security headers", headers.get("x-content-type-options") == "nosniff" and headers.get("x-frame-options") == "DENY"):
        failures += 1

    status, _, text = request(base, "GET", "/me")
    if not check("unauthenticated /me 401", status == 401 and "missing bearer token" in text, f"status={status}"):
        failures += 1

    status, headers, _ = request(base, "OPTIONS", "/boards", headers={"Origin": args.origin})
    if not check(
        "CORS preflight allowed origin",
        status == 204 and headers.get("access-control-allow-origin") == args.origin,
        f"status={status} allow-origin={headers.get('access-control-allow-origin')}",
    ):
        failures += 1

    status, headers, _ = request(base, "OPTIONS", "/boards", headers={"Origin": "https://evil.example"})
    if not check(
        "CORS preflight disallowed origin",
        status == 204 and "access-control-allow-origin" not in headers,
        f"status={status}",
    ):
        failures += 1

    if token:
        status, _, text = request(base, "GET", "/me", token=token)
        try:
            me = json.loads(text)
        except json.JSONDecodeError:
            me = None
        if not check(
            "authenticated /me 200",
            status == 200 and isinstance(me, dict) and isinstance(me.get("user_id"), str),
            f"status={status}",
        ):
            failures += 1
        status, _, text = request(base, "GET", "/boards?limit=1", token=token)
        try:
            boards = json.loads(text)
        except json.JSONDecodeError:
            boards = None
        if not check(
            "authenticated /boards 200",
            status == 200 and isinstance(boards, dict) and isinstance(boards.get("items"), list),
            f"status={status}",
        ):
            failures += 1
    else:
        print("[SKIP] authenticated /me and /boards (set VABOTHAM_SMOKE_TOKEN)")

    if failures:
        print(f"SMOKE FAILED: {failures} check(s) failed", file=sys.stderr)
        return 1
    print("SMOKE OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
