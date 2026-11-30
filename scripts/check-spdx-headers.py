"""Verify or add Apache-2.0 SPDX license headers on Kotlin and Java sources under all src/*/kotlin and src/*/java source sets.

Usage:
  python scripts/check-spdx-headers.py [root]         # fail if any source file lacks the header
  python scripts/check-spdx-headers.py --fix [root]   # prepend the header where missing
"""
import argparse
import os
import sys
from pathlib import Path

SPDX_HEADER = "// SPDX-License-Identifier: Apache-2.0"
IGNORED_DIRS = {".git", ".gradle", ".kotlin", "build", "bin", "node_modules", "_site", "__pycache__"}
TARGET_SUFFIXES = {".kt", ".java"}
TARGET_LANG_DIRS = {"kotlin", "java"}


def is_target_source(relative: Path) -> bool:
    """Return True for .kt/.java files located under any src/<sourceSet>/(kotlin|java) tree."""
    if relative.suffix not in TARGET_SUFFIXES:
        return False
    parts = relative.parts
    return any(
        parts[i] == "src" and parts[i + 2] in TARGET_LANG_DIRS
        for i in range(len(parts) - 2)
    )


def find_source_files(root: Path) -> list[Path]:
    """Return sorted target source files under root, excluding build/cache/Eclipse output trees."""
    root = Path(root).resolve()
    files = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(
            d for d in dirnames
            if d not in IGNORED_DIRS and not d.startswith(".venv")
        )
        base = Path(dirpath)
        for filename in sorted(filenames):
            path = base / filename
            relative = path.relative_to(root)
            if is_target_source(relative):
                files.append(path)
    return sorted(files)


def has_spdx_header(text: str) -> bool:
    """Return True when the first line (ignoring optional UTF-8 BOM) matches SPDX_HEADER."""
    if text.startswith("\ufeff"):
        text = text[1:]
    first_line = text.splitlines()[0] if text else ""
    return first_line == SPDX_HEADER


def add_spdx_header(path: Path) -> bool:
    """Prepend SPDX_HEADER to path if missing, preserving existing line endings. Return True if modified."""
    raw = path.read_bytes()
    has_bom = raw.startswith(b"\xef\xbb\xbf")
    text = raw.decode("utf-8-sig" if has_bom else "utf-8")
    if has_spdx_header(text):
        return False
    eol = "\r\n" if "\r\n" in text else "\n"
    updated = f"{SPDX_HEADER}{eol}{text}"
    encoded = (b"\xef\xbb\xbf" if has_bom else b"") + updated.encode("utf-8")
    path.write_bytes(encoded)
    return True


def check(root: Path, fix: bool = False) -> tuple[int, list[str]]:
    """Check (or fix) SPDX headers under root. Returns (total_checked, missing_or_fixed_rel_paths)."""
    root = Path(root).resolve()
    sources = find_source_files(root)
    flagged = []
    for path in sources:
        text = path.read_text(encoding="utf-8")
        if not has_spdx_header(text):
            flagged.append(path.relative_to(root).as_posix())
            if fix:
                add_spdx_header(path)
    return len(sources), flagged


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fix", action="store_true", help="Prepend missing SPDX headers in place")
    parser.add_argument("root", nargs="?", type=Path, default=Path(__file__).resolve().parents[1])
    args = parser.parse_args(argv)
    total, flagged = check(args.root, fix=args.fix)
    if args.fix:
        print(f"Added SPDX headers to {len(flagged)} of {total} source files")
        return 0
    if flagged:
        preview = "\n  ".join(flagged[:50])
        suffix = f"\n  ... and {len(flagged) - 50} more" if len(flagged) > 50 else ""
        print(
            f"Missing '{SPDX_HEADER}' header in {len(flagged)} of {total} source files "
            f"(run `python scripts/check-spdx-headers.py --fix`):\n  {preview}{suffix}",
            file=sys.stderr,
        )
        return 1
    print(f"SPDX headers verified across {total} source files")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
