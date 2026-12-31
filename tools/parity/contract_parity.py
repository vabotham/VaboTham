#!/usr/bin/env python3
"""Black-box contract parity harness for the VaboTham Ktor backend.

Usage:
  python3 tools/parity/contract_parity.py \
      --server-bin server/build/install/server/bin/server \
      --db-url postgresql://postgres@127.0.0.1:5432/parity \
      --baseline tools/parity/baseline.json

The harness starts a mock Clerk JWKS server, generates an RSA key, launches the Ktor
backend with fixed environment variables, runs deterministic API/SSE scenarios, normalizes
dynamic UUIDs/timestamps, and compares the result against the frozen golden transcript.
"""

from __future__ import annotations

import argparse
import base64
import http.server
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ISSUER = "https://clerk.parity.test"
AUDIENCE = "parity-aud"
AZP = "parity-azp"
KID = "parity-kid-1"
UUID_RE = re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
USER_RE = re.compile(r"parity_[a-z_]+_[0-9a-f]{10}")
TS_RE = re.compile(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z")
SELECTED_HEADERS = {
    "content-type",
    "cache-control",
    "retry-after",
    "x-content-type-options",
    "x-frame-options",
    "referrer-policy",
    "access-control-allow-origin",
    "vary",
    "access-control-allow-methods",
    "access-control-allow-headers",
    "x-accel-buffering",
    "connection",
}


def free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def generate_rsa_jwk(tmpdir: Path, kid: str) -> tuple[Path, dict]:
    priv = tmpdir / "rsa.pem"
    subprocess.run(
        ["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", str(priv)],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    text = subprocess.check_output(
        ["openssl", "rsa", "-in", str(priv), "-noout", "-text"],
        stderr=subprocess.DEVNULL,
    ).decode("ascii")
    m_mod = re.search(r"modulus:\s*\n((?:\s+[0-9a-f:]+\s*\n)+)", text)
    if not m_mod:
        raise RuntimeError("Failed to parse RSA modulus from openssl output")
    hex_str = re.sub(r"[^0-9a-f]", "", m_mod.group(1))
    n_bytes = bytes.fromhex(hex_str)
    if n_bytes[0] == 0:
        n_bytes = n_bytes[1:]
    m_exp = re.search(r"publicExponent:\s+(\d+)", text)
    if not m_exp:
        raise RuntimeError("Failed to parse RSA public exponent")
    e_int = int(m_exp.group(1))
    e_bytes = e_int.to_bytes((e_int.bit_length() + 7) // 8, "big")
    jwk = {
        "kty": "RSA",
        "use": "sig",
        "alg": "RS256",
        "kid": kid,
        "n": b64url(n_bytes),
        "e": b64url(e_bytes),
    }
    return priv, {"keys": [jwk]}


class MockJwks:
    def __init__(self, jwks: dict):
        self.body = json.dumps(jwks, separators=(",", ":")).encode("utf-8")
        outer = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):  # noqa: N802
                if self.path == "/.well-known/jwks.json":
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(outer.body)))
                    self.end_headers()
                    self.wfile.write(outer.body)
                else:
                    self.send_response(404)
                    self.end_headers()

            def log_message(self, fmt, *args):  # noqa: A003
                return

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.port}/.well-known/jwks.json"

    def close(self):
        self.server.shutdown()
        self.server.server_close()


DYNAMIC_TIMESTAMP_KEYS = {
    "created_at",
    "updated_at",
    "deleted_at",
    "fired_at",
    "dismissed_at",
}

# Values derived from "now" that are asserted explicitly but normalized in transcripts.
DYNAMIC_INT_KEYS = {
    "today_seconds",
    "active_days",
    "current_streak_days",
    "max_streak_days",
    "total_sessions",
}
DYNAMIC_LIST_KEYS = {
    "heatmap_days",
    "available_years",
}


class Normalizer:
    def __init__(self):
        self.uuid_map: dict[str, str] = {}
        self.user_map: dict[str, str] = {}

    def text(self, value: str) -> str:
        def repl_uuid(match: re.Match) -> str:
            raw = match.group(0).lower()
            if raw not in self.uuid_map:
                self.uuid_map[raw] = f"<uuid:{len(self.uuid_map) + 1}>"
            return self.uuid_map[raw]

        def repl_user(match: re.Match) -> str:
            raw = match.group(0)
            if raw not in self.user_map:
                self.user_map[raw] = f"<user:{len(self.user_map) + 1}>"
            return self.user_map[raw]

        value = UUID_RE.sub(repl_uuid, value)
        return USER_RE.sub(repl_user, value)

    def value(self, value, key: str | None = None):
        if isinstance(value, str):
            out = self.text(value)
            # Only normalize timestamps for now-derived fields; deterministic fixture timestamps
            # (due_at, trigger_at, snoozed_until, etc.) must compare exactly against the baseline.
            if key in DYNAMIC_TIMESTAMP_KEYS:
                out = TS_RE.sub("<ts>", out)
            return out
        if isinstance(value, list):
            if key in DYNAMIC_LIST_KEYS:
                return f"<dynamic:{key}>"
            return [self.value(v, key) for v in value]
        if isinstance(value, dict):
            return {k: self.value(value[k], k) for k in sorted(value)}
        if isinstance(value, int) and not isinstance(value, bool) and key in DYNAMIC_INT_KEYS:
            return "<dynamic:int>"
        return value


class Resp:
    def __init__(self, status: int, headers: dict[str, str], body_text: str):
        self.status = status
        self.headers = headers
        self.body_text = body_text
        try:
            self.json = json.loads(body_text) if body_text else None
        except json.JSONDecodeError:
            self.json = None

    def field(self, *path):
        cur = self.json
        for key in path:
            cur = cur[key]
        return cur


class SseReader:
    def __init__(self, base_url: str, token: str):
        self.base_url = base_url
        self.token = token
        self._lock = threading.Lock()
        self._events: list[tuple[str, str]] = []
        self._lines: list[str] = []
        self.connected = threading.Event()
        self.finished = threading.Event()
        self.headers: dict[str, str] = {}
        self._response = None
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._thread.start()

    def _run(self):
        req = urllib.request.Request(
            f"{self.base_url}/events",
            headers={"Authorization": f"Bearer {self.token}", "Accept": "text/event-stream"},
        )
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                self._response = resp
                self.headers = {k.lower(): v for k, v in resp.headers.items()}
                current_event = ""
                for raw in resp:
                    line = raw.decode("utf-8").rstrip("\r\n")
                    with self._lock:
                        self._lines.append(line)
                    if line == ": connected":
                        self.connected.set()
                    elif line.startswith("event: "):
                        current_event = line[7:]
                    elif line.startswith("data: "):
                        with self._lock:
                            self._events.append((current_event, line[6:]))
                        current_event = ""
        except Exception:
            pass
        finally:
            self.finished.set()

    def clear(self):
        with self._lock:
            self._events.clear()

    def snapshot_events(self) -> list[tuple[str, str]]:
        with self._lock:
            return list(self._events)

    def event_count(self) -> int:
        with self._lock:
            return len(self._events)

    def wait_event(self, needle: str, timeout: float = 5.0) -> bool:
        deadline = time.time() + timeout
        while time.time() < deadline:
            if any(needle in data for _, data in self.snapshot_events()):
                return True
            time.sleep(0.02)
        return False

    def wait_event_count(self, count: int, timeout: float = 5.0) -> bool:
        deadline = time.time() + timeout
        while time.time() < deadline:
            if self.event_count() >= count:
                return True
            time.sleep(0.02)
        return False

    def close(self):
        if self._response is not None:
            try:
                self._response.close()
            except Exception:
                pass
        self._thread.join(timeout=2.0)


