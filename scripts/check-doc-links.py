"""Check source documentation links, heading anchors, navigation and code fences offline.

Usage: python scripts/check-doc-links.py [--root PATH] [--site docs] [--json PATH]
Uses only Python's standard library. Generated/ignored trees are never documents.
External URLs are syntax-only here; live services are not a deterministic CI gate.
"""
import argparse
import html
import json
import re
import subprocess
from collections import Counter
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

IGNORED = {".git", ".gradle", ".kotlin", "build", "node_modules", "_site", "__pycache__", ".astro", "dist"}
FENCE = re.compile(r"^ {0,3}(`{3,}|~{3,})(.*)$")
INLINE = re.compile(r'!?\[(?:[^\]\\]|\\.)*\]\(\s*(<[^>\n]+>|(?:\\.|[^()\s]|\([^()\n]*\))+)', re.M)
DEFINITION = re.compile(r'^ {0,3}\[([^\]]+)\]:\s*(<[^>\n]+>|\S+)', re.M)
REFERENCE = re.compile(r'!?\[([^\]\n]+)\]\[([^\]\n]*)\]')
HTML_LINK = re.compile(r'\b(?:href|src)\s*=\s*([\'"])(.*?)\1', re.I | re.S)
LIQUID_URL = re.compile(r"\{\{\s*(['\"])(.*?)\1\s*\|\s*(?:relative_url|absolute_url)\s*\}\}")


def documents(root):
    try:
        names = subprocess.check_output(
            ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
            cwd=root, stderr=subprocess.DEVNULL).decode("utf-8").split("\0")
        paths = [root / name for name in names if name]
    except (OSError, subprocess.CalledProcessError):
        paths = root.rglob("*")
    return sorted({p for p in paths if p.is_file() and p.suffix.lower() in {".md", ".html"}
                   and not any(part in IGNORED or part.startswith(".venv") for part in p.relative_to(root).parts)})


def visible(text):
    """Blank fenced code while retaining line numbers; return an unclosed fence line."""
    lines = text.splitlines(keepends=True)
    opened = None
    for i, line in enumerate(lines):
        match = FENCE.match(line)
        if opened:
            if match and match[1][0] == opened[0] and len(match[1]) >= opened[1] and not match[2].strip():
                opened = None
            lines[i] = "\n" if line.endswith("\n") else ""
        elif match:
            opened = (match[1][0], len(match[1]), i + 1)
            lines[i] = "\n" if line.endswith("\n") else ""
    return "".join(lines), opened[2] if opened else None


def slug(title):
    title = re.sub(r'\[([^\]]+)\]\([^)]*\)', r'\1', title)
    title = re.sub(r'<[^>]+>', '', html.unescape(title)).strip().lower()
    return re.sub(r'[^\w\- ]', '', title).replace(' ', '-')


def anchors(text):
    text, _ = visible(text)
    result = set(re.findall(r'\b(?:id|name)=[\'"]([^\'"]+)', text))
    counts = Counter()
    titles = re.findall(r'^ {0,3}#{1,6}\s+(.+?)\s*#*$', text, re.M)
    titles += re.findall(r'^([^\n]+)\n {0,3}(?:={3,}|-{3,})\s*$', text, re.M)
    for title in titles:
        explicit = re.search(r'\s*\{#([^}]+)\}\s*$', title)
        if explicit:
            result.add(explicit[1]); title = title[:explicit.start()]
        base = slug(title)
        count = counts[base]; counts[base] += 1
        result.add(base + (f'-{count}' if count else ''))
        # Kramdown trims punctuation-induced leading/trailing hyphens; GitHub does not.
        result.add(base.strip('-') + (f'-{count}' if count else ''))
    return result


def links(text):
    text, _ = visible(text)
    # Inline code is not a document link. Keep the same line count.
    text = re.sub(r'(`+)([^\n]*?)\1', lambda m: ' ' * len(m[0]), text)
    definitions = {m[1].casefold(): m[2] for m in DEFINITION.finditer(text)}
    for match in INLINE.finditer(text):
        yield text.count('\n', 0, match.start()) + 1, match[1]
    for match in DEFINITION.finditer(text):
        yield text.count('\n', 0, match.start()) + 1, match[2]
    for match in REFERENCE.finditer(text):
        reference = (match[2] or match[1]).casefold()
        yield text.count('\n', 0, match.start()) + 1, definitions.get(reference, f'!undefined-reference:{reference}')
    for match in HTML_LINK.finditer(text):
        yield text.count('\n', 0, match.start()) + 1, match[2]


