#!/usr/bin/env python3
"""Query OSV for known vulnerabilities in VaboTham's resolved Maven dependency graph.

By default reads coordinates dumped by `./gradlew dumpResolvedDependencies`
(`build/resolved-dependencies.txt`, includes BOM-managed versions, transitives, and Gradle
plugins). If the dump is absent it falls back to pinned libraries from
`gradle/libs.versions.toml`.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import tomllib
import urllib.error
import urllib.request
from pathlib import Path

OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"
OSV_VULN_URL = "https://api.osv.dev/v1/vulns/"
BATCH_SIZE = 100
MAX_ATTEMPTS = 4


def load_toml_dependencies(toml_path: Path) -> list[tuple[str, str]]:
    data = tomllib.loads(toml_path.read_text(encoding="utf-8"))
    versions = data.get("versions", {})
    deps: list[tuple[str, str]] = []
    seen: set[tuple[str, str]] = set()
    for name, entry in data.get("libraries", {}).items():
        module = entry.get("module") or entry.get("name")
        if not module:
            continue
        version = entry.get("version")
        if isinstance(version, dict):
            version = versions.get(version.get("ref"))
        elif version is None and "version.ref" in entry:
            version = versions.get(entry["version.ref"])
        if version is None or not isinstance(version, str):
            continue
        coordinate = module if ":" in module else name
        key = (coordinate, version)
        if key not in seen:
            seen.add(key)
            deps.append(key)
    kotlin = versions.get("kotlin")
    if isinstance(kotlin, str):
        key = ("org.jetbrains.kotlin:kotlin-stdlib", kotlin)
        if key not in seen:
            deps.append(key)
    return deps


def load_resolved_dependencies(path: Path) -> list[tuple[str, str]]:
    deps: list[tuple[str, str]] = []
    seen: set[tuple[str, str]] = set()
    for line_number, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split(":")
        if len(parts) != 3 or not all(parts):
            raise ValueError(f"Malformed resolved dependency line {line_number}: {raw!r}")
        coordinate = f"{parts[0]}:{parts[1]}"
        version = parts[2]
        key = (coordinate, version)
        if key not in seen:
            seen.add(key)
            deps.append(key)
    return deps


def request_json(url: str, payload: dict | None = None) -> dict:
    last_error: Exception | None = None
    for attempt in range(1, MAX_ATTEMPTS + 1):
        data = json.dumps(payload).encode("utf-8") if payload is not None else None
        headers = {"Content-Type": "application/json"} if payload is not None else {}
        method = "POST" if payload is not None else "GET"
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return json.loads(response.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            last_error = exc
            if exc.code == 429 or 500 <= exc.code < 600:
                if attempt < MAX_ATTEMPTS:
                    time.sleep(2 ** (attempt - 1))
                    continue
            raise RuntimeError(f"OSV API HTTP {exc.code} for {url}") from exc
        except Exception as exc:  # noqa: BLE001 - retry transient network errors
            last_error = exc
            if attempt < MAX_ATTEMPTS:
                time.sleep(2 ** (attempt - 1))
                continue
            raise RuntimeError(f"OSV API query failed for {url}: {exc}") from exc
    raise RuntimeError(f"OSV API query failed for {url}: {last_error}")


def query_osv_batch(deps: list[tuple[str, str]]) -> list[tuple[str, str, list[dict]]]:
    results: list[tuple[str, str, list[dict]]] = []
    for start in range(0, len(deps), BATCH_SIZE):
        chunk = deps[start:start + BATCH_SIZE]
        payload = {
            "queries": [
                {"package": {"ecosystem": "Maven", "name": coordinate}, "version": version}
                for coordinate, version in chunk
            ],
        }
        response = request_json(OSV_BATCH_URL, payload)
        batch_results = response.get("results", [])
        if len(batch_results) != len(chunk):
            raise RuntimeError(
                f"OSV querybatch returned {len(batch_results)} results for {len(chunk)} queries",
            )
        for (coordinate, version), result in zip(chunk, batch_results):
            results.append((coordinate, version, result.get("vulns", [])))
    return results


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--resolved-deps",
        default=None,
        help="Path to group:artifact:version lines from `./gradlew dumpResolvedDependencies`.",
    )
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parents[2]
    toml_path = repo_root / "gradle" / "libs.versions.toml"
    resolved_path = Path(args.resolved_deps) if args.resolved_deps else repo_root / "build" / "resolved-dependencies.txt"
    if args.resolved_deps and not resolved_path.is_file():
        print(f"Resolved dependency dump not found: {resolved_path}", file=sys.stderr)
        return 1
    deps: list[tuple[str, str]] = []
    used_resolved = False
    if resolved_path.is_file():
        try:
            deps = load_resolved_dependencies(resolved_path)
        except ValueError as exc:
            print(str(exc), file=sys.stderr)
            return 1
        if args.resolved_deps and not deps:
            print(f"Resolved dependency dump is empty: {resolved_path}", file=sys.stderr)
            return 1
        used_resolved = bool(deps)
    if not used_resolved:
        deps = load_toml_dependencies(toml_path)
    if not deps:
        print("No dependencies found to scan", file=sys.stderr)
        return 1

    findings: list[tuple[str, str, str, str]] = []
    vuln_detail_cache: dict[str, dict] = {}
    for coordinate, version, vulns in query_osv_batch(deps):
        for vuln in vulns:
            vuln_id = vuln.get("id", "?")
            if vuln_id not in vuln_detail_cache:
                try:
                    vuln_detail_cache[vuln_id] = request_json(f"{OSV_VULN_URL}{vuln_id}")
                except Exception:
                    vuln_detail_cache[vuln_id] = vuln
            detail = vuln_detail_cache[vuln_id]
            aliases = ",".join(detail.get("aliases", [])[:3])
            db_specific = detail.get("database_specific")
            severity = db_specific.get("severity") if isinstance(db_specific, dict) else None
            if not severity:
                severity_items = detail.get("severity")
                if isinstance(severity_items, list):
                    severity = ",".join(
                        str(item.get("type") or item.get("score") or "?")
                        for item in severity_items
                        if isinstance(item, dict)
                    ) or "UNKNOWN"
                else:
                    severity = "UNKNOWN"
            summary = detail.get("summary", "")
            findings.append((coordinate, version, f"{vuln_id} [{severity}] {aliases}".strip(), summary))
            print(f"VULNERABLE {coordinate}:{version} -> {vuln_id} [{severity}] {aliases} {summary}")

    source = f"{len(deps)} resolved Maven dependencies" if used_resolved else f"{len(deps)} pinned Maven dependencies"
    if findings:
        print(f"FAILED: {len(findings)} known vulnerability finding(s) across {source}", file=sys.stderr)
        return 1
    print(f"OK: OSV scan clean for {source}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