class ParityHarness:
    def __init__(self, base_url: str, priv_key: Path):
        self.base = base_url
        self.priv_key = priv_key
        self.norm = Normalizer()
        self.entries: list[dict] = []

    def token(
        self,
        sub: str | None,
        email: str | None = None,
        *,
        issuer: str = ISSUER,
        exp_offset: int = 600,
        nbf_offset: int | None = -10,
        aud=AUDIENCE,
        azp: str | None = AZP,
        alg: str = "RS256",
        kid: str = KID,
        tamper_signature: bool = False,
    ) -> str:
        now = int(time.time())
        header = {"alg": alg, "typ": "JWT", "kid": kid}
        payload: dict = {
            "iss": issuer,
            "exp": now + exp_offset,
        }
        if sub is not None:
            payload["sub"] = sub
        if nbf_offset is not None:
            payload["nbf"] = now + nbf_offset
        if aud is not None:
            payload["aud"] = aud
        if azp is not None:
            payload["azp"] = azp
        if email is not None:
            payload["email"] = email
        h_b64 = b64url(json.dumps(header, separators=(",", ":")).encode())
        p_b64 = b64url(json.dumps(payload, separators=(",", ":")).encode())
        signing_input = f"{h_b64}.{p_b64}".encode("ascii")
        signature = subprocess.check_output(
            ["openssl", "dgst", "-sha256", "-sign", str(self.priv_key)],
            input=signing_input,
            stderr=subprocess.DEVNULL,
        )
        sig_b64 = b64url(signature)
        if tamper_signature:
            # Flip a decoded signature byte (changing the last base64 char can be a no-op because
            # padding bits are ignored by some decoders).
            tampered = bytearray(signature)
            tampered[0] ^= 0x01
            sig_b64 = b64url(bytes(tampered))
        return f"{signing_input.decode()}.{sig_b64}"

    def _norm_headers(
        self,
        headers: dict[str, str],
        status: int | None = None,
        route_not_found: bool = False,
        method: str | None = None,
    ) -> dict[str, str]:
        out = {}
        for key, value in headers.items():
            low = key.lower()
            if low in SELECTED_HEADERS:
                # Retry-After depends on bucket refill timing; scenarios assert its presence/range
                # and the transcript compares a stable placeholder.
                out[low] = "<retry-after>" if low == "retry-after" else value.strip()
        # The frozen golden baseline predates additive security/CORS/cache headers on
        # filter-short-circuited auth/rate-limit/body-cap responses, OPTIONS, and route-404 errors;
        # Ktor adds them, so ignore them in the shared transcript and assert them explicitly below.
        if status in (401, 413, 429) or route_not_found or method == "OPTIONS":
            for key in (
                "cache-control", "x-content-type-options", "x-frame-options", "referrer-policy",
                "access-control-allow-origin", "vary",
            ):
                if method == "OPTIONS" and key in ("access-control-allow-origin", "vary"):
                    continue
                out.pop(key, None)
        # Bodyless 204 responses have no meaningful content-type across HTTP stacks; ignore it.
        if status == 204:
            out.pop("content-type", None)
        return {k: out[k] for k in sorted(out)}

    def request(
        self,
        method: str,
        path: str,
        token: str | None = None,
        body=None,
        headers: dict[str, str] | None = None,
        record: bool = True,
        name: str | None = None,
        raw_body: bytes | None = None,
        timeout: float = 20.0,
        record_request_body: bool = True,
    ) -> Resp:
        req_headers = dict(headers or {})
        if token is not None:
            req_headers["Authorization"] = f"Bearer {token}"
        data = None
        if raw_body is not None:
            data = raw_body
        elif body is not None:
            data = json.dumps(body, separators=(",", ":")).encode("utf-8")
            if not any(k.lower() == "content-type" for k in req_headers):
                req_headers["Content-Type"] = "application/json"
        req = urllib.request.Request(f"{self.base}{path}", data=data, headers=req_headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                status = resp.status
                resp_headers = {k.lower(): v for k, v in resp.headers.items()}
                text = resp.read().decode("utf-8")
        except urllib.error.HTTPError as err:
            status = err.code
            resp_headers = {k.lower(): v for k, v in err.headers.items()}
            text = err.read().decode("utf-8")
        result = Resp(status, resp_headers, text)
        if record:
            entry_name = name or f"{method} {path}"
            parsed = result.json if result.json is not None else self.norm.text(text)
            route_not_found = (
                status == 404
                and isinstance(parsed, dict)
                and isinstance(parsed.get("error"), dict)
                and parsed["error"].get("message") == "route not found"
            )
            self.entries.append(
                {
                    "name": entry_name,
                    "request": {
                        "method": method,
                        "path": self.norm.text(path),
                        "body": self._recorded_request_body(body, raw_body, record_request_body),
                    },
                    "response": {
                        "status": status,
                        "headers": self._norm_headers(resp_headers, status, route_not_found, method),
                        "body": self.norm.value(parsed),
                    },
                }
            )
        return result

    def _recorded_request_body(self, body, raw_body: bytes | None, record_body: bool):
        if raw_body is not None:
            return self.norm.text(raw_body.decode("utf-8", errors="replace")) if record_body else f"<omitted:{len(raw_body)} bytes>"
        if body is None:
            return None
        if not record_body:
            encoded = json.dumps(body, separators=(",", ":")).encode("utf-8")
            return f"<omitted:{len(encoded)} bytes>"
        return self.norm.value(body)

    def record_response(
        self,
        name: str,
        method: str,
        path: str,
        body,
        result: Resp,
        raw_body: bytes | None = None,
    ):
        parsed = result.json if result.json is not None else self.norm.text(result.body_text)
        route_not_found = (
            result.status == 404
            and isinstance(parsed, dict)
            and isinstance(parsed.get("error"), dict)
            and parsed["error"].get("message") == "route not found"
        )
        self.entries.append(
            {
                "name": name,
                "request": {
                    "method": method,
                    "path": self.norm.text(path),
                    "body": self._recorded_request_body(body, raw_body, True),
                },
                "response": {
                    "status": result.status,
                    "headers": self._norm_headers(result.headers, result.status, route_not_found, method),
                    "body": self.norm.value(parsed),
                },
            }
        )

    def expect(self, name: str, condition: bool, detail: str = ""):
        if not condition:
            raise AssertionError(f"assertion failed: {name} {detail}")

    def expect_retry_after(self, name: str, result: Resp):
        value = result.headers.get("retry-after")
        ok = value is not None and value.isdigit() and 1 <= int(value) <= 120
        self.expect(f"{name}_retry_after", ok, f"retry-after={value!r}")

    def expect_ktor_security_headers(self, name: str, result: Resp, expect_cache: bool = True):
        headers = result.headers
        self.expect(f"{name}_nosniff", headers.get("x-content-type-options") == "nosniff", str(headers))
        self.expect(f"{name}_frame_deny", headers.get("x-frame-options") == "DENY", str(headers))
        self.expect(f"{name}_referrer", headers.get("referrer-policy") == "no-referrer", str(headers))
        if expect_cache:
            self.expect(f"{name}_cache_no_store", headers.get("cache-control") == "no-store", str(headers))

    def sse_snapshot(self, name: str, reader: SseReader, headers: dict[str, str] | None = None):
        normalized_events = []
        for event_name, data in reader.snapshot_events():
            try:
                parsed = self.norm.value(json.loads(data))
            except json.JSONDecodeError:
                parsed = self.norm.text(data)
            normalized_events.append({"event": event_name, "data": parsed})
        entry = {"name": name, "sse_events": normalized_events}
        if headers is not None:
            entry["headers"] = self._norm_headers(headers)
        self.entries.append(entry)


def scenario_auth_edge(h: ParityHarness):
    user_a = f"parity_a_{uuid.uuid4().hex[:10]}"
    tok_a = h.token(user_a, f"{user_a}@example.test")
    tok_no_email = h.token(f"parity_noemail_{uuid.uuid4().hex[:10]}", None)

    h.request("GET", "/health", record=True, name="health")
    r = h.request("GET", "/me", record=True, name="me_unauth")
    h.expect("me_unauth_status", r.status == 401)
    h.expect_ktor_security_headers("me_unauth", r)
    r = h.request("GET", "/me", token="opaque_token", record=True, name="me_opaque")
    h.expect("me_opaque_status", r.status == 401)
    r = h.request("GET", "/me", token="a.b", record=True, name="me_malformed")
    h.expect("me_malformed_status", r.status == 401)
    r = h.request("GET", "/me", token=tok_a, record=True, name="me_valid")
    h.expect("me_valid_status", r.status == 200)
    r = h.request("GET", "/me", token=tok_no_email, record=True, name="me_no_email")
    h.expect("me_no_email_status", r.status == 200)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, exp_offset=-100),
        record=True, name="me_expired",
    )
    h.expect("me_expired_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, nbf_offset=100),
        record=True, name="me_not_yet_valid",
    )
    h.expect("me_not_yet_valid_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, issuer="https://evil.example"),
        record=True, name="me_wrong_issuer",
    )
    h.expect("me_wrong_issuer_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, aud="wrong-audience"),
        record=True, name="me_wrong_audience",
    )
    h.expect("me_wrong_audience_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, azp="wrong-azp"),
        record=True, name="me_wrong_azp",
    )
    h.expect("me_wrong_azp_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, alg="none"),
        record=True, name="me_alg_none",
    )
    h.expect("me_alg_none_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, kid="unknown-kid"),
        record=True, name="me_unknown_kid",
    )
    h.expect("me_unknown_kid_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token(user_a, tamper_signature=True),
        record=True, name="me_bad_signature",
    )
    h.expect("me_bad_signature_status", r.status == 401)
    h.expect(
        "me_bad_signature_message",
        r.field("error", "message") == "invalid bearer token",
        str(r.json),
    )
    r = h.request(
        "GET", "/me",
        token=h.token(None),
        record=True, name="me_missing_sub",
    )
    h.expect("me_missing_sub_status", r.status == 401)
    r = h.request(
        "GET", "/me",
        token=h.token("   "),
        record=True, name="me_empty_sub",
    )
    h.expect("me_empty_sub_status", r.status == 401)
    r = h.request(
        "OPTIONS", "/boards",
        headers={"Origin": "http://localhost:1420"},
        record=True, name="options_allowed",
    )
    h.expect("options_allowed_status", r.status == 204)
    h.expect("options_allowed_cors", r.headers.get("access-control-allow-origin") == "http://localhost:1420")
    h.expect_ktor_security_headers("options_allowed", r)
    r = h.request(
        "OPTIONS", "/boards",
        headers={"Origin": "https://evil.example"},
        record=True, name="options_disallowed",
    )
    h.expect("options_disallowed_status", r.status == 204)
    h.expect("options_disallowed_no_cors", "access-control-allow-origin" not in r.headers)
    h.expect_ktor_security_headers("options_disallowed", r)
    r = h.request(
        "GET", "/boards",
        token=tok_a,
        headers={"Origin": "http://localhost:1420"},
        record=True, name="boards_cors_allowed",
    )
    h.expect("boards_cors_allowed_header", r.headers.get("access-control-allow-origin") == "http://localhost:1420")
    h.expect("boards_cors_allowed_vary", r.headers.get("vary") == "Origin")
    r = h.request(
        "GET", "/boards",
        token=tok_a,
        headers={"Origin": "https://evil.example"},
        record=True, name="boards_cors_disallowed",
    )
    h.expect("boards_cors_disallowed_no_header", "access-control-allow-origin" not in r.headers)
    r = h.request("GET", "/does-not-exist", token=tok_a, record=True, name="unknown_route_404")
    h.expect("unknown_route_404_status", r.status == 404)
    h.expect_ktor_security_headers("unknown_route_404", r)


