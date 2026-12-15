"""Keep documented Kastor coordinates in sync with the single version in gradle.properties.

Scans source Markdown, including module READMEs, for Gradle/Maven coordinates, plugin versions and
"Kastor X.Y.Z" prose/banner mentions, and checks the JDK in docs/_includes banners against
the jvmToolchain in build.gradle.kts. Pages that describe past releases are listed in HISTORICAL.
"""
import re
import os
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HISTORICAL = {
    "CHANGELOG.md",
    "docs/kastor/guides/migrating-to-0.3.md",
    "docs/kastor/guides/migrating-to-rdf-1.2.md",
}
# docs/_site/ is the local, git-ignored Jekyll build output and mirrors stale sources.
SKIPPED_TREES = ("docs/project/", "docs/superpowers/", "docs/_site/", "site/src/content/docs/", "site/dist/")
PATTERNS = [
    re.compile(r"com\.geoknoesis\.kastor(?:\.gen)?:[A-Za-z0-9_.-]+:(?P<v>\d+\.\d+\.\d+[A-Za-z0-9.-]*)"),
    re.compile(r'id\("com\.geoknoesis\.kastor\.gen"\)\s+version\s+"(?P<v>[^"]+)"'),
    # Prose / banner mentions such as "Kastor 0.2.0" or "Kastor RDF SDK `0.2.0`".
    re.compile(r"\bKastor(?:\s+RDF\s+SDK)?\s+[`*]*(?P<v>\d+\.\d+\.\d+[A-Za-z0-9.-]*)"),
    re.compile(r"<groupId>com\.geoknoesis\.kastor</groupId>\s*<artifactId>[^<]+</artifactId>\s*"
               r"<version>(?P<v>[^<]+)</version>"),
]
JAVA_MENTION = re.compile(r"\bJ(?:ava|DK)\s+`?(?P<v>\d+)\+")
DEAD_SONATYPE = re.compile(r"\b(?:s01\.)?oss\.sonatype\.org\b", re.IGNORECASE)


def check_text(relative, text, version, jdk):
    """Return problem strings for one document (coordinates, prose versions, banner JDK, dead Sonatype URLs)."""
    problems = []
    for pattern in PATTERNS:
        for match in pattern.finditer(text):
            if match.group("v") != version:
                line = text.count("\n", 0, match.start()) + 1
                problems.append(f"{relative}:{line}: {match.group('v')}")
    if relative.startswith("docs/_includes/"):
        for match in JAVA_MENTION.finditer(text):
            if match.group("v") != jdk:
                line = text.count("\n", 0, match.start()) + 1
                problems.append(f"{relative}:{line}: Java {match.group('v')}+ but build toolchain is {jdk}")
    if relative == "README.md" or relative.startswith("docs/"):
        for match in DEAD_SONATYPE.finditer(text):
            line = text.count("\n", 0, match.start()) + 1
            problems.append(f"{relative}:{line}: dead Sonatype OSSRH URL ({match.group(0)}); use Central Portal")
    return problems


def scan(root, version, jdk):
    """Problems in Git source Markdown/MDX, including module READMEs, minus historical pages."""
    problems = []
    try:
        names = subprocess.check_output(['git', 'ls-files', '--cached', '--others', '--exclude-standard', '-z'],
                                        cwd=root, stderr=subprocess.DEVNULL).decode('utf-8').split('\0')
        paths = [root / name for name in names if name.endswith(('.md', '.mdx')) and (root / name).is_file()]
    except (OSError, subprocess.CalledProcessError):
        paths = []
        for directory, children, files in os.walk(root):
            children[:] = [name for name in children if name not in {
                '.git', '.gradle', '.kotlin', 'build', '_site', 'node_modules', 'vendor', '__pycache__'
            } and not name.startswith('.venv')]
            paths.extend(Path(directory) / name for name in files if name.endswith(('.md', '.mdx')))
    for path in sorted(paths):
        relative = path.relative_to(root).as_posix()
        if relative in HISTORICAL or relative.startswith(SKIPPED_TREES):
            continue
        problems += check_text(relative, path.read_text(encoding="utf-8"), version, jdk)
    return problems


def main():
    version = next(line.split("=", 1)[1].strip()
                   for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines()
                   if line.startswith("version="))
    jdk = re.search(r"jvmToolchain\((\d+)\)", (ROOT / "build.gradle.kts").read_text(encoding="utf-8")).group(1)
    problems = scan(ROOT, version, jdk)
    if problems:
        raise SystemExit(f"Documented Kastor versions differ from gradle.properties version={version}:\n  "
                         + "\n  ".join(problems))
    print(f"Documented Kastor coordinates match version {version}")


if __name__ == "__main__":
    main()
