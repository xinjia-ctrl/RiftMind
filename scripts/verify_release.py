"""7.4 offline HTTP checks. No API credentials, production storage or paid model calls."""
import argparse
import release_evidence as evidence
import csv
import xml.etree.ElementTree as ET
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from datetime import datetime, timezone
import http.client
import json
import math
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time
from urllib.parse import urlencode

ROOT = Path(__file__).resolve().parents[1]
TARGET = ROOT / 'server/target'
JAR = TARGET / 'riftmind-7.4.0.jar'


@contextmanager
def server(*, vector_db=None):
    if not JAR.is_file():
        raise SystemExit('请先在 server 目录运行 mvn package')
    with tempfile.TemporaryDirectory() as tmp:
        log = Path(tmp) / 'startup.log'
        env = {k: os.environ[k] for k in ('PATH', 'JAVA_HOME') if k in os.environ}
        if vector_db is not None:
            port, password = vector_db
            env.update(RIFTMIND_PG_URL=f'jdbc:postgresql://127.0.0.1:{int(port)}/riftmind_smoke',
                       RIFTMIND_PG_USER='riftmind', RIFTMIND_PG_PASSWORD=password)
        with log.open('w') as out:
            proc = subprocess.Popen(['java', '-jar', str(JAR), '--server.port=0'], cwd=tmp,
                                    env=env, stdout=out, stderr=subprocess.STDOUT)
        try:
            for _ in range(450):
                match = re.search(r'Tomcat started on port (\d+)', log.read_text(errors='replace'))
                if match:
                    yield int(match[1])
                    return
                if proc.poll() is not None:
                    break
                time.sleep(.1)
            raise RuntimeError('临时实例启动失败')
        finally:
            if proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()


def request(port, path, body=None):
    conn = http.client.HTTPConnection('127.0.0.1', port, timeout=15)
    try:
        conn.request('GET' if body is None else 'POST', '/api/v1/'+path,
                     None if body is None else json.dumps(body),
                     {'Content-Type': 'application/json', 'Origin': f'http://127.0.0.1:{port}'})
        response = conn.getresponse()
        if response.status != 200:
            raise RuntimeError(f'HTTP {response.status}')
        data = response.read().decode()
        return data if path == 'coach' else json.loads(data)
    finally:
        conn.close()


def catalog_cases(catalog):
    names = {h['id']: h['name'] for h in catalog['heroes']}
    for i, (hero, name) in enumerate(names.items()):
        kind = ('打法', '连招', '团战', '出装', '符文', '加点')[i % 6]
        yield f'请介绍{name}的{kind}', f'{hero}/{kind}'
    for i, pair in enumerate(catalog['matches']):
        a, b = pair['ally'], pair['enemy']
        stage = ('开局', '三级', '六级', '撤退')[i % 4]
        yield f"我玩{names[a]}打{names[b]}，对线{stage}怎么处理", f'{a}/vs/{b}/{i%4}'


def normalize(question):
    return re.sub('[^a-z0-9一-龥]', '', question.lower()).replace('3级', '三级').replace(
        '6级', '六级').replace('ban', '禁用').replace('打团', '团战').replace('怎么出装备', '出装').replace('怎么防抓', '防抓')


def blind_cases(lines, development, valid_ids):
    seen = {normalize(q) for q in development}
    result = []
    for i, line in enumerate(lines, 1):
        fields = line.split('\t')
        if len(fields) != 2:
            raise ValueError(f'第 {i} 行需要两列')
        question, expected = map(str.strip, fields)
        key = normalize(question)
        if not key or key in seen or len(question) > 120 or expected not in valid_ids:
            raise ValueError(f'第 {i} 行重复、问题无效或标签不在知识库中')
        seen.add(key)
        result.append((question, expected))
    if len(result) < 100:
        raise ValueError('盲测至少需要 100 个独立问题')
    return result


def first_source(stream):
    first, done = None, False
    for block in stream.split('\n\n'):
        event, _, data = block.partition('\ndata: ')
        if event == 'event: sources' and first is None:
            docs = json.loads(data)
            first = docs[0]['id'] if docs else ''
        if event == 'event: done':
            done = json.loads(data) is True
    if not done:
        raise RuntimeError('教练响应未完整结束')
    return first