def scenario_crud_validation(h: ParityHarness):
    user_a = f"parity_crud_{uuid.uuid4().hex[:10]}"
    tok_a = h.token(user_a, f"{user_a}@example.test")
    user_b = f"parity_other_{uuid.uuid4().hex[:10]}"
    tok_b = h.token(user_b, f"{user_b}@example.test")

    board = h.request(
        "POST", "/boards", tok_a,
        {"name": "Alpha", "template": "classic_kanban", "theme_accent": "#2563EB"},
        name="board_create",
    )
    board_id = board.field("board", "id")
    lane1 = board.field("lanes", 0, "id")
    lane2 = board.field("lanes", 1, "id")

    h.request("GET", "/boards?limit=1", tok_a, name="boards_page1")
    retro = h.request(
        "POST", "/boards", tok_a,
        {"name": "Retro", "template": "retro_start_stop_continue", "include_sample_cards": True},
        name="board_create_retro_samples",
    )
    h.expect("retro_lanes", [lane["name"] for lane in retro.field("lanes")] == ["Start", "Stop", "Continue"])
    h.expect("retro_samples", len(retro.field("cards")) == 3)
    h.request("GET", "/boards?limit=1", tok_a, name="boards_page1_again")
    page1 = h.request("GET", "/boards?limit=1", tok_a, record=False)
    cursor = page1.field("next_cursor")
    h.request("GET", f"/boards?limit=1&cursor={cursor}", tok_a, name="boards_page2")

    h.request("GET", f"/boards/{board_id}", tok_a, name="board_detail_empty")
    lane = h.request(
        "POST", f"/boards/{board_id}/lanes", tok_a,
        {"name": "Review", "wip_limit": 2, "accent_color": "#DC2626"},
        name="lane_create",
    )
    lane_id = lane.field("id")
    h.request(
        "PATCH", f"/lanes/{lane_id}", tok_a,
        {"wip_limit": None, "is_collapsed": True, "is_done": True},
        name="lane_patch",
    )
    h.request(
        "POST", f"/lanes/{lane_id}/reorder", tok_a,
        {"before_id": lane1, "after_id": lane2},
        name="lane_reorder",
    )

    card = h.request(
        "POST", f"/lanes/{lane1}/cards", tok_a, {"title": "Card One"},
        name="card_create",
    )
    card_id = card.field("card", "id")
    top_card = h.request(
        "POST", f"/lanes/{lane1}/cards", tok_a, {"title": "Top Card", "edge": "top"},
        name="card_create_top",
    )
    top_card_id = top_card.field("card", "id")
    patched_due = h.request(
        "PATCH", f"/cards/{card_id}", tok_a,
        {"description_md": "hello", "due_at": "2026-12-25T15:30:00+05:30"},
        name="card_patch_due",
    )
    h.expect(
        "card_patch_due_utc",
        patched_due.field("card", "due_at") == "2026-12-25T10:00:00Z",
        str(patched_due.json),
    )
    h.request(
        "PATCH", f"/cards/{card_id}", tok_a, {"due_at": None},
        name="card_patch_clear_due",
    )
    detail_after_due = h.request("GET", f"/boards/{board_id}", tok_a, record=False)
    due_card = next(c for c in detail_after_due.json["cards"] if c["card"]["id"] == card_id)
    h.expect("card_due_clear", due_card["card"]["due_at"] is None)

    cl1 = h.request(
        "POST", f"/cards/{card_id}/checklists", tok_a, {"text": "First step"},
        name="checklist_create_1",
    )
    cl1_id = cl1.field("id")
    cl2 = h.request(
        "POST", f"/cards/{card_id}/checklists", tok_a, {"text": "Second step"},
        name="checklist_create_2",
    )
    cl2_id = cl2.field("id")
    h.request(
        "PATCH", f"/checklists/{cl1_id}", tok_a, {"is_done": True},
        name="checklist_patch",
    )
    h.request(
        "POST", f"/checklists/{cl2_id}/reorder", tok_a, {"after_id": cl1_id},
        name="checklist_reorder",
    )

    tag = h.request(
        "POST", f"/boards/{board_id}/tags", tok_a,
        {"name": "urgent", "color": "#DC2626"},
        name="tag_create",
    )
    tag_id = tag.field("id")
    h.request(
        "POST", f"/boards/{board_id}/tags", tok_a,
        {"name": "urgent", "color": "#DC2626"},
        name="tag_duplicate_conflict",
    )
    h.request(
        "PATCH", f"/cards/{card_id}", tok_a,
        {"tag_ids": [tag_id]},
        name="card_patch_tags",
    )
    h.request("GET", f"/cards/{card_id}", tok_a, name="card_get_active")
    h.request("GET", f"/boards/{board_id}", tok_a, name="board_detail_full")

    h.request("PATCH", f"/cards/{card_id}", tok_a, {"is_archived": True}, name="card_archive")
    h.request("GET", f"/cards/{card_id}", tok_a, name="card_get_archived")
    h.request("PATCH", f"/cards/{top_card_id}", tok_a, {"is_archived": True}, name="card_archive_second")
    h.request("GET", f"/boards/{board_id}/archived", tok_a, name="board_archived_list")
    archived_page1 = h.request(
        "GET", f"/boards/{board_id}/archived?limit=1", tok_a, name="board_archived_page1",
    )
    archived_cursor = archived_page1.field("next_cursor")
    h.expect("archived_page1_has_more", archived_cursor is not None)
    h.request(
        "GET", f"/boards/{board_id}/archived?limit=1&cursor={archived_cursor}", tok_a,
        name="board_archived_page2",
    )
    h.request("PATCH", f"/cards/{card_id}", tok_a, {"is_archived": False}, name="card_unarchive")
    h.request("PATCH", f"/cards/{top_card_id}", tok_a, {"is_archived": False}, name="card_unarchive_second")
    h.request(
        "POST", f"/cards/{card_id}/move", tok_a, {"target_lane_id": lane2},
        name="card_move",
    )
    h.request(
        "DELETE", f"/lanes/{lane_id}", tok_a,
        {"mode": "move_cards_to", "target_lane_id": lane1},
        name="lane_delete_move_cards",
    )
    h.request("POST", f"/lanes/{lane_id}/restore", tok_a, name="lane_restore")
    h.request("DELETE", f"/tags/{tag_id}", tok_a, name="tag_delete")
    h.request("GET", f"/boards/{board_id}", tok_a, name="board_detail_after_tag_delete")
    h.request("DELETE", f"/boards/{board_id}", tok_a, name="board_delete")
    h.request("GET", f"/boards/{board_id}", tok_a, name="board_get_deleted_404")
    h.request("POST", f"/boards/{board_id}/restore", tok_a, name="board_restore")

    # Tenant isolation.
    h.request("GET", f"/boards/{board_id}", tok_b, name="tenant_board_404")
    h.request("GET", f"/cards/{card_id}", tok_b, name="tenant_card_404")
    h.request("PATCH", f"/lanes/{lane1}", tok_b, {"name": "X"}, name="tenant_lane_404")
    h.request("GET", f"/boards/{board_id}/archived", tok_b, name="tenant_archived_empty")

    # Validation / edge errors on a fresh user so auth write-burst limits do not affect results.
    user_val = f"parity_val_{uuid.uuid4().hex[:10]}"
    tok_val = h.token(user_val, f"{user_val}@example.test")
    val_board = h.request("POST", "/boards", tok_val, {"name": "Val", "template": "blank"}, record=False)
    val_board_id = val_board.field("board", "id")
    val_lane = h.request("POST", f"/boards/{val_board_id}/lanes", tok_val, {"name": "Lane"}, record=False)
    val_lane_id = val_lane.field("id")
    val_card = h.request("POST", f"/lanes/{val_lane_id}/cards", tok_val, {"title": "Card"}, record=False)
    val_card_id = val_card.field("card", "id")
    h.request("POST", "/boards", tok_val, {"template": "blank"}, name="validation_missing_board_name")
    h.request("POST", "/boards", tok_val, {"name": "   "}, name="validation_empty_board_name")
    h.request("POST", "/boards", tok_val, {"name": "Bad", "theme_accent": "blue"}, name="validation_bad_color")
    h.request(
        "POST", "/boards", tok_val, {"name": "Bad", "theme_accent": "#€€"},
        name="validation_multibyte_color",
    )
    h.request(
        "PATCH", f"/cards/{val_card_id}", tok_val, {"due_at": "2026-12-25 10:00:00"},
        name="validation_bad_timestamp",
    )
    h.request(
        "POST", f"/lanes/{val_lane_id}/reorder", tok_val, {"before_id": "not-a-uuid"},
        name="validation_invalid_neighbor_uuid",
    )
    h.request(
        "POST", f"/lanes/{val_lane_id}/reorder", tok_val, {"before_id": str(uuid.uuid4())},
        name="validation_missing_neighbor_404",
    )
    h.request("POST", f"/cards/{val_card_id}/move", tok_val, {}, name="validation_missing_target_lane")
    h.request("GET", "/boards?cursor=nope", tok_val, name="validation_bad_cursor")
    h.request("GET", f"/boards/{val_board_id}/archived?cursor=nope", tok_val, name="validation_bad_archived_cursor")

    # Idempotency + owner conflict.
    user_c = f"parity_idem_{uuid.uuid4().hex[:10]}"
    tok_c = h.token(user_c, f"{user_c}@example.test")
    client_board_id = str(uuid.uuid4())
    h.request(
        "POST", "/boards", tok_c,
        {"id": client_board_id, "name": "Idem", "template": "classic_kanban"},
        name="idempotent_board_create",
    )
    h.request(
        "POST", "/boards", tok_c,
        {"id": client_board_id, "name": "Idem", "template": "classic_kanban"},
        name="idempotent_board_retry",
    )
    h.request(
        "POST", "/boards", tok_b,
        {"id": client_board_id, "name": "Steal"},
        name="idempotent_foreign_conflict",
    )
    h.request(
        "POST", "/boards", tok_c,
        {"id": "not-a-uuid", "name": "Bad"},
        name="idempotent_invalid_id",
    )

    # Idempotency-Key header path (no body id).
    user_hdr = f"parity_idem_hdr_{uuid.uuid4().hex[:10]}"
    tok_hdr = h.token(user_hdr, f"{user_hdr}@example.test")
    hdr_board_id = str(uuid.uuid4())
    h.request(
        "POST", "/boards", tok_hdr,
        {"name": "Header Idem", "template": "blank"},
        headers={"Idempotency-Key": hdr_board_id},
        name="idempotent_header_board_create",
    )
    h.request(
        "POST", "/boards", tok_hdr,
        {"name": "Header Idem Retry", "template": "blank"},
        headers={"Idempotency-Key": hdr_board_id},
        name="idempotent_header_board_retry",
    )
    h.request(
        "POST", "/boards", tok_b,
        {"name": "Header Steal"},
        headers={"Idempotency-Key": hdr_board_id},
        name="idempotent_header_foreign_conflict",
    )
    h.request(
        "POST", "/boards", tok_hdr,
        {"name": "Bad Header"},
        headers={"Idempotency-Key": "not-a-uuid"},
        name="idempotent_header_invalid",
    )


