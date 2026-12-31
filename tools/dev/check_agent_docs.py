#!/usr/bin/env python3
"""Deterministic lint for VaboTham agent instructions, .llm/ docs, and repo skills."""

from __future__ import annotations

import json
import os
import pathlib
import re
import sys


ROOT = pathlib.Path(__file__).resolve().parents[2]
ROOT_RESOLVED = ROOT.resolve()
MAX_ROOT_AGENTS_LINES = 110
MAX_ROOT_AGENTS_BYTES = 8192
MAX_NESTED_AGENTS_LINES = 35
MAX_NESTED_AGENTS_BYTES = 3072
MAX_SKILL_BODY_LINES = 80
MAX_SKILL_DESC_CHARS = 260

PRUNE_DIR_NAMES = {
    ".git",
    ".gradle",
    ".kotlin",
    ".idea",
    "build",
    "kotlin-js-store",
    "node_modules",
}
PRUNE_REL_DIRS = {
    "packaging/arch/pkg",
    "packaging/arch/src",
}


def fail(errors: list[str], msg: str) -> None:
    errors.append(msg)


def safe_resolve(errors: list[str], source: pathlib.Path, target: str, base_dir: pathlib.Path | None = None) -> pathlib.Path | None:
    base = base_dir if base_dir is not None else ROOT
    raw_path = (base / target)
    try:
        resolved = raw_path.resolve()
    except OSError as exc:
        fail(errors, f"Cannot resolve path {target!r} referenced in {source.relative_to(ROOT)}: {exc}")
        return None
    if not resolved.is_relative_to(ROOT_RESOLVED):
        fail(errors, f"Path escape outside repo root: {target!r} in {source.relative_to(ROOT)}")
        return None
    return resolved


def iter_non_pruned_files(filename: str) -> list[pathlib.Path]:
    found: list[pathlib.Path] = []
    for dirpath, dirnames, filenames in os.walk(ROOT):
        rel_dir = pathlib.Path(dirpath).relative_to(ROOT).as_posix()
        dirnames[:] = sorted(
            d
            for d in dirnames
            if d not in PRUNE_DIR_NAMES
            and (f"{rel_dir}/{d}" if rel_dir != "." else d) not in PRUNE_REL_DIRS
        )
        if filename in filenames:
            found.append(pathlib.Path(dirpath) / filename)
    return sorted(found)


def check_root_and_nested_agents(errors: list[str]) -> list[pathlib.Path]:
    root_agents = ROOT / "AGENTS.md"
    if not root_agents.is_file():
        fail(errors, "Missing root AGENTS.md")
        return []

    raw = root_agents.read_bytes()
    lines = raw.decode("utf-8-sig").splitlines()
    if len(lines) > MAX_ROOT_AGENTS_LINES or len(raw) > MAX_ROOT_AGENTS_BYTES:
        fail(
            errors,
            f"Root AGENTS.md exceeds budget ({len(lines)} lines / {len(raw)} bytes; max {MAX_ROOT_AGENTS_LINES} lines / {MAX_ROOT_AGENTS_BYTES} bytes).",
        )

    nested: list[pathlib.Path] = []
    for path in iter_non_pruned_files("AGENTS.md"):
        rel = path.relative_to(ROOT).as_posix()
        if rel in {"AGENTS.md", ".llm/AGENTS.md"}:
            continue
        nested.append(path)
        sub_raw = path.read_bytes()
        sub_lines = sub_raw.decode("utf-8-sig").splitlines()
        if len(sub_lines) > MAX_NESTED_AGENTS_LINES or len(sub_raw) > MAX_NESTED_AGENTS_BYTES:
            fail(
                errors,
                f"Nested {rel} exceeds budget ({len(sub_lines)} lines / {len(sub_raw)} bytes; max {MAX_NESTED_AGENTS_LINES} lines / {MAX_NESTED_AGENTS_BYTES} bytes).",
            )
    return nested


def check_bridges(errors: list[str]) -> None:
    claude_md = ROOT / "CLAUDE.md"
    if not claude_md.is_file() or claude_md.read_text(encoding="utf-8-sig").strip() != "@AGENTS.md":
        fail(errors, "CLAUDE.md must exist and contain '@AGENTS.md'")

    claude_skills = ROOT / ".claude" / "skills"
    if claude_skills.is_symlink():
        target = os.readlink(claude_skills)
        if target != "../.agents/skills":
            fail(errors, f".claude/skills symlink target is {target!r}, expected '../.agents/skills'")
        else:
            resolved = safe_resolve(errors, claude_skills, target, base_dir=claude_skills.parent)
            if resolved is not None and not resolved.is_dir():
                fail(errors, ".claude/skills symlink does not resolve to an existing directory")
    elif os.name == "nt" and claude_skills.is_file():
        if claude_skills.read_text(encoding="utf-8-sig").strip() != "../.agents/skills":
            fail(errors, ".claude/skills Windows symlink placeholder must equal '../.agents/skills'")
    else:
        fail(errors, ".claude/skills must be a symlink to ../.agents/skills")

    gemini_settings = ROOT / ".gemini" / "settings.json"
    if not gemini_settings.is_file():
        fail(errors, "Missing .gemini/settings.json")
    else:
        try:
            data = json.loads(gemini_settings.read_text(encoding="utf-8-sig"))
            ctx = data.get("contextFileName")
            if not isinstance(ctx, list) or "AGENTS.md" not in ctx:
                fail(errors, ".gemini/settings.json contextFileName must include 'AGENTS.md'")
        except json.JSONDecodeError as exc:
            fail(errors, f"Invalid JSON in .gemini/settings.json: {exc}")


