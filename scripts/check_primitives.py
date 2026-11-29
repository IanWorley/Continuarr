#!/usr/bin/env python3
"""Check that docs/internals/primitives.md lists every Spring Modulith module and names only paths that exist.

Usage: python3 scripts/check_primitives.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
CATALOG = REPO_ROOT / "docs" / "internals" / "primitives.md"
# Each top-level package here is a Modulith module, as ModularityTest verifies.
MODULES_ROOT = REPO_ROOT / "backend" / "src" / "main" / "kotlin" / "xyz" / "ianworley" / "continuarr"
ROOTS_COLUMN = 1
DECISIONS_COLUMN = 2
TABLE_ROW_PATTERN = re.compile(r"^\|(.+)\|\s*$")
TABLE_DIVIDER_PATTERN = re.compile(r"^\|[\s|:-]+\|\s*$")
CODE_SPAN_PATTERN = re.compile(r"`([^`]+)`")


def catalog_rows() -> list[list[str]]:
    rows = [match.group(1).split("|") for line in CATALOG.read_text().splitlines()
            if (match := TABLE_ROW_PATTERN.match(line)) and not TABLE_DIVIDER_PATTERN.match(line)]
    return [[cell.strip() for cell in row] for row in rows[1:]]


def main() -> int:
    rows = catalog_rows()
    problems: list[str] = []
    roots: set[Path] = set()
    for row in rows:
        for column in (ROOTS_COLUMN, DECISIONS_COLUMN):
            for path in CODE_SPAN_PATTERN.findall(row[column]):
                if not (REPO_ROOT / path).exists():
                    problems.append(f"{row[0]} names {path}, which doesn't exist")
                elif column == ROOTS_COLUMN:
                    roots.add((REPO_ROOT / path).resolve())
    modules = sorted(path for path in MODULES_ROOT.iterdir() if path.is_dir())
    problems += [f"module {module.name} has no row; add one with root {module.relative_to(REPO_ROOT)}"
                 for module in modules if module.resolve() not in roots]
    for problem in problems:
        print(f"FAIL  {problem}")
    if problems:
        return 1
    print(f"ok    {len(rows)} primitives, covering all {len(modules)} modules")
    return 0


if __name__ == "__main__":
    sys.exit(main())