def scenario_extra_routes(h: ParityHarness):
    user = f"parity_extra_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    board = h.request("POST", "/boards", tok, {"name": "Extra", "template": "blank"}, record=False)
    board_id = board.field("board", "id")
    h.request(
        "PATCH", f"/boards/{board_id}", tok,
        {"name": "Extra Renamed", "theme_accent": "#112233"},
        name="board_patch",
    )
    lane1 = h.request("POST", f"/boards/{board_id}/lanes", tok, {"name": "Lane A"}, record=False)
    lane1_id = lane1.field("id")
    lane2 = h.request("POST", f"/boards/{board_id}/lanes", tok, {"name": "Lane B"}, record=False)
    lane2_id = lane2.field("id")
    lane3 = h.request("POST", f"/boards/{board_id}/lanes", tok, {"name": "Lane C"}, record=False)
    lane3_id = lane3.field("id")

    tag1 = h.request(
        "POST", f"/boards/{board_id}/tags", tok,
        {"name": "alpha", "color": "#111111"},
        name="tag_extra_create_1",
    )
    tag2 = h.request(
        "POST", f"/boards/{board_id}/tags", tok,
        {"name": "beta", "color": "#222222"},
        name="tag_extra_create_2",
    )
    tag2_id = tag2.field("id")
    h.request("GET", f"/boards/{board_id}/tags", tok, name="tags_list")
    h.request(
        "PATCH", f"/tags/{tag2_id}", tok,
        {"name": "beta2", "color": "#333333"},
        name="tag_patch",
    )
    h.request("GET", f"/boards/{board_id}/tags", tok, name="tags_list_after_patch")

    card = h.request(
        "POST", f"/lanes/{lane1_id}/cards", tok, {"title": "Extra Card"},
        name="card_extra_create",
    )
    card_id = card.field("card", "id")
    checklist = h.request(
        "POST", f"/cards/{card_id}/checklists", tok, {"text": "Remove me"},
        name="checklist_extra_create",
    )
    checklist_id = checklist.field("id")
    h.request("DELETE", f"/checklists/{checklist_id}", tok, name="checklist_delete")
    h.request("DELETE", f"/cards/{card_id}", tok, name="card_delete")
    h.request("GET", f"/boards/{board_id}", tok, name="board_detail_after_card_delete")
    h.request("POST", f"/cards/{card_id}/restore", tok, name="card_restore")
    h.request("GET", f"/boards/{board_id}", tok, name="board_detail_after_card_restore")

    move_card = h.request(
        "POST", f"/lanes/{lane1_id}/cards", tok, {"title": "Move Me"},
        record=False,
    )
    move_card_id = move_card.field("card", "id")
    h.request(
        "DELETE", f"/lanes/{lane1_id}", tok,
        {"mode": "move_cards_to", "target_lane_id": lane2_id},
        name="lane_delete_with_cards_move",
    )
    after_move = h.request("GET", f"/boards/{board_id}", tok, name="board_detail_after_lane_move_delete")
    moved = next(c for c in after_move.json["cards"] if c["card"]["id"] == move_card_id)
    h.expect("lane_move_moved_card", moved["card"]["lane_id"] == lane2_id, str(moved))

    delete_card = h.request(
        "POST", f"/lanes/{lane3_id}/cards", tok, {"title": "Delete With Lane"},
        record=False,
    )
    delete_card_id = delete_card.field("card", "id")
    h.request(
        "DELETE", f"/lanes/{lane3_id}", tok,
        {"mode": "delete_cards"},
        name="lane_delete_with_cards_delete",
    )
    after_delete = h.request("GET", f"/boards/{board_id}", tok, name="board_detail_after_lane_delete_cards")
    h.expect(
        "lane_delete_cards_removed",
        all(c["card"]["id"] != delete_card_id for c in after_delete.json["cards"]),
    )


def scenario_body_caps(h: ParityHarness):
    user = f"parity_cap_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    global_body = b'{"name":"' + b"x" * 262144 + b'"}'
    r = h.request(
        "POST", "/boards", tok,
        raw_body=global_body,
        headers={"Content-Type": "application/json"},
        name="body_cap_global_413",
        record_request_body=False,
    )
    h.expect("body_cap_global_status", r.status == 413, f"status={r.status}")
    h.expect("body_cap_global_message", r.field("error", "message") == "request body exceeds maximum allowed size")
    h.expect_ktor_security_headers("body_cap_global_413", r)

    import_body = b'{"name":"' + b"x" * (2 * 1024 * 1024) + b'"}'
    r = h.request(
        "POST", "/import/trello", tok,
        raw_body=import_body,
        headers={"Content-Type": "application/json"},
        record=False,
        timeout=30.0,
    )
    h.expect("body_cap_import_status", r.status == 413, f"status={r.status}")
    # The body cap is enforced before route handling and returns the JSON error envelope.
    h.expect(
        "body_cap_import_json_envelope",
        isinstance(r.json, dict)
        and r.json.get("error", {}).get("code") == "payload_too_large"
        and r.json.get("error", {}).get("message") == "Trello JSON export exceeds 2 MiB limit",
        f"status={r.status} body={r.body_text[:300]!r}",
    )


