#!/usr/bin/env python3
"""Check that the feature map covers every page route and API path, and names no path the app no longer has.

Page routes come from frontend/src/router.tsx and API paths from backend/openapi.json, the sources the app itself uses.

Usage: python3 .claude/skills/verify-continuarr/scripts/map_check.py
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

SKILL_DIR = Path(__file__).resolve().parent.parent
REPO_ROOT = SKILL_DIR.parent.parent.parent
FEATURES_DIR = SKILL_DIR / "features"
ROUTER = REPO_ROOT / "frontend" / "src" / "router.tsx"
FRONTEND_SRC = REPO_ROOT / "frontend" / "src"
OPENAPI = REPO_ROOT / "backend" / "openapi.json"

# `path: '/login'` or `path: MEDIA_SERVERS_PATH` inside a createRoute call.
ROUTE_PATH_PATTERN = re.compile(r"\bpath:\s*(?:'([^']+)'|([A-Z][A-Z0-9_]*))")
CONSTANT_PATTERN = r"export const {name} = '([^']+)'"
# A path a feature file names in backticks, alone or after an HTTP method, as in `GET /api/setup`.
NAMED_PATH_PATTERN = re.compile(r"`(?:[A-Z]+ )?(/[^`\s?]*)")
# Security endpoints springdoc doesn't list, since Spring Security's filters answer them.
FILTER_PATHS = frozenset({"/api/login", "/api/logout"})
# Paths a feature file may name that are neither pages nor API operations.
KNOWN_NON_ROUTES = frozenset({"/api", "/v3/api-docs", "/actuator/health", "/index.html", "/assets/**"})
# Feature files name placeholders such as `/api/v1/anything` to describe a whole prefix.
PLACEHOLDER_SEGMENT = "anything"


def resolve_constant(name: str) -> str:
    for source in FRONTEND_SRC.rglob("*.ts*"):
        if match := re.search(CONSTANT_PATTERN.format(name=name), source.read_text()):
            return match.group(1)
    raise SystemExit(f"map --check: {ROUTER.relative_to(REPO_ROOT)} uses {name}, and no source exports it")


def page_routes() -> set[str]:
    return {literal or resolve_constant(constant) for literal, constant in ROUTE_PATH_PATTERN.findall(ROUTER.read_text())}


def api_paths() -> set[str]:
    return set(json.loads(OPENAPI.read_text())["paths"]) | FILTER_PATHS


def main() -> int:
    features = {path.name: path.read_text() for path in sorted(FEATURES_DIR.glob("*.md"))}
    routes = page_routes() | api_paths()
    named = {path: name for name, text in features.items() for path in NAMED_PATH_PATTERN.findall(text)}
    problems = [f"{route} has no feature file; add it to one in {FEATURES_DIR.relative_to(REPO_ROOT)}"
                for route in sorted(routes - named.keys())]
    problems += [f"{features_file} names {path}, which is no longer a page route or API path"
                 for path, features_file in sorted(named.items())
                 if path not in routes | KNOWN_NON_ROUTES and PLACEHOLDER_SEGMENT not in path]
    for problem in problems:
        print(f"FAIL  {problem}")
    if problems:
        return 1
    print(f"ok    {len(routes)} page routes and API paths each appear in the feature map")
    return 0


if __name__ == "__main__":
    sys.exit(main())
