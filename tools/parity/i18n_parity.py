#!/usr/bin/env python3
"""Verify Compose Multiplatform string/plural parity across every supported locale.

Checks each values-*/strings.xml + plurals.xml against the English canonical base:
- exact same string key set (no missing/extra/duplicate keys)
- identical indexed printf placeholder signatures (%1$s, %2$d, ...) per string
- exact plural key set and required CLDR quantities for that locale
- every plural item's placeholder signature matches the base `other` quantity
- valid XML and non-empty values
- locale-set parity with SupportedLocales + Android locales_config.xml
- starter-template lane glossary parity with StarterTemplateCatalog.kt
"""

from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RESOURCES = ROOT / "shared/src/commonMain/composeResources"

# locale directory -> required plural quantities (CLDR categories used by the app's 4 plurals)
LOCALES: dict[str, set[str]] = {
    "es": {"one", "other"},
    "zh-rCN": {"other"},
    "hi": {"one", "other"},
    "fr": {"one", "other"},
    "pt-rBR": {"one", "other"},
    "th": {"other"},
    "bn": {"one", "other"},
    "ja": {"other"},
}

PLACEHOLDER_RE = re.compile(r"%(\d+)\$([sdif])")
PERCENT_RE = re.compile(r"%(?![0-9]+\$[sdif]|%)")

RESOURCE_TO_BCP47 = {
    "es": "es",
    "zh-rCN": "zh-CN",
    "hi": "hi",
    "fr": "fr",
    "pt-rBR": "pt-BR",
    "th": "th",
    "bn": "bn",
    "ja": "ja",
}
CATALOG_TO_RESOURCE = {tag: resource for resource, tag in RESOURCE_TO_BCP47.items()}


def error(msg: str) -> None:
    print(f"ERROR: {msg}", file=sys.stderr)


def placeholder_signature(value: str) -> list[tuple[int, str]]:
    return sorted((int(idx), conv) for idx, conv in PLACEHOLDER_RE.findall(value))


def validate_value(label: str, value: str) -> list[str]:
    problems: list[str] = []
    if not value.strip():
        problems.append(f"{label}: empty value")
    remainder = PLACEHOLDER_RE.sub("", value).replace("%%", "")
    if PERCENT_RE.search(remainder):
        problems.append(f"{label}: unsupported/unindexed format specifier in {value!r}")
    return problems


def parse_strings(path: Path, label: str) -> tuple[dict[str, str], list[str]]:
    problems: list[str] = []
    if not path.is_file():
        return {}, [f"{label}: missing file {path}"]
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        return {}, [f"{label}: invalid XML: {exc}"]
    if root.tag != "resources":
        return {}, [f"{label}: root element must be <resources>, got <{root.tag}>"]
    out: dict[str, str] = {}
    for child in root:
        if child.tag != "string":
            problems.append(f"{label}: unexpected element <{child.tag}>")
            continue
        if list(child):
            problems.append(f"{label}: nested markup inside <string> is not allowed")
            continue
        name = child.attrib.get("name")
        if not name:
            problems.append(f"{label}: <string> without name")
            continue
        if name in out:
            problems.append(f"{label}: duplicate string key {name}")
            continue
        value = child.text or ""
        out[name] = value
        problems.extend(validate_value(f"{label}:{name}", value))
    return out, problems


def parse_plurals(path: Path, label: str) -> tuple[dict[str, dict[str, str]], list[str]]:
    problems: list[str] = []
    if not path.is_file():
        return {}, [f"{label}: missing file {path}"]
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        return {}, [f"{label}: invalid XML: {exc}"]
    if root.tag != "resources":
        return {}, [f"{label}: root element must be <resources>, got <{root.tag}>"]
    out: dict[str, dict[str, str]] = {}
    for child in root:
        if child.tag != "plurals":
            problems.append(f"{label}: unexpected element <{child.tag}>")
            continue
        name = child.attrib.get("name")
        if not name:
            problems.append(f"{label}: <plurals> without name")
            continue
        if name in out:
            problems.append(f"{label}: duplicate plural key {name}")
            continue
        items: dict[str, str] = {}
        for item in child:
            if item.tag != "item":
                problems.append(f"{label}:{name}: unexpected element <{item.tag}>")
                continue
            if list(item):
                problems.append(f"{label}:{name}: nested markup inside <item> is not allowed")
                continue
            quantity = item.attrib.get("quantity")
            if not quantity:
                problems.append(f"{label}:{name}: <item> without quantity")
                continue
            if quantity in items:
                problems.append(f"{label}:{name}: duplicate quantity {quantity}")
                continue
            text = item.text or ""
            items[quantity] = text
            problems.extend(validate_value(f"{label}:{name}:{quantity}", text))
        out[name] = items
    return out, problems