def scenario_reminders(h: ParityHarness):
    user = f"parity_rem_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    board = h.request("POST", "/boards", tok, {"name": "Rem", "template": "blank"}, record=False)
    board_id = board.field("board", "id")
    lane = h.request("POST", f"/boards/{board_id}/lanes", tok, {"name": "Lane"}, record=False)
    lane_id = lane.field("id")
    card = h.request("POST", f"/lanes/{lane_id}/cards", tok, {"title": "Rem Card"}, record=False)
    card_id = card.field("card", "id")

    reminder = h.request(
        "POST", f"/cards/{card_id}/reminders", tok,
        {
            "kind": "bogus",
            "trigger_at": "2026-12-26T15:30:00+05:30",
            "repeat_rule": "bogus",
            "tz_offset_minutes": 2000,
        },
        name="reminder_create",
    )
    rem_id = reminder.field("id")
    h.expect("reminder_trigger_utc", reminder.field("trigger_at") == "2026-12-26T10:00:00Z")
    h.request("GET", "/reminders", tok, name="reminders_list")
    h.request("GET", f"/cards/{card_id}/reminders", tok, name="card_reminders_list")
    snoozed = h.request(
        "POST", f"/reminders/{rem_id}/snooze", tok,
        {"snoozed_until": "2026-12-26T16:00:00+05:30"},
        name="reminder_snooze",
    )
    h.expect("reminder_snoozed_utc", snoozed.field("snoozed_until") == "2026-12-26T10:30:00Z", str(snoozed.json))
    fired = h.request("POST", f"/reminders/{rem_id}/fire", tok, name="reminder_fire")
    h.expect("reminder_fired_non_null", fired.field("fired_at") is not None, str(fired.json))
    dismissed = h.request("POST", f"/reminders/{rem_id}/dismiss", tok, name="reminder_dismiss")
    h.expect("reminder_dismissed_non_null", dismissed.field("dismissed_at") is not None, str(dismissed.json))
    h.expect("reminder_dismissed_keeps_fired", dismissed.field("fired_at") == fired.field("fired_at"))
    h.request("GET", "/reminders", tok, name="reminders_after_dismiss")
    h.request("DELETE", f"/reminders/{rem_id}", tok, name="reminder_delete")

    repeating = h.request(
        "POST", f"/cards/{card_id}/reminders", tok,
        {
            "trigger_at": "2099-01-01T02:00:00Z",
            "repeat_rule": "daily",
            "tz_offset_minutes": 420,
        },
        name="repeating_reminder_create",
    )
    repeating_id = repeating.field("id")
    advanced = h.request("POST", f"/reminders/{repeating_id}/dismiss", tok, name="repeating_reminder_dismiss")
    h.expect("repeat_dismissed_null", advanced.field("dismissed_at") is None)
    h.expect(
        "repeat_advanced_next_day",
        advanced.field("trigger_at") == "2099-01-02T02:00:00Z",
        str(advanced.json),
    )
    h.request("DELETE", f"/reminders/{repeating_id}", tok, name="repeating_reminder_delete")

    h.request("POST", f"/cards/{card_id}/reminders", tok, {"kind": "custom"}, name="reminder_missing_trigger")
    h.request("POST", f"/cards/{card_id}/reminders", tok, {"trigger_at": "not-a-date"}, name="reminder_bad_trigger")
    h.request(
        "POST", "/reminders/not-a-uuid/snooze", tok, {"snoozed_until": "2026-12-26T11:00:00Z"},
        name="reminder_bad_id_snooze",
    )
    h.request("POST", f"/reminders/{repeating_id}/snooze", tok, {}, name="reminder_missing_snoozed_until")


def scenario_trello(h: ParityHarness):
    user = f"parity_trello_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    other = f"parity_trello_other_{uuid.uuid4().hex[:10]}"
    other_tok = h.token(other, f"{other}@example.test")

    trello = {
        "name": "Original Name",
        "labels": [
            {"id": "lab1", "name": "Bug", "color": "red_dark"},
            {"id": "lab2", "name": "bug", "color": "blue"},
        ],
        "lists": [
            {"id": "list1", "name": "Todo", "pos": 1},
            {"id": "list3", "name": "Done", "pos": 3},
            {"id": "list2", "name": "Closed", "closed": True, "pos": 2},
        ],
        "cards": [
            {
                "id": "card1", "name": "Imported Card", "idList": "list1", "desc": "details", "pos": 2,
                "due": "2026-12-25T15:30:00+05:30", "dueReminder": 10,
                "idLabels": ["lab1", "lab2", "unknown"],
            },
            {"id": "card2", "name": "Archived Card", "idList": "list1", "closed": True, "pos": 1},
            {
                "id": "card3", "name": "Done Card", "idList": "list3", "pos": 1,
                "due": "2026-12-25T10:00:00Z", "dueReminder": 10,
            },
            {
                "id": "card4", "name": "Complete Card", "idList": "list1", "pos": 3,
                "due": "2026-12-25T10:00:00Z", "dueComplete": True, "dueReminder": 10,
            },
        ],
        "checklists": [
            {
                "id": "cl1", "idCard": "card1", "pos": 1,
                "checkItems": [
                    {"name": "Step B", "state": "complete", "pos": 2},
                    {"name": "Step A", "state": "incomplete", "pos": 1},
                    {"name": "  ", "state": "incomplete", "pos": 3},
                ],
            }
        ],
        "prefs": {"background": "blue"},
    }
    board_id = str(uuid.uuid4())
    wrapper = {
        "id": board_id,
        "trello_board": trello,
        "name": "Imported Board",
        "include_archived": True,
    }
    imported = h.request("POST", "/import/trello", tok, wrapper, name="trello_import_wrapped")
    card1_id = next(card["card"]["id"] for card in imported.field("cards") if card["card"]["title"] == "Imported Card")
    h.expect("trello_due_utc", next(card["card"]["due_at"] for card in imported.field("cards") if card["card"]["title"] == "Imported Card") == "2026-12-25T10:00:00Z")
    h.expect(
        "trello_done_card_due",
        next(card["card"]["due_at"] for card in imported.field("cards") if card["card"]["title"] == "Done Card") == "2026-12-25T10:00:00Z",
    )
    h.expect(
        "trello_complete_card_due",
        next(card["card"]["due_at"] for card in imported.field("cards") if card["card"]["title"] == "Complete Card") == "2026-12-25T10:00:00Z",
    )
    h.expect("trello_summary", imported.field("import_summary") == {
        "lanes": 2, "cards": 3, "archived_cards": 1, "tags": 1, "checklist_items": 2, "reminders": 1,
    })
    h.request("GET", f"/boards/{board_id}", tok, name="trello_board_detail")
    h.request("GET", f"/boards/{board_id}/archived", tok, name="trello_board_archived")
    trello_reminders = h.request("GET", f"/cards/{card1_id}/reminders", tok, name="trello_card_reminders")
    h.expect(
        "trello_reminder_trigger_utc",
        trello_reminders.field(0, "trigger_at") == "2026-12-25T09:50:00Z",
        str(trello_reminders.json),
    )
    h.request("POST", "/import/trello", tok, wrapper, name="trello_import_retry_200")
    h.request("POST", "/import/trello", other_tok, wrapper, name="trello_import_foreign_409")

    raw = {
        "name": "Raw Board",
        "prefs": {"background": "purple"},
        "labels": [{"id": "l1", "name": "Label", "color": "green_light"}],
        "lists": [{"id": "raw-list", "name": "Only", "pos": 1}],
        "cards": [
            {"id": "raw-c1", "name": "Active", "idList": "raw-list", "pos": 1},
            {"id": "raw-c2", "name": "Closed", "idList": "raw-list", "closed": True, "pos": 2},
        ],
    }
    h.request("POST", "/import/trello", tok, raw, name="trello_import_raw")
    utf8_trello = {
        "name": "😀" * 31,
        "lists": [{"id": "u-l", "name": "€" * 41, "pos": 1}],
        "cards": [{"id": "u-c", "name": "😀" * 51, "idList": "u-l", "pos": 1, "desc": "😀" * 5001}],
        "checklists": [{
            "id": "u-cl", "idCard": "u-c", "pos": 1,
            "checkItems": [{"name": "€" * 101, "pos": 1}],
        }],
    }
    utf8_import = h.request("POST", "/import/trello", tok, utf8_trello, name="trello_import_utf8")
    h.expect("trello_utf8_board", utf8_import.field("board", "name") == "😀" * 30)
    h.expect("trello_utf8_title", utf8_import.field("cards", 0, "card", "title") == "😀" * 50)

    h.request("POST", "/import/trello", tok, {"trello_board": "x"}, name="trello_invalid_wrapper")
    h.request(
        "POST", "/import/trello", tok,
        {"name": "x", "lists": [{"id": "l1", "name": "L"}], "cards": [{"id": "c1", "name": "C", "idList": "l1", "due": "bad"}]},
        name="trello_invalid_due",
    )
    h.request(
        "POST", "/import/trello", tok,
        {"name": "x", "lists": [{"id": "l1", "name": "L"}], "cards": [{"id": "c1", "name": "C", "idList": "l1", "due": "2026-12-25T10:00:00Z", "dueReminder": 10.5}]},
        name="trello_invalid_due_reminder",
    )
    many_lists = [{"id": f"l{i}", "name": f"L{i}"} for i in range(1, 32)]
    h.request(
        "POST", "/import/trello", tok,
        {"name": "Many Lists", "lists": many_lists, "cards": []},
        name="trello_quota_lanes",
    )
    h.request(
        "POST", "/import/trello", tok, {},
        headers={"Content-Type": "text/plain"},
        raw_body=b"{}",
        name="trello_wrong_content_type",
    )
    h.request("POST", "/import/trello", tok, raw_body=b"", headers={"Content-Type": "application/json"}, name="trello_empty_body")
    h.request("POST", "/import/trello", tok, raw_body=b'{"name":', headers={"Content-Type": "application/json"}, name="trello_malformed_json")


