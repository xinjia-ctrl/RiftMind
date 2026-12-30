"""Bind a clean Maven build and both browser suites to one integration run."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parents[1]
TARGET = ROOT / 'server/target'
MANIFEST = 'integration-manifest.json'
BROWSERS = ('browser-checks.json', 'account-checks.json')


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def source():
    # Include working-tree edits and new sources, including checkouts without .git.
    commit = subprocess.check_output(['git','rev-parse','HEAD'], cwd=ROOT, text=True).strip() \
        if (ROOT/'.git').exists() else None
    paths = set()
    for pattern in ('web/src/**/*', 'web/*.mjs','web/*.json','web/*.ts','web/*.html', 'server/src/**/*', 'server/*.py','server/pom.xml','server/run.command','server/Dockerfile', 'scripts/*.py',
                    'scripts/*.sh','knowledge/*.tsv','knowledge/*.py','mcp/*.mjs','mcp/*.json',
                    '*.command','index.html','.github/workflows/*.yml'):
        paths.update(p for p in ROOT.glob(pattern) if p.is_file() and not p.is_symlink())
    entries = [(str(p.relative_to(ROOT)),digest(p)) for p in sorted(paths)]
    return dict(commit=commit, source=hashlib.sha256(json.dumps(entries).encode()).hexdigest())


def build_files(target,version):
    files = [target/f'riftmind-{version}.jar', target/'site/jacoco/jacoco.xml', target/'coach-eval.tsv']
    files.extend(sorted((target/'surefire-reports').glob('TEST-*.xml')))
    return {str(p.relative_to(target)):digest(p) for p in files}


def validate(target,version,manifest):
    if manifest['version'] != version or manifest['revision'] != source():
        raise ValueError('代码或版本已变化，请重跑集成验收')
    if manifest['build'] != build_files(target,version):
        raise ValueError('构建产物或 Java 报告已变化')
    if not manifest['run']:
        raise ValueError('缺少集成批次')
    for name in BROWSERS:
        path = target/name
        data = json.loads(path.read_text())
        if data['run'] != manifest['run'] or data['version'] != version or digest(path) != manifest['browser'][name]:
            raise ValueError('浏览器报告与构建批次不匹配')


def main(stage):
    version = json.loads((ROOT/'web/package.json').read_text())['version']
    path = TARGET/MANIFEST
    if stage == 'begin':
        path.unlink(missing_ok=True)
        (TARGET/'verification-62.json').unlink(missing_ok=True)
        print(json.dumps(dict(run=uuid.uuid4().hex, revision=source(), version=version)))
        return
    manifest = json.loads(os.environ['RIFTMIND_BUILD'])
    if stage == 'built':
        # Maven clean verify has removed all previous reports.
        manifest['build'] = build_files(TARGET,version)
        print(json.dumps(manifest))
    elif stage == 'finish':
        manifest['browser'] = {name:digest(TARGET/name) for name in BROWSERS}
        validate(TARGET,version,manifest)
        path.write_text(json.dumps(manifest,indent=2)+'\n')
    else:
        raise ValueError(stage)


if __name__ == '__main__':
    main(sys.argv[1])