def parse_supported_locales() -> tuple[set[str], list[str]]:
    path = ROOT / "shared/src/commonMain/kotlin/com/vabotham/shared/i18n/AppLocale.kt"
    if not path.is_file():
        return set(), [f"missing SupportedLocales source: {path}"]
    text = path.read_text(encoding="utf-8")
    tags = set(re.findall(r'SupportedLocale\("([^"]+)",\s*"[^"]+"\)', text))
    if not tags:
        return set(), ["no SupportedLocale entries discovered in AppLocale.kt"]
    return tags, []


def parse_locales_config() -> tuple[set[str], list[str]]:
    path = ROOT / "app/androidApp/src/main/res/xml/locales_config.xml"
    if not path.is_file():
        return set(), [f"missing Android locales_config.xml: {path}"]
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        return set(), [f"locales_config.xml: invalid XML: {exc}"]
    if root.tag != "locale-config":
        return set(), [f"locales_config.xml: root must be <locale-config>, got <{root.tag}>"]
    tags = set()
    for child in root:
        if child.tag != "locale":
            continue
        name = child.attrib.get("{http://schemas.android.com/apk/res/android}name")
        if name:
            tags.add(name)
    if not tags:
        return set(), ["locales_config.xml: no <locale> entries discovered"]
    return tags, []


LANE_FIELDS = (
    ("classicLanes", 3),
    ("weeklyPlannerLanes", 3),
    ("dailyRoutinesLanes", 4),
    ("studyLearningLanes", 3),
    ("retroLanes", 3),
)


def parse_catalog_lanes() -> tuple[dict[str, dict[str, list[str]]], list[str]]:
    path = ROOT / "server/src/main/kotlin/com/vabotham/server/routes/StarterTemplateCatalog.kt"
    if not path.is_file():
        return {}, [f"missing StarterTemplateCatalog: {path}"]
    text = path.read_text(encoding="utf-8")
    matches = list(re.finditer(r'"([A-Za-z]+(?:-[A-Za-z]+)?)" to StarterTemplateContent\(', text))
    out: dict[str, dict[str, list[str]]] = {}
    problems: list[str] = []
    for index, match in enumerate(matches):
        tag = match.group(1)
        start = match.end()
        end = matches[index + 1].start() if index + 1 < len(matches) else len(text)
        block = text[start:end]
        lanes: dict[str, list[str]] = {}
        missing_fields: list[str] = []
        for field, expected_count in LANE_FIELDS:
            field_match = re.search(rf"{field} = listOf\((.*?)\)", block, re.S)
            if not field_match:
                missing_fields.append(field)
                continue
            values = re.findall(r'"([^"]*)"', field_match.group(1))
            if len(values) != expected_count:
                problems.append(
                    f"StarterTemplateCatalog:{tag}: expected {expected_count} {field} entries, got {len(values)}"
                )
            lanes[field] = values
        if missing_fields:
            problems.append(f"StarterTemplateCatalog:{tag}: missing {', '.join(missing_fields)}")
        out[tag] = lanes
    return out, problems


def check_catalog_glossary(base_strings: dict[str, str], localized_strings: dict[str, dict[str, str]]) -> list[str]:
    problems: list[str] = []
    catalog, catalog_problems = parse_catalog_lanes()
    problems.extend(catalog_problems)
    expected_tags = {"en", *RESOURCE_TO_BCP47.values()}
    if set(catalog) != expected_tags:
        problems.append(
            f"StarterTemplateCatalog locale set mismatch: missing={sorted(expected_tags - set(catalog))} "
            f"unexpected={sorted(set(catalog) - expected_tags)}"
        )
    for tag, lanes in sorted(catalog.items()):
        if tag == "en":
            strings = base_strings
            label = "values"
        else:
            resource = CATALOG_TO_RESOURCE.get(tag)
            if resource is None:
                continue
            strings = localized_strings.get(resource, {})
            label = f"values-{resource}"
        for key, field in (
            ("ui_to_do_in_progress_done", "classicLanes"),
            ("ui_start_stop_continue", "retroLanes"),
            ("ui_this_week_today_done", "weeklyPlannerLanes"),
            ("ui_morning_afternoon_evening_done", "dailyRoutinesLanes"),
            ("ui_to_study_practicing_reviewed", "studyLearningLanes"),
        ):
            catalog_lanes = lanes.get(field)
            if catalog_lanes is None:
                continue
            value = strings.get(key)
            if value is None:
                continue
            resource_lanes = [part.strip() for part in value.split("·")]
            if resource_lanes != catalog_lanes:
                problems.append(
                    f"StarterTemplateCatalog:{tag}: {key} lanes {resource_lanes} != catalog {catalog_lanes} "
                    f"({label})"
                )
    return problems