def scenario_quotas_rates(h: ParityHarness):
    # Board quota (25) + existing id retry 200.
    user_bq = f"parity_bq_{uuid.uuid4().hex[:10]}"
    tok_bq = h.token(user_bq, f"{user_bq}@example.test")
    existing_id = str(uuid.uuid4())
    h.request("POST", "/boards", tok_bq, {"id": existing_id, "name": "Seed", "template": "blank"}, record=False)
    for i in range(24):
        h.request("POST", "/boards", tok_bq, {"name": f"Seed {i}", "template": "blank"}, record=False)
    h.request("POST", "/boards", tok_bq, {"name": "Over"}, name="quota_board_26th")
    h.request(
        "POST", "/boards", tok_bq,
        {"id": existing_id, "name": "Retry", "template": "blank"},
        name="quota_board_existing_retry",
    )

    # Lane quota (30): seed via Trello import (one write) to stay within auth write burst.
    user_lq = f"parity_lq_{uuid.uuid4().hex[:10]}"
    tok_lq = h.token(user_lq, f"{user_lq}@example.test")
    import_lanes = h.request(
        "POST", "/import/trello", tok_lq,
        {"name": "LaneQuota", "lists": [{"id": f"l{i}", "name": f"L{i}"} for i in range(30)], "cards": []},
        record=False,
    )
    board_id = import_lanes.field("board", "id")
    first_lane_id = import_lanes.field("lanes", 0, "id")
    h.request("POST", f"/boards/{board_id}/lanes", tok_lq, {"name": "Over"}, name="quota_lane_31st")
    h.request(
        "POST", f"/boards/{board_id}/lanes", tok_lq,
        {"id": first_lane_id, "name": "Retry"},
        name="quota_lane_existing_retry",
    )

    # Card quota (500), checklist quota (100), tag quota (200) seeded via one Trello import each.
    user_cq = f"parity_cq_{uuid.uuid4().hex[:10]}"
    tok_cq = h.token(user_cq, f"{user_cq}@example.test")
    cards_500 = [
        {"id": f"c{i}", "name": f"C{i}", "idList": "l", "pos": i}
        for i in range(500)
    ]
    import_cards = h.request(
        "POST", "/import/trello", tok_cq,
        {"name": "CardQuota", "lists": [{"id": "l", "name": "L"}], "cards": cards_500},
        record=False,
    )
    card_board_id = import_cards.field("board", "id")
    card_lane_id = import_cards.field("lanes", 0, "id")
    existing_card_id = import_cards.field("cards", 0, "card", "id")
    h.request("POST", f"/lanes/{card_lane_id}/cards", tok_cq, {"title": "Over"}, name="quota_card_501st")
    h.request(
        "POST", f"/lanes/{card_lane_id}/cards", tok_cq,
        {"id": existing_card_id, "title": "Retry"},
        name="quota_card_existing_retry",
    )

    user_clq = f"parity_clq_{uuid.uuid4().hex[:10]}"
    tok_clq = h.token(user_clq, f"{user_clq}@example.test")
    items_100 = [{"name": f"Item {i}", "pos": i} for i in range(100)]
    import_checklists = h.request(
        "POST", "/import/trello", tok_clq,
        {
            "name": "ChecklistQuota",
            "lists": [{"id": "l", "name": "L"}],
            "cards": [{"id": "c", "name": "C", "idList": "l"}],
            "checklists": [{"id": "cl", "idCard": "c", "pos": 1, "checkItems": items_100}],
        },
        record=False,
    )
    checklist_card_id = import_checklists.field("cards", 0, "card", "id")
    existing_checklist_id = import_checklists.field("cards", 0, "checklist_items", 0, "id")
    h.request(
        "POST", f"/cards/{checklist_card_id}/checklists", tok_clq,
        {"text": "Over"},
        name="quota_checklist_101st",
    )
    h.request(
        "POST", f"/cards/{checklist_card_id}/checklists", tok_clq,
        {"id": existing_checklist_id, "text": "Retry"},
        name="quota_checklist_existing_retry",
    )

    labels_200 = [{"id": f"t{i}", "name": f"Tag {i}", "color": "red"} for i in range(200)]
    import_tags = h.request(
        "POST", "/import/trello", tok_clq,
        {"name": "TagQuota", "lists": [], "cards": [], "labels": labels_200},
        record=False,
    )
    tag_board_id = import_tags.field("board", "id")
    existing_tag_id = import_tags.field("tags", 0, "id")
    h.request(
        "POST", f"/boards/{tag_board_id}/tags", tok_clq,
        {"name": "Over", "color": "#112233"},
        name="quota_tag_201st",
    )
    h.request(
        "POST", f"/boards/{tag_board_id}/tags", tok_clq,
        {"id": existing_tag_id, "name": "Retry", "color": "#112233"},
        name="quota_tag_existing_retry",
    )

    # Rate limits: write burst 30, read burst 60, unauth failure burst 20.
    # Loop until the first 429 to avoid timing-dependent refill flakiness.
    user_rl = f"parity_rl_{uuid.uuid4().hex[:10]}"
    tok_rl = h.token(user_rl, f"{user_rl}@example.test")
    rl_board = str(uuid.uuid4())
    limited_write = None
    for _ in range(200):
        resp = h.request("PATCH", f"/boards/{rl_board}", tok_rl, {"name": "x"}, record=False)
        if resp.status == 429:
            limited_write = resp
            break
    h.expect("rate_limit_write_observed", limited_write is not None)
    h.expect_retry_after("rate_limit_write_limited", limited_write)
    h.expect_ktor_security_headers("rate_limit_write_limited", limited_write)
    h.record_response(
        "rate_limit_write_limited", "PATCH", f"/boards/{rl_board}", {"name": "x"}, limited_write,
    )
    h.request("GET", "/boards", tok_rl, name="rate_limit_read_after_write")
    other_user = f"parity_rl_other_{uuid.uuid4().hex[:10]}"
    other_tok = h.token(other_user, f"{other_user}@example.test")
    h.request("PATCH", f"/boards/{rl_board}", other_tok, {"name": "x"}, name="rate_limit_other_user_isolated")

    xff_ip = "203.0.113.55"
    limited_unauth = None
    for _ in range(200):
        resp = h.request("GET", "/me", headers={"X-Forwarded-For": xff_ip}, record=False)
        if resp.status == 429:
            limited_unauth = resp
            break
    h.expect("rate_limit_unauth_observed", limited_unauth is not None)
    h.expect_retry_after("rate_limit_unauth_limited", limited_unauth)
    h.expect_ktor_security_headers("rate_limit_unauth_limited", limited_unauth)
    h.record_response("rate_limit_unauth_limited", "GET", "/me", None, limited_unauth)
    h.request(
        "GET", "/me",
        headers={"X-Forwarded-For": "203.0.113.55, 203.0.113.56"},
        name="rate_limit_spoof_rightmost_hop",
    )