def check_llm_docs(errors: list[str]) -> list[pathlib.Path]:
    llm_dir = ROOT / ".llm"
    if not llm_dir.is_dir():
        fail(errors, "Missing .llm directory")
        return []

    md_files: list[pathlib.Path] = []
    for path in sorted(llm_dir.rglob("*")):
        if path.is_dir():
            continue
        rel = path.relative_to(ROOT).as_posix()
        if path.suffix.lower() == ".html":
            fail(errors, f"DEV-DOC1 violation: .html file forbidden in .llm/: {rel}")
            continue
        if path.suffix.lower() != ".md":
            continue
        md_files.append(path)

        in_fence = False
        for lineno, line in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), start=1):
            stripped = line.lstrip()
            if stripped.startswith("```"):
                in_fence = not in_fence
                continue
            if in_fence or not stripped:
                continue
            if (
                stripped.startswith("#")
                or stripped.startswith("|")
                or stripped.startswith("- ")
                or stripped.startswith("* ")
                or stripped.startswith(">")
                or re.match(r"^\d+\.\s", stripped)
                or re.match(r"^-{3,}$", stripped)
            ):
                continue
            fail(errors, f"DEV-DOC1 prose-line violation in {rel}:{lineno}: {stripped[:80]}")
    return md_files


def parse_frontmatter(text: str) -> tuple[dict[str, str], str] | None:
    cleaned = text.lstrip("\ufeff")
    lines = cleaned.splitlines()
    if len(lines) < 3 or lines[0].strip() != "---":
        return None
    end_idx = None
    for idx in range(1, len(lines)):
        if lines[idx].strip() == "---":
            end_idx = idx
            break
    if end_idx is None:
        return None

    meta: dict[str, str] = {}
    fm_lines = lines[1:end_idx]
    i = 0
    while i < len(fm_lines):
        raw = fm_lines[i]
        stripped = raw.strip()
        if not stripped or stripped.startswith("#") or ":" not in raw:
            i += 1
            continue
        key, val = raw.split(":", 1)
        key = key.strip()
        val = val.strip()
        if val in {">", ">-", "|", "|-"}:
            block: list[str] = []
            i += 1
            while i < len(fm_lines) and (not fm_lines[i].strip() or fm_lines[i].startswith((" ", "\t"))):
                if fm_lines[i].strip():
                    block.append(fm_lines[i].strip())
                i += 1
            joiner = "\n" if val.startswith("|") else " "
            meta[key] = joiner.join(block)
            continue
        meta[key] = val.strip("\"'")
        i += 1

    body = "\n".join(lines[end_idx + 1 :])
    return meta, body