def main() -> int:
    problems: list[str] = []
    base_strings, base_problems = parse_strings(RESOURCES / "values/strings.xml", "values")
    base_plurals, plural_problems = parse_plurals(RESOURCES / "values/plurals.xml", "values")
    problems.extend(base_problems)
    problems.extend(plural_problems)
    if problems:
        for p in problems:
            error(p)
        return 1

    discovered_locales = {
        path.name.removeprefix("values-")
        for path in RESOURCES.iterdir()
        if path.is_dir() and path.name.startswith("values-")
    }
    if discovered_locales != set(LOCALES):
        missing_dirs = sorted(set(LOCALES) - discovered_locales)
        extra_dirs = sorted(discovered_locales - set(LOCALES))
        problems.append(
            f"locale resource directories mismatch: missing={missing_dirs} unexpected={extra_dirs}"
        )

    tags_supported, supported_problems = parse_supported_locales()
    problems.extend(supported_problems)
    tags_android, android_problems = parse_locales_config()
    problems.extend(android_problems)
    expected_tags = {"en", *RESOURCE_TO_BCP47.values()}
    if tags_supported and tags_supported != expected_tags:
        problems.append(
            f"SupportedLocales locale set mismatch: missing={sorted(expected_tags - tags_supported)} "
            f"unexpected={sorted(tags_supported - expected_tags)}"
        )
    if tags_android and tags_android != expected_tags:
        problems.append(
            f"locales_config.xml locale set mismatch: missing={sorted(expected_tags - tags_android)} "
            f"unexpected={sorted(tags_android - expected_tags)}"
        )

    base_string_sigs = {k: placeholder_signature(v) for k, v in base_strings.items()}
    base_plural_sig = {
        name: placeholder_signature(items.get("other", "")) for name, items in base_plurals.items()
    }
    for name, items in base_plurals.items():
        if "other" not in items:
            problems.append(f"values: plural {name} is missing required 'other' quantity")
        for quantity, value in items.items():
            sig = placeholder_signature(value)
            if sig != base_plural_sig[name]:
                problems.append(
                    f"base plural {name}:{quantity} placeholder signature {sig} != other {base_plural_sig[name]}"
                )

    localized_strings: dict[str, dict[str, str]] = {}
    for locale, required_quantities in LOCALES.items():
        label = f"values-{locale}"
        strings, string_problems = parse_strings(RESOURCES / label / "strings.xml", label)
        localized_strings[locale] = strings
        plurals, plural_problems = parse_plurals(RESOURCES / label / "plurals.xml", label)
        problems.extend(string_problems)
        problems.extend(plural_problems)

        missing = sorted(set(base_strings) - set(strings))
        extra = sorted(set(strings) - set(base_strings))
        if missing:
            problems.append(f"{label}: missing {len(missing)} string keys (e.g. {', '.join(missing[:8])})")
        if extra:
            problems.append(f"{label}: extra {len(extra)} string keys (e.g. {', '.join(extra[:8])})")
        for key in sorted(set(base_strings) & set(strings)):
            sig = placeholder_signature(strings[key])
            if sig != base_string_sigs[key]:
                problems.append(
                    f"{label}:{key}: placeholder signature {sig} != base {base_string_sigs[key]}"
                )

        p_missing = sorted(set(base_plurals) - set(plurals))
        p_extra = sorted(set(plurals) - set(base_plurals))
        if p_missing:
            problems.append(f"{label}: missing plural keys {p_missing}")
        if p_extra:
            problems.append(f"{label}: extra plural keys {p_extra}")
        for name in sorted(set(base_plurals) & set(plurals)):
            items = plurals[name]
            actual_quantities = set(items)
            if actual_quantities != required_quantities:
                problems.append(
                    f"{label}:{name}: plural quantities {sorted(actual_quantities)} != required {sorted(required_quantities)}"
                )
            for quantity, value in items.items():
                sig = placeholder_signature(value)
                if sig != base_plural_sig[name]:
                    problems.append(
                        f"{label}:{name}:{quantity}: placeholder signature {sig} != base {base_plural_sig[name]}"
                    )

    problems.extend(check_catalog_glossary(base_strings, localized_strings))

    if problems:
        for p in problems:
            error(p)
        print(f"i18n parity FAILED: {len(problems)} problem(s)", file=sys.stderr)
        return 1
    print(
        f"i18n parity OK: {len(base_strings)} strings, {len(base_plurals)} plurals, "
        f"{len(LOCALES)} locales ({', '.join(LOCALES)})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
