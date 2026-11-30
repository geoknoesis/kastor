"""Extract explicitly selected Markdown examples into compiled Kotlin fixtures.

Each module owns its manifest and fixtures. Complete applications can execute;
fragments use declared imports/setup; network examples can be compile-only. A
missing/duplicate marker, missing block or unsafe source path fails generation.
"""
import argparse
import json
import re
from pathlib import Path

BLOCK = re.compile(r'^```kotlin[^\n]*\n(.*?)^```\s*$', re.M | re.S)


def extract(root, selection):
    resolved_root = Path(root).resolve()
    path = (resolved_root / selection['file']).resolve()
    if not path.is_relative_to(resolved_root):
        raise ValueError('Documentation source must stay inside its owning repository/module')
    text = path.read_text(encoding='utf-8')
    if 'marker' in selection:
        marker = '<!-- doc-example: ' + selection['marker'] + ' -->'
        if text.count(marker) != 1:
            raise ValueError(f'{path}: expected exactly one {marker}')
        tail = text.split(marker, 1)[1]
        match = BLOCK.search(tail)
        if not match or tail[:match.start()].strip():
            raise ValueError(f'{path}: marker must immediately precede a Kotlin block')
        return match[1]
    blocks = list(BLOCK.finditer(text))
    index = selection['index']
    if not isinstance(index, int) or index < 0 or index >= len(blocks):
        raise ValueError(f'{path}: missing Kotlin block {index}')
    body = blocks[index][1]
    if 'startsWith' not in selection or not body.lstrip().startswith(selection['startsWith']):
        raise ValueError(f'{path}: block {index} changed; review its source selection')
    return body


def generate(root, manifest, output):
    root = Path(root).resolve()
    output = Path(output).resolve()
    if not output.is_relative_to(root / 'build'):
        raise ValueError('Generated documentation fixtures must stay inside the owning build directory')
    config = json.loads(Path(manifest).read_text(encoding='utf-8'))
    names = set()
    generated = {}
    calls = []
    for case in config['examples']:
        name = case['id']
        if not re.fullmatch(r'[a-z][a-z0-9_]*', name) or name in names:
            raise ValueError('Example IDs must be unique safe Kotlin package segments')
        names.add(name)
        imports = list(case.get('imports', []))
        bodies = []
        for selection in case['blocks']:
            body = extract(root, selection)
            for line in body.splitlines():
                if line.startswith('import '):
                    imports.append(line.removeprefix('import '))
            bodies.append('\n'.join(line for line in body.splitlines() if not line.startswith('import ')))
        package = 'documentation.generated.' + name
        source = '// Generated from documentation; edit the source example or its manifest.\n'
        source += 'package ' + package + '\n' + '\n'.join('import ' + i for i in dict.fromkeys(imports)) + '\n'
        content = case.get('prefix', '') + '\n' + '\n'.join(bodies) + '\n' + case.get('suffix', '')
        if case.get('topLevel', False):
            source += content
            entry = case.get('entry', 'main')
        else:
            source += '\ninternal fun example() {\n' + content + '\n}\n'
            entry = 'example'
        generated['Doc_' + name + '.kt'] = source
        if case.get('execute', True):
            calls.append(package + '.' + entry + '()')
    generated['DocumentationExamples.kt'] = ('package documentation.generated\n\npublic object DocumentationExamples {\n'
        '    @JvmStatic public fun main(args: Array<String>): Unit {\n' + '\n'.join('        ' + call for call in calls)
        + f'\n        println("Verified {len(calls)} executable documentation fixtures; {len(names)} compiled fixtures")\n'
        '    }\n}\n')
    output.mkdir(parents=True, exist_ok=True)
    for stale in output.glob('*.kt'):
        if stale.name not in generated:
            stale.unlink()
    for name, source in generated.items():
        (output / name).write_text(source, encoding='utf-8')
    return len(names), len(calls)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    options = parser.parse_args()
    total, runnable = generate(options.root, options.manifest, options.output)
    print(f'Extracted {total} Kotlin documentation fixtures ({runnable} executable)')


if __name__ == '__main__':
    main()