def validate_markdown_links(errors: list[str], source: pathlib.Path, text: str) -> None:
    md_link_re = re.compile(r"!?\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
    in_fence = False
    for line in text.splitlines():
        if line.lstrip().startswith("```"):
            in_fence = not in_fence
            continue
        if in_fence:
            continue
        line_without_code = re.sub(r"`[^`]*`", "", line)
        for raw_target in md_link_re.findall(line_without_code):
            if (
                raw_target.startswith(("http://", "https://", "mailto:", "file://", "#"))
                or "<" in raw_target
            ):
                continue
            target_path = raw_target.split("#", 1)[0]
            if not target_path:
                continue
            resolved = safe_resolve(errors, source, target_path, base_dir=source.parent)
            if resolved is None:
                continue
            if target_path.endswith("/"):
                if not resolved.is_dir():
                    fail(errors, f"Broken directory link `({raw_target})` in {source.relative_to(ROOT)}")
            elif not resolved.exists():
                fail(errors, f"Broken Markdown link `({raw_target})` in {source.relative_to(ROOT)}")


def validate_backtick_paths(errors: list[str], source: pathlib.Path, text: str) -> None:
    root_files = {
        "AGENTS.md",
        "CLAUDE.md",
        "CONTRIBUTING.md",
        "README.md",
        "LICENSE",
        "NOTICE",
        "version.properties",
        "build.gradle.kts",
        "settings.gradle.kts",
        "gradle.properties",
    }
    dir_prefix_re = re.compile(
        r"`((?:\.llm|\.agents|\.claude|\.gemini|\.github|tools|packaging|app|shared|core|server|web)/[A-Za-z0-9_./:-]+(?:#[A-Za-z0-9_.-]+)?)`"
    )
    root_file_re = re.compile(r"`(" + "|".join(re.escape(f) for f in sorted(root_files)) + r")`")

    for raw in dir_prefix_re.findall(text):
        candidate = raw.rstrip(".,;:)")
        if (
            "*" in candidate
            or "<" in candidate
            or ">" in candidate
            or ".." in pathlib.PurePosixPath(candidate).parts
            or candidate.startswith(("server/.env", "app/desktopApp/build/", "app/androidApp/build/", "app/webApp/build/"))
            or "/build/" in candidate
        ):
            continue
        path_only = candidate.split("#", 1)[0]
        if ":" in path_only:
            path_only = path_only.split(":", 1)[0]
        if not path_only:
            continue
        resolved = safe_resolve(errors, source, path_only, base_dir=ROOT)
        if resolved is None:
            continue
        if path_only.endswith("/"):
            if not resolved.is_dir():
                fail(errors, f"Broken directory reference `{candidate}` in {source.relative_to(ROOT)}")
        elif not resolved.exists():
            fail(errors, f"Broken path reference `{candidate}` in {source.relative_to(ROOT)}")

    for rf in root_file_re.findall(text):
        resolved = safe_resolve(errors, source, rf, base_dir=ROOT)
        if resolved is not None and not resolved.is_file():
            fail(errors, f"Broken root file reference `{rf}` in {source.relative_to(ROOT)}")


def check_skills_and_links(errors: list[str], extra_docs: list[pathlib.Path]) -> None:
    skills_dir = ROOT / ".agents" / "skills"
    if not skills_dir.is_dir():
        fail(errors, "Missing .agents/skills directory")
        return

    skill_dirs = [p for p in sorted(skills_dir.iterdir()) if p.is_dir()]
    if not skill_dirs:
        fail(errors, "No skills found under .agents/skills/")
        return

    skill_files: list[pathlib.Path] = []
    for sdir in skill_dirs:
        if not sdir.resolve().is_relative_to(ROOT_RESOLVED):
            fail(errors, f"Skill directory resolves outside repo root: {sdir.relative_to(ROOT)}")
            continue
        skill_md = sdir / "SKILL.md"
        if not skill_md.is_file():
            fail(errors, f"Missing SKILL.md in {sdir.relative_to(ROOT)}")
            continue
        if not skill_md.resolve().is_relative_to(ROOT_RESOLVED):
            fail(errors, f"SKILL.md resolves outside repo root: {skill_md.relative_to(ROOT)}")
            continue
        skill_files.append(skill_md)

        text = skill_md.read_text(encoding="utf-8-sig")
        parsed = parse_frontmatter(text)
        if parsed is None:
            fail(errors, f"Missing YAML frontmatter in {skill_md.relative_to(ROOT)}")
            continue
        meta, body = parsed
        name = meta.get("name", "")
        desc = meta.get("description", "")
        if name != sdir.name:
            fail(errors, f"Skill frontmatter name {name!r} != folder name {sdir.name!r}")
        if not desc:
            fail(errors, f"Missing description in {skill_md.relative_to(ROOT)}")
        elif len(desc) > MAX_SKILL_DESC_CHARS:
            fail(errors, f"Skill description too long ({len(desc)} chars > {MAX_SKILL_DESC_CHARS}) in {sdir.name}")
        body_lines = body.strip().splitlines()
        if len(body_lines) > MAX_SKILL_BODY_LINES:
            fail(errors, f"Skill body too long ({len(body_lines)} lines > {MAX_SKILL_BODY_LINES}) in {sdir.name}")

        validate_backtick_paths(errors, skill_md, text)
        validate_markdown_links(errors, skill_md, text)

    for doc in extra_docs:
        doc_text = doc.read_text(encoding="utf-8-sig")
        validate_markdown_links(errors, doc, doc_text)
        if doc.name == "AGENTS.md":
            validate_backtick_paths(errors, doc, doc_text)


def main() -> int:
    errors: list[str] = []
    nested_agents = check_root_and_nested_agents(errors)
    check_bridges(errors)
    llm_docs = check_llm_docs(errors)

    docs_to_validate = [ROOT / "AGENTS.md", ROOT / "CONTRIBUTING.md", ROOT / "README.md"]
    docs_to_validate.extend(nested_agents)
    docs_to_validate.extend(llm_docs)
    docs_to_validate = [p for p in docs_to_validate if p.is_file()]

    check_skills_and_links(errors, docs_to_validate)

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1

    print("check_agent_docs OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