def resolve(root, site, source, target, repository='geoknoesis/kastor'):
    target = html.unescape(target.strip('<>'))
    liquid = LIQUID_URL.fullmatch(target)
    if liquid:
        target = liquid[2]
    if '{{' in target or '{%' in target:
        return None, None  # dynamic template, checked by the site build
    parsed = urlsplit(target)
    for kind in ['blob', 'tree']:
        repository_prefix = f'https://github.com/{repository}/{kind}/main/'
        if target.startswith(repository_prefix):
            relative = unquote(parsed.path.split(f'/{kind}/main/', 1)[1])
            destination = (root / relative).resolve()
            if destination.is_dir() and (destination / 'README.md').exists():
                destination /= 'README.md'
            return destination, unquote(parsed.fragment)
    if parsed.scheme or parsed.netloc:
        return None, None
    name = unquote(parsed.path)
    base = site if name.startswith('/') and site and source.is_relative_to(site) else source.parent
    destination = (base / name.lstrip('/')).resolve() if name else source
    if not destination.is_relative_to(root):
        return destination, unquote(parsed.fragment)
    if not destination.exists() and destination.suffix == '.html':
        destination = destination.with_suffix('.md')
    if destination.is_dir():
        destination = next((destination / p for p in ['index.html', 'index.md', 'README.md']
                            if (destination / p).is_file()), destination)
    return destination, unquote(parsed.fragment)


def check(root, site_name='docs', repository='geoknoesis/kastor'):
    root = Path(root).resolve()
    site = root / site_name if site_name and (root / site_name).is_dir() else None
    paths = documents(root)
    texts = {p: p.read_text(encoding='utf-8') for p in paths}
    ids = {p: anchors(text) for p, text in texts.items()}
    problems = []; checked = 0
    for path, text in texts.items():
        _, unclosed = visible(text)
        if unclosed:
            problems.append(f'{path.relative_to(root)}:{unclosed}: unclosed code fence')
        for line, target in links(text):
            if target.startswith('!undefined-reference:'):
                problems.append(f'{path.relative_to(root)}:{line}: {target[1:]}'); continue
            destination, anchor = resolve(root, site, path, target, repository)
            if destination is None:
                continue
            checked += 1
            if not destination.is_relative_to(root) or not destination.exists():
                problems.append(f'{path.relative_to(root)}:{line}: missing target {target}')
            elif anchor and destination in ids and anchor not in ids[destination]:
                problems.append(f'{path.relative_to(root)}:{line}: missing heading #{anchor} in {target}')
    navigation = site / '_data/navigation.yml' if site else None
    if navigation and navigation.exists():
        for number, line in enumerate(navigation.read_text(encoding='utf-8').splitlines(), 1):
            match = re.match(r'\s*(?:-\s*)?url:\s*[\'"]?(/[^\'"\s]*)', line)
            if match:
                destination, _ = resolve(root, site, site / 'index.html', match[1])
                checked += 1
                if destination is None or not destination.exists():
                    problems.append(f'{navigation.relative_to(root)}:{number}: missing navigation target {match[1]}')
    return {'documents': len(paths), 'localLinks': checked, 'problems': problems}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--site', default='docs')
    parser.add_argument('--json', type=Path)
    parser.add_argument('--rendered', type=Path, help='Check an explicitly built HTML site instead of sources')
    parser.add_argument('--baseurl', default='', help='Project-site prefix, for example /kastor')
    parser.add_argument('--repository', default='geoknoesis/kastor', help='Validate self-repository source URLs locally too')
    options = parser.parse_args()
    report = check_rendered(options.rendered, options.baseurl) if options.rendered else check(options.root, options.site, options.repository)
    if options.json:
        options.json.parent.mkdir(parents=True, exist_ok=True)
        options.json.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(f"{report['documents']} documents, {report['localLinks']} local links; {len(report['problems'])} problems")
    for problem in report['problems']:
        print(problem)
    return bool(report['problems'])


class HtmlDocument(HTMLParser):
    def __init__(self, text):
        super().__init__()
        self.ids = set()
        self.targets = []
        self.feed(text)

    def handle_starttag(self, tag, attributes):
        attributes = dict(attributes)
        if attributes.get('id'):
            self.ids.add(attributes['id'])
        if tag == 'a' and attributes.get('name'):
            self.ids.add(attributes['name'])
        for key in ['href', 'src']:
            if attributes.get(key):
                self.targets.append((self.getpos()[0], attributes[key]))


def check_rendered(directory, baseurl=''):
    root = Path(directory).resolve()
    pages = {p: HtmlDocument(p.read_text(encoding='utf-8')) for p in root.rglob('*.html')}
    problems = []
    checked = 0
    for page, document in pages.items():
        for line, target in document.targets:
            parsed = urlsplit(target)
            if parsed.scheme or parsed.netloc:
                continue
            name = unquote(parsed.path)
            if name.startswith('/'):
                if baseurl and (name == baseurl or name.startswith(baseurl + '/')):
                    name = name[len(baseurl):]
                destination = (root / name.lstrip('/')).resolve()
            else:
                destination = (page.parent / name).resolve() if name else page
            if destination.is_dir():
                destination /= 'index.html'
            checked += 1
            if not destination.is_relative_to(root) or not destination.exists():
                problems.append(f'{page.relative_to(root)}:{line}: missing target {target}')
            elif parsed.fragment and destination in pages and unquote(parsed.fragment) not in pages[destination].ids:
                problems.append(f'{page.relative_to(root)}:{line}: missing heading #{parsed.fragment} in {target}')
    return {'documents': len(pages), 'localLinks': checked, 'problems': problems}


if __name__ == '__main__':
    raise SystemExit(main())