def scenario_sse(h: ParityHarness):
    user_a = f"parity_sse_a_{uuid.uuid4().hex[:10]}"
    user_b = f"parity_sse_b_{uuid.uuid4().hex[:10]}"
    tok_a = h.token(user_a, f"{user_a}@example.test")
    tok_b = h.token(user_b, f"{user_b}@example.test")
    reader_a = SseReader(h.base, tok_a)
    reader_b = SseReader(h.base, tok_b)
    try:
        h.expect("sse_a_connected", reader_a.connected.wait(5))
        h.expect("sse_b_connected", reader_b.connected.wait(5))
        h.sse_snapshot("sse_headers_a", reader_a, reader_a.headers)

        board_a = h.request("POST", "/boards", tok_a, {"name": "SSE A", "template": "blank"}, record=False)
        board_a_id = board_a.field("board", "id")
        h.expect("sse_a_event_received", reader_a.wait_event(board_a_id))

        board_b = h.request("POST", "/boards", tok_b, {"name": "SSE B", "template": "blank"}, record=False)
        board_b_id = board_b.field("board", "id")
        h.expect("sse_b_event_received", reader_b.wait_event(board_b_id))
        # Waiting for each user's own event ensures any cross-user leak queued earlier would also
        # have been delivered before these snapshots.
        h.sse_snapshot("sse_events_after_a", reader_a)
        h.sse_snapshot("sse_events_after_b", reader_b)
        h.expect("sse_b_no_leak", all(board_b_id in data for _, data in reader_b.snapshot_events()))
        h.expect("sse_a_no_leak_b", all(board_a_id in data for _, data in reader_a.snapshot_events()))

        lane = h.request("POST", f"/boards/{board_a_id}/lanes", tok_a, {"name": "Lane"}, record=False)
        lane_id = lane.field("id")
        card = h.request("POST", f"/lanes/{lane_id}/cards", tok_a, {"title": "Tx Card"}, record=False)
        card_id = card.field("card", "id")
        h.expect("sse_card_created_event", reader_a.wait_event('"entity":"card"'))
        reader_a.clear()
        reader_b.clear()

        bad_patch = h.request(
            "PATCH", f"/cards/{card_id}", tok_a,
            {"title": "Rollback", "tag_ids": ["not-a-uuid"]},
            record=True, name="sse_rollback_patch",
        )
        h.expect("sse_rollback_status", bad_patch.status == 400)
        state_after_rollback = h.request("GET", f"/boards/{board_a_id}", tok_a, record=False)
        rollback_card = next(c for c in state_after_rollback.json["cards"] if c["card"]["id"] == card_id)
        h.expect("sse_rollback_db_title", rollback_card["card"]["title"] == "Tx Card", str(rollback_card))
        h.expect("sse_rollback_db_tags", rollback_card["tag_ids"] == [], str(rollback_card))

        # A valid board write publishes a board event. If the rolled-back card PATCH had emitted an
        # event, it would be queued before this board event on the same user's stream.
        h.request("PATCH", f"/boards/{board_a_id}", tok_a, {"name": "SSE A Updated"}, record=False)
        h.expect("sse_board_updated_event", reader_a.wait_event('"entity":"board"'))
        after_board = reader_a.snapshot_events()
        h.sse_snapshot("sse_events_after_rollback_and_board_patch", reader_a)
        h.expect(
            "sse_rollback_no_card_event",
            len(after_board) == 1 and all('"entity":"board"' in data for _, data in after_board),
            str(after_board),
        )

        h.request("PATCH", f"/cards/{card_id}", tok_a, {"title": "After Rollback"}, record=False)
        h.expect("sse_card_updated_event", reader_a.wait_event('"entity":"card"'))
        h.expect("sse_two_events", reader_a.wait_event_count(2))
        h.sse_snapshot("sse_events_after_valid_card_patch", reader_a)
        h.expect("sse_card_event_count", reader_a.event_count() == 2, str(reader_a.snapshot_events()))
    finally:
        reader_a.close()
        reader_b.close()


def scenario_sse_rate_limit(h: ParityHarness):
    user = f"parity_sse_rl_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    readers = [SseReader(h.base, tok) for _ in range(5)]
    try:
        for i, reader in enumerate(readers):
            h.expect(f"sse_rl_connected_{i}", reader.connected.wait(5))
        limited = h.request(
            "GET", "/events", tok,
            name="sse_rate_limit_6th",
            timeout=5.0,
        )
        h.expect("sse_rate_limit_429", limited.status == 429, f"status={limited.status}")
        h.expect("sse_rate_limit_code", limited.field("error", "code") == "rate_limited")
        h.expect_retry_after("sse_rate_limit_6th", limited)
        h.expect_ktor_security_headers("sse_rate_limit_6th", limited, expect_cache=False)
    finally:
        for reader in readers:
            reader.close()



def scenario_extended(h: ParityHarness):
    user = f"parity_phasefour_{uuid.uuid4().hex[:10]}"
    tok = h.token(user, f"{user}@example.test")
    board = h.request(
        "POST", "/boards", tok,
        {"name": "Extended", "template": "classic_kanban", "include_sample_cards": True},
        name="extended_board_create_samples",
    )
    board_id = board.field("board", "id")
    top_board = board.field("board")
    h.expect("extended_board_sync_rev", isinstance(top_board.get("sync_rev"), int) and top_board["sync_rev"] >= 1)
    lanes = board.field("lanes")
    h.expect("extended_template_prefixes", lanes[0]["icon_value"] == "inbox" and lanes[1]["icon_value"] == "play" and lanes[2]["icon_value"] == "check-circle")
    h.expect("extended_sample_emojis", any(c["card"]["title"].startswith("🚀") for c in board.field("cards")))

    localized_es = h.request(
        "POST", "/boards", tok,
        {"name": "Plantilla", "template": "classic_kanban", "include_sample_cards": True},
        headers={"Accept-Language": "es-MX,es;q=0.9,en;q=0.5"},
        record=False,
    )
    h.expect(
        "localized_starter_lanes",
        [lane["name"] for lane in localized_es.field("lanes")] == ["Por hacer", "En curso", "Hecho"],
    )
    h.expect(
        "localized_starter_samples",
        localized_es.field("cards", 0, "card", "title").startswith("🚀")
        and "En curso" in localized_es.field("cards", 0, "card", "title"),
    )
    fallback_en = h.request(
        "POST", "/boards", tok,
        {"name": "Fallback", "template": "classic_kanban"},
        headers={"Accept-Language": "de-DE, zh-TW;q=0.8"},
        record=False,
    )
    h.expect(
        "localized_starter_fallback",
        [lane["name"] for lane in fallback_en.field("lanes")] == ["To Do", "In Progress", "Done"],
    )

    initial_rev = board.field("board", "sync_rev")
    lane = h.request(
        "POST", f"/boards/{board_id}/lanes", tok,
        {"name": "Focus Lane", "prefix_mode": "icon", "icon_kind": "emoji", "icon_value": "🎯"},
        name="extended_lane_icon_create",
    )
    lane_id = lane.field("id")
    h.expect("extended_lane_icon_created", lane.field("prefix_mode") == "icon" and lane.field("icon_value") == "🎯")
    h.request(
        "POST", f"/boards/{board_id}/lanes", tok,
        {"name": "Bad Prefix", "prefix_mode": "image"},
        name="extended_lane_prefix_invalid",
    )
    patched_lane = h.request(
        "PATCH", f"/lanes/{lane_id}", tok,
        {"prefix_mode": "color"},
        name="extended_lane_prefix_patch_color",
    )
    h.expect("extended_lane_prefix_color_clears_icons", patched_lane.field("prefix_mode") == "color" and patched_lane.field("icon_kind") is None)

    card = h.request("POST", f"/lanes/{lane_id}/cards", tok, {"title": "Focus Card"}, record=False)
    card_id = card.field("card", "id")
    changes = h.request("GET", f"/boards/{board_id}/changes?since={initial_rev}", tok, name="extended_board_changes")
    h.expect("extended_changes_has_lane_and_card", any(l["id"] == lane_id for l in changes.field("lanes")) and any(c["card"]["id"] == card_id for c in changes.field("cards")))
    h.expect("extended_changes_not_resync", changes.field("resync_required") is False)

    session = h.request(
        "POST", f"/cards/{card_id}/focus-sessions", tok,
        {
            "started_at": "2026-12-25T18:30:00Z",
            "ended_at": "2026-12-25T19:00:00Z",
            "planned_seconds": 1800,
            "focused_seconds": 1800,
            "status": "completed",
        },
        name="extended_focus_session_create",
    )
    session_id = session.field("id")
    h.expect("extended_focus_session_created", session.field("focused_seconds") == 1800 and session.field("card_title") == "Focus Card")
    retry = h.request(
        "POST", f"/cards/{card_id}/focus-sessions", tok,
        {
            "id": session_id,
            "started_at": "2026-12-25T18:30:00Z",
            "ended_at": "2026-12-25T19:00:00Z",
            "planned_seconds": 1800,
            "focused_seconds": 1800,
            "status": "completed",
        },
        name="extended_focus_session_retry",
    )
    h.expect("extended_focus_session_idempotent", retry.status == 200)
    stats = h.request(
        "GET",
        f"/focus-stats?board_id={board_id}&from=2026-12-25T00:00:00Z&to=2026-12-27T00:00:00Z&tz_offset_minutes=330",
        tok,
        name="extended_focus_stats",
    )
    h.expect(
        "extended_focus_stats_local_day_bucket",
        any(d["date"] == "2026-12-26" and d["total_seconds"] == 1800 for d in stats.field("days")),
        str(stats.json),
    )
    h.expect(
        "extended_focus_stats_breakdown",
        isinstance(stats.field("heatmap_days"), list)
        and len(stats.field("heatmap_days")) >= 1
        and stats.field("hourly_seconds", 0) == 1800
        and len(stats.field("boards")) == 1
        and len(stats.field("outcomes")) == 3,
        str(stats.json),
    )
    heat_2026 = h.request(
        "GET",
        f"/focus-stats?board_id={board_id}&from=2026-12-25T00:00:00Z&to=2026-12-27T00:00:00Z&tz_offset_minutes=330&heatmap_year=2026",
        tok,
        record=False,
    )
    h.expect(
        "extended_focus_stats_heatmap_2026",
        heat_2026.field("heatmap_year") == 2026
        and heat_2026.field("active_days") == 1
        and heat_2026.field("max_streak_days") == 1
        and heat_2026.field("total_sessions") == 1
        and any(
            d["date"] == "2026-12-26" and d["total_seconds"] == 1800 and d["session_count"] == 1
            for d in heat_2026.field("heatmap_days")
        ),
        str(heat_2026.json),
    )
    h.request("GET", f"/focus-sessions?board_id={board_id}&limit=1", tok, name="extended_focus_sessions_list")
    h.request("DELETE", f"/focus-sessions/{session_id}", tok, name="extended_focus_session_delete")

    telemetry = h.request(
        "POST", "/telemetry/errors", tok,
        {
            "events": [
                {
                    "platform": "android",
                    "app_version": "0.1.1",
                    "os_version": "Android 15",
                    "severity": "warn",
                    "error_code": "OfflineCache",
                    "tag": "sync",
                    "message": "Extended telemetry test",
                    "stack_top": "kotlin.Exception: ignored",
                    "request_id": "req-extended",
                    "fingerprint": "extended-fp",
                    "occurred_at_utc": "2026-12-25T01:00:00Z",
                    "unexpected_field": "stripped",
                },
            ],
        },
        headers={"X-Client-Platform": "android", "X-App-Version": "0.1.1"},
        name="extended_telemetry_errors",
    )
    h.expect("extended_telemetry_accepted", telemetry.status == 202 and telemetry.field("accepted") == 1)
    feedback = h.request(
        "POST", "/feedback", tok,
        {"category": "idea", "message": "Extended feedback test", "include_diagnostics": True, "diagnostics": "platform=android"},
        name="extended_feedback",
    )
    h.expect("extended_feedback_accepted", feedback.status == 202 and feedback.field("ok") is True)

    metrics_token = "parity-metrics-token"
    metrics = h.request("GET", "/metrics", metrics_token, record=False)
    h.expect("extended_metrics_ok", metrics.status == 200, str(metrics.json))
    h.expect("extended_metrics_fields", all(k in metrics.json for k in ("requests", "latency_p95_ms", "db_pool_active", "active_sse_streams")))
    clerk_metrics = h.request("GET", "/metrics", tok, record=False)
    h.expect("extended_metrics_rejects_user_jwt", clerk_metrics.status == 401)
    unauth_metrics = h.request("GET", "/metrics", None, record=False)
    h.expect("extended_metrics_requires_auth", unauth_metrics.status == 401)


