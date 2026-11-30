"""Gate dependency advice, module test populations, opt-in coverage, and lockfile hygiene against reviewed policies."""
import argparse
import json
import os
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
LOCKFILE_IGNORED_DIRS = {".git", ".gradle", ".kotlin", "build", "_site", "node_modules", "vendor", "__pycache__"}


def dependency_findings(report):
    findings = set()
    for project in report['projectAdvice']:
        path = project['projectPath']
        for advice in project['dependencyAdvice']:
            findings.add((path, advice['coordinates']['identifier'], advice.get('fromConfiguration', ''), advice.get('toConfiguration', '')))
        for advice in project.get('pluginAdvice', []):
            findings.add((path, advice['redundantPlugin'], 'plugin', ''))
    return findings


def dependencies(report, policy):
    allowed = set()
    for entry in policy['entries']:
        if not entry.get('reason', '').strip():
            raise ValueError('Every dependency exception needs a reason')
        key = tuple(entry[k] for k in ['project', 'dependency', 'from', 'to'])
        if key in allowed:
            raise ValueError(f'Duplicate dependency exception: {key}')
        allowed.add(key)
    actual = dependency_findings(report)
    unexpected = actual - allowed
    if unexpected:
        raise ValueError('Unreviewed dependency advice:\n' + '\n'.join(map(str, sorted(unexpected))))
    # A stale exception would silently accept the advice if it came back; remove it once the advice is gone.
    inactive = allowed - actual
    if inactive:
        raise ValueError('Inactive dependency exceptions (the advice is gone; remove them):\n'
                         + '\n'.join(map(str, sorted(inactive))))
    print(f'Dependency gate: {len(actual)} reviewed exceptions, all active')


def tests(directory, policy):
    # Every module that produced test results needs a floor, or a new module's tests are not gated at all.
    tested = sorted(path.parent.parent.parent.relative_to(directory).as_posix()
                    for path in directory.glob('**/test-results/test/TEST-*.xml'))
    # `excluded` names modules whose `test` task is gated elsewhere (for example the full corpus), with a reason.
    excluded = policy.get('excluded', {})
    if any(not str(reason).strip() for reason in excluded.values()):
        raise ValueError('Every excluded module needs a reason')
    unlisted = sorted(set(tested) - set(policy['modules']) - set(excluded))
    if unlisted:
        raise ValueError('Modules with test results but no floor in the policy: ' + ', '.join(unlisted))
    for module, minimum in policy['modules'].items():
        reports = list((directory / module / 'test-results/test').glob('TEST-*.xml'))
        executed = 0
        for report in reports:
            suite = ET.parse(report).getroot()
            cases = suite.findall('testcase')
            if int(suite.get('tests', 0)) != len(cases):
                raise ValueError(f'Invalid test count: {report}')
            if any(c.find('failure') is not None or c.find('error') is not None for c in cases):
                raise ValueError(f'Failed tests: {report}')
            executed += sum(c.find('skipped') is None for c in cases)
        if executed < minimum:
            raise ValueError(f'{module}: {executed} executed tests; expected at least {minimum}')
        print(f'{module}: {executed} executed, minimum {minimum}')


def coverage(directory, policy):
    for module, limits in policy['modules'].items():
        report = directory / module / 'reports/jacoco/test/jacocoTestReport.xml'
        counters = {c.get('type'): c for c in ET.parse(report).getroot().findall('counter')}
        for kind, minimum in limits.items():
            counter = counters.get(kind.upper())
            if counter is None:
                raise ValueError(f'Missing {kind} counter: {report}')
            covered, missed = int(counter.get('covered')), int(counter.get('missed'))
            if covered < 0 or missed < 0 or covered + missed == 0:
                raise ValueError(f'Empty or invalid {kind} counter: {report}')
            ratio = covered / (covered + missed)
            if ratio < minimum:
                raise ValueError(f'{module}: {kind} coverage {ratio:.1%}; expected {minimum:.1%}')
            print(f'{module}: {kind} {ratio:.1%}, minimum {minimum:.1%}')


def lockfiles(directory):
    """Fail if any gradle.lockfile sits outside root, gradle/build-platform, or a module with build.gradle.kts."""
    root = Path(directory).resolve()
    found = []
    orphans = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(
            name for name in dirnames
            if name not in LOCKFILE_IGNORED_DIRS and not name.startswith(".venv")
        )
        if "gradle.lockfile" in filenames:
            parent = Path(dirpath)
            rel_parent = parent.relative_to(root).as_posix()
            rel_lock = (parent / "gradle.lockfile").relative_to(root).as_posix()
            found.append(rel_lock)
            allowed = (
                rel_parent == "."
                or rel_parent == "gradle/build-platform"
                or (parent / "build.gradle.kts").is_file()
            )
            if not allowed:
                orphans.append(rel_lock)
    if orphans:
        raise ValueError(
            "Orphan gradle.lockfile(s) without build.gradle.kts:\n  " + "\n  ".join(sorted(orphans))
        )
    print(f"Lockfiles gate: {len(found)} gradle.lockfile(s) verified, 0 orphans")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('gate', choices=['dependencies', 'tests', 'coverage', 'lockfiles'])
    parser.add_argument('input', type=Path)
    parser.add_argument('policy', type=Path, nargs='?')
    args = parser.parse_args()
    try:
        if args.gate == 'lockfiles':
            lockfiles(args.input)
            return
        if args.policy is None:
            raise ValueError(f"Gate '{args.gate}' requires a policy file")
        policy = json.loads(args.policy.read_text(encoding='utf-8'))
        if args.gate == 'dependencies':
            dependencies(json.loads(args.input.read_text(encoding='utf-8')), policy)
        elif args.gate == 'tests':
            tests(args.input, policy)
        else:
            coverage(args.input, policy)
    except (ValueError, FileNotFoundError, ET.ParseError) as failure:
        raise SystemExit(str(failure)) from failure


if __name__ == '__main__':
    main()