def evaluate(port, cases, blind=False):
    hits = 0
    if blind:
        labels = Counter()
        groups = {name: dict(total=0,hits=0) for name in ('guide','matchup')}
    for i, (question, expected) in enumerate(cases, 1):
        actual = first_source(request(port, 'coach', {'question': question}))
        hits += actual == expected
        if blind:
            labels[expected] += 1
            group = groups['matchup' if '/vs/' in expected else 'guide']
            group['total'] += 1
            group['hits'] += actual == expected
        elif actual != expected:
            print('catalog miss', i, expected, actual)
    result = dict(total=len(cases), hits=hits)
    if blind:
        result.update(groups=groups, distinct_labels=len(labels),
                      distinct_heroes=len({label.split('/')[0] for label in labels}),
                      largest_label_count=max(labels.values(),default=0))
    return result


def percentile(values, fraction):
    return sorted(values)[math.ceil(len(values)*fraction)-1]


def measure(operation, count, workers, limit_ms, *, warmup=10):
    for i in range(warmup):
        operation(i)

    def run(i):
        start = time.perf_counter()
        try:
            operation(i)
        except (OSError, RuntimeError, ValueError, KeyError, IndexError, http.client.HTTPException):
            return None
        return (time.perf_counter()-start)*1000

    with ThreadPoolExecutor(max_workers=workers) as pool:
        start = time.perf_counter()
        samples = [v for v in pool.map(run, range(count)) if v is not None]
        elapsed = time.perf_counter()-start
    stats = {f'p{p}_ms': round(percentile(samples, p/100), 3) if samples else None for p in (50,95,99)}
    return dict(**stats, requests=count, errors=count-len(samples), workers=workers,
                success_rps=round(len(samples)/elapsed, 2), limit_ms=limit_ms,
                passed=len(samples)==count and (limit_ms is None or percentile(samples,.95)<=limit_ms))


def benchmark(port, count, workers):
    questions = [line.split('\t')[0] for line in (ROOT/'knowledge/cases.tsv').read_text().splitlines()]

    def search(i):
        query = urlencode(dict(q=questions[i % len(questions)], keywordOnly='true'))
        if not request(port, 'knowledge?'+query)['hits']:
            raise RuntimeError('无检索结果')

    def review(i):
        hero, enemy, role = [('XinZhao','Amumu','JUNGLE'), ('Gnar','Camille','TOP'),
                             ('MissFortune','Xayah','BOTTOM'), ('Ahri','Akali','MIDDLE')][i % 4]
        result = request(port, 'coach/review', dict(champion=hero, opponent=enemy, role=role,
            kills=2, deaths=3, assists=4, windowDeaths=i%3, enemyObjectives=i%2, drop=500,
            csChange=-10, previous=0, previousEarly=0, early=False))
        advice = result['advice']
        if advice['source']['hero'] != hero or not advice['action'].strip():
            raise RuntimeError('复盘证据不匹配')

    return {name: measure(task, count, workers, limit)
            for name, task, limit in [('search',search,300), ('review',review,1000)]}


SCENARIOS = {
    'browser-checks.json': {'training-persistence','patch-preview','guide-version','react',
                            'investigation','journey','archive','mobile'},
    'account-checks.json': {'account-recovery','workspace-sync','account-isolation'},
}
REQUIRED_SUITES = {'riftmind.'+name+'Test' for name in (
    'DomainBoundary','BackgroundReviews','Editor','ExternalSmoke','GuideApi','JdbcTransaction','Planner',
    'QuotaContext','Regression','ReviewInvestigation','ReviewJobState','RiotHistory',
    'SqlCatalog','access.AccountRoutes','access.Accounts','access.LocalAccess','access.Protection','training.TrainingBackup')}
REQUIRED_CASES = {('riftmind.access.AccountRoutesTest','everyMappingHasAnExplicitPolicy'),
                  ('riftmind.training.TrainingBackupTest','concurrentEncryptedBackups'),
                  ('riftmind.access.ProtectionTest','workspaceAndQuotaShareOneDatabaseUnderContention'),
                  ('riftmind.DomainBoundaryTest','compiledDependencies'),
                  ('riftmind.RegressionTest','redis'), ('riftmind.ExternalSmokeTest','pgvectorIndex'),
                  ('riftmind.ExternalSmokeTest','mysqlCatalog'),
                  ('riftmind.ReviewInvestigationTest','patchCautionsUseOriginalGameNumber')}