def run_scenarios(h: ParityHarness):
    scenario_auth_edge(h)
    scenario_crud_validation(h)
    scenario_extra_routes(h)
    scenario_body_caps(h)
    scenario_reminders(h)
    scenario_trello(h)
    scenario_quotas_rates(h)
    scenario_sse(h)
    scenario_sse_rate_limit(h)
    scenario_extended(h)


def start_server(binary: Path, db_url: str, jwks_url: str, log_path: Path, cwd: Path):
    port = free_port()
    env = os.environ.copy()
    env.update(
        {
            "DATABASE_URL": db_url,
            "CLERK_ISSUER": ISSUER,
            "CLERK_JWKS_URL": jwks_url,
            "CLERK_AUDIENCE": AUDIENCE,
            "CLERK_AZP": AZP,
            "SERVER_ADDR": f"127.0.0.1:{port}",
            "ALLOWED_ORIGINS": "http://localhost:1420",
            "TRUST_PROXY_HOPS": "1",
            "MAX_BODY_BYTES": "262144",
            "METRICS_TOKEN": "parity-metrics-token",
        }
    )
    log_file = log_path.open("w")
    proc = subprocess.Popen(
        [str(binary)],
        cwd=str(cwd),
        env=env,
        stdout=log_file,
        stderr=subprocess.STDOUT,
        text=True,
    )
    base = f"http://127.0.0.1:{port}"
    deadline = time.time() + 30
    while time.time() < deadline:
        if proc.poll() is not None:
            log_file.close()
            raise RuntimeError(f"Ktor server exited early ({proc.returncode}):\n{log_path.read_text()}")
        try:
            with urllib.request.urlopen(f"{base}/health", timeout=1) as resp:
                if resp.status == 200:
                    body = json.loads(resp.read().decode())
                    if body.get("status") == "ok":
                        return proc, base, log_file
        except Exception:
            pass
        time.sleep(0.1)
    proc.kill()
    log_file.close()
    raise RuntimeError(f"Ktor server did not become healthy:\n{log_path.read_text()}")


def first_diff(a, b, path="root"):
    if type(a) != type(b):
        return f"{path}: type {type(a).__name__} != {type(b).__name__}\n  A={a!r}\n  B={b!r}"
    if isinstance(a, dict):
        keys = sorted(set(a) | set(b))
        for key in keys:
            if key not in a:
                return f"{path}.{key}: missing in current\n  B={b[key]!r}"
            if key not in b:
                return f"{path}.{key}: extra in current\n  A={a[key]!r}"
            diff = first_diff(a[key], b[key], f"{path}.{key}")
            if diff:
                return diff
        return None
    if isinstance(a, list):
        if len(a) != len(b):
            return f"{path}: list length {len(a)} != {len(b)}"
        for i, (x, y) in enumerate(zip(a, b)):
            diff = first_diff(x, y, f"{path}[{i}]")
            if diff:
                return diff
        return None
    if a != b:
        return f"{path}: {a!r} != {b!r}"
    return None


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--server-bin", required=True)
    parser.add_argument("--db-url", required=True)
    parser.add_argument("--save-baseline")
    parser.add_argument("--baseline")
    parser.add_argument("--report")
    args = parser.parse_args()

    binary = Path(args.server_bin).resolve()
    if not binary.exists():
        print(f"server binary not found: {binary}", file=sys.stderr)
        return 1
    tmpdir = Path(tempfile.mkdtemp(prefix="vabotham-parity-"))
    log_path = tmpdir / "ktor.log"
    proc = None
    mock_jwks = None
    try:
        priv, jwks = generate_rsa_jwk(tmpdir, KID)
        mock_jwks = MockJwks(jwks)
        proc, base, log_file = start_server(
            binary, args.db_url, mock_jwks.url, log_path, tmpdir,
        )
        harness = ParityHarness(base, priv)
        run_scenarios(harness)
        transcript = {"version": 1, "entries": harness.entries}
        if args.save_baseline:
            Path(args.save_baseline).write_text(
                json.dumps(transcript, indent=2, ensure_ascii=False) + "\n",
                encoding="utf-8",
            )
            print(f"saved baseline ({len(harness.entries)} entries) to {args.save_baseline}")
        if args.baseline:
            expected = json.loads(Path(args.baseline).read_text(encoding="utf-8"))
            current = {"version": 1, "entries": harness.entries}
            baseline = {"version": expected.get("version"), "entries": expected.get("entries")}
            diff = first_diff(current, baseline)
            if diff:
                print(f"PARITY FAILED: {diff}", file=sys.stderr)
                if args.report:
                    Path(args.report).write_text(
                        json.dumps(current, indent=2, ensure_ascii=False) + "\n",
                        encoding="utf-8",
                    )
                return 2
            print(f"PARITY OK: {len(harness.entries)} normalized entries match baseline")
        elif not args.save_baseline:
            print(f"captured {len(harness.entries)} entries (no --save-baseline/--baseline)")
        if args.report:
            Path(args.report).write_text(
                json.dumps(transcript, indent=2, ensure_ascii=False) + "\n",
                encoding="utf-8",
            )
        return 0
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        traceback.print_exc(file=sys.stderr)
        if log_path.exists():
            print("--- server log ---", file=sys.stderr)
            print(log_path.read_text()[-4000:], file=sys.stderr)
        return 1
    finally:
        if proc is not None:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
        if mock_jwks is not None:
            mock_jwks.close()
        shutil.rmtree(tmpdir, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())