def integrated(target, version):
    manifest = json.loads((target/evidence.MANIFEST).read_text())
    evidence.validate(target,version,manifest)
    scenarios = []
    for file,required in SCENARIOS.items():
        names = json.loads((target/file).read_text())['scenarios']
        if not isinstance(names,list) or len(names)!=len(required) or set(names)!=required:
            raise ValueError(f'{file} 浏览器场景清单不匹配')
        scenarios.extend(names)
    browser = dict(version=version, scenarios=scenarios)
    counts = dict(tests=0, failures=0, errors=0, skipped=0)
    suites, cases = set(), set()
    for file in (target/'surefire-reports').glob('TEST-*.xml'):
        suite = ET.parse(file).getroot()
        name = suite.attrib['name']
        if name in suites or file.name != f'TEST-{name}.xml':
            raise ValueError('Java 套件重复或报告文件名不符')
        executed = [case for case in suite.findall('testcase') if case.find('skipped') is None]
        if executed:
            suites.add(name)
            cases.update((name,case.attrib['name']) for case in executed)
        for key in counts:
            counts[key] += int(suite.attrib[key])
    if not REQUIRED_SUITES <= suites or not REQUIRED_CASES <= cases:
        raise ValueError('必跑 Java 套件或用例未执行')
    counter = ET.parse(target/'site/jacoco/jacoco.xml').find("counter[@type='LINE']")
    covered, missed = (int(counter.attrib[key]) for key in ('covered', 'missed'))
    counts['lineCoverage'] = round(100 * covered / (covered + missed), 2)
    with (target/'coach-eval.tsv').open() as file:
        coach = {row['dataset']: {key: int(row[key]) for key in ('direct','coach','total')}
                 for row in csv.DictReader(file, delimiter='\t')}
    passed = (counts['tests'] > counts['skipped'] and not counts['errors'] and not counts['failures']
              and covered * 100 >= (covered + missed) * 85
              and all(key in coach and coach[key]['coach'] == coach[key]['total'] >= minimum
                      for key, minimum in [('cases',48),('paraphrases',28),('routing',24)]))
    return dict(browser=browser, java=counts, coach=coach, passed=passed,
                run=manifest['run'], revision=manifest['revision'], jar_sha256=manifest['build'][JAR.name])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--requests', type=int, default=200)
    parser.add_argument('--workers', type=int, default=4)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--blind', type=Path)
    mode.add_argument('--integrated', action='store_true')
    args = parser.parse_args()
    if not 100 <= args.requests <= 10000 or not 1 <= args.workers <= 16:
        parser.error('请求数为 100–10000，并发数为 1–16')
    output = TARGET / ('blind-62.json' if args.blind else 'verification-62.json')
    output.unlink(missing_ok=True)
    report = dict(time=datetime.now(timezone.utc).isoformat(), artifact=JAR.name)
    if args.integrated:
        version = json.loads((ROOT/'web/package.json').read_text())['version']
        report['integration'] = integrated(TARGET,version)
    if args.blind:
        report['jar_sha256'] = evidence.digest(JAR)
    with server() as port:
        catalog = request(port, 'catalog')
        cases = list(catalog_cases(catalog))
        if args.blind:
            path = args.blind.resolve()
            if ROOT in path.parents:
                parser.error('请由独立评测者提供仓库外的盲测文件')
            known = [q for q, _ in cases]
            for file in (ROOT/'knowledge').glob('*.tsv'):
                known.extend(line.split('\t')[0] for line in file.read_text().splitlines())
            ids = {h['id']+'/'+k for h in catalog['heroes'] for k in ('打法','连招','团战','出装','符文','加点')}
            ids.update(f"{m['ally']}/vs/{m['enemy']}/{i}" for m in catalog['matches'] for i in range(4))
            data = blind_cases(path.read_text(encoding='utf-8-sig').splitlines(), known, ids)
            report['blind'] = evaluate(port,data,True)
            if evidence.digest(JAR) != report['jar_sha256']:
                raise ValueError('盲测期间构建产物发生变化')
            passed = report['blind']['hits']*100 >= len(data)*95
        else:
            report['catalog'] = evaluate(port,cases)
            # Public development questions are deliberately excluded from independent blind input.
            challenge = [line.split('\t') for line in (ROOT/'knowledge/challenge73.tsv').read_text().splitlines()]
            report['challenge73'] = evaluate(port,challenge)
            report['load'] = benchmark(port,args.requests,args.workers)
            passed = report['challenge73']['hits']==len(challenge)>=24 and len(cases)>=300 and report['catalog']['hits']==len(cases) and all(
                v['passed'] for v in report['load'].values())
    if args.integrated:
        if integrated(TARGET,version) != report['integration']:
            raise ValueError('压测期间验收批次发生变化')
        report['scope'] = 'Automated regression only. Independent blind and 50-match replay are separate evaluations.'
        passed = passed and report['integration']['passed']
    report['passed'] = passed
    output.write_text(json.dumps(report,indent=2)+'\n')
    print(report)
    return 0 if passed else 1


if __name__ == '__main__':
    raise SystemExit(main())
