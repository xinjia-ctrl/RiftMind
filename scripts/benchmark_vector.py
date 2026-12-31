"""Opt-in local BGE + disposable pgvector load test. No player or cloud credentials."""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import time
from urllib.parse import urlencode

import verify_release as checks


@contextmanager
def encoder():
    cache = checks.ROOT/'.knowledge'
    python = cache/'env/bin/python'
    model = cache/'model'
    for line in (checks.ROOT/'knowledge/checksums.txt').read_text().splitlines():
        digest, name = line.split()
        if not python.is_file() or not (model/name).is_file() or checks.evidence.digest(model/name) != digest:
            raise SystemExit('请先用 knowledge.command 准备本地 BGE 环境和匹配的权重')
    with tempfile.TemporaryDirectory() as tmp:
        log = Path(tmp)/'encoder.log'
        with log.open('w') as out:
            proc = subprocess.Popen([python, checks.ROOT/'knowledge/embed.py', model], cwd=tmp,
                                    env={'PATH': os.environ['PATH']}, stdout=out)
        try:
            # Only trust readiness from our own child after it has bound the loopback port.
            for _ in range(600):
                if proc.poll() is not None:
                    break
                if 'BGE ready' in log.read_text():
                    yield proc
                    return
                time.sleep(.1)
            raise RuntimeError('BGE 启动失败，请检查依赖并确认 18166 端口空闲')
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait(timeout=10)


@contextmanager
def database():
    password = secrets.token_hex(24)
    container = subprocess.check_output([
        'docker','run','-d','--rm','-p','127.0.0.1::5432','-e','POSTGRES_DB=riftmind_smoke',
        '-e','POSTGRES_USER=riftmind','-e','POSTGRES_PASSWORD','pgvector/pgvector:pg17'],
        env={**os.environ, 'POSTGRES_PASSWORD':password}, text=True).strip()
    try:
        for _ in range(90):
            if subprocess.call(['docker','exec',container,'pg_isready','-h','127.0.0.1','-U','riftmind',
                                '-d','riftmind_smoke'], stdout=subprocess.DEVNULL) == 0:
                address = subprocess.check_output(['docker','port',container,'5432/tcp'],text=True)
                yield int(address.split(':')[1]), password
                return
            time.sleep(1)
        raise RuntimeError('临时 pgvector 启动超时')
    finally:
        subprocess.run(['docker','stop','-t','5',container], check=True, stdout=subprocess.DEVNULL)


def search(port, question):
    return checks.request(port, 'knowledge?'+urlencode(dict(q=question)))


def benchmark(port, workers, count):
    questions = list(dict.fromkeys(q for q, _ in checks.catalog_cases(checks.request(port,'catalog'))))
    if len(questions) < count+10:
        raise ValueError('可用的不同模板题不足')
    deadline = time.monotonic()+600
    while True:
        result = search(port, questions[-1])
        if result['mode']=='hybrid' and result['hits']:
            break
        if result['mode']!='indexing' or time.monotonic()>deadline:
            raise RuntimeError('向量索引未就绪或检索已回退')
        time.sleep(.5)
    for question in questions[-10:]:
        result = search(port, question)
        if result['mode']!='hybrid' or not result['hits']:
            raise RuntimeError('混合检索预热失败')

    modes = [None]*count

    def operation(i):
        response = search(port,questions[i])
        modes[i] = response['mode']
        if modes[i]!='hybrid' or not response['hits']:
            raise RuntimeError('回退或空结果')

    stats = checks.measure(operation,count,workers,None,warmup=0)
    stats['fallbacks'] = sum(mode in ('keyword','indexing') for mode in modes)
    return stats


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--workers', type=int, default=2)
    parser.add_argument('--requests', type=int, default=200)
    args = parser.parse_args()
    if not 1 <= args.workers <= 16 or not 100 <= args.requests <= 290:
        parser.error('并发数为 1–16，请求数为 100–290')
    output = checks.TARGET/'vector-load.json'
    output.unlink(missing_ok=True)
    jar = checks.evidence.digest(checks.JAR)
    with encoder() as proc, database() as db, checks.server(vector_db=db) as port:
        stats = benchmark(port,args.workers,args.requests)
        if proc.poll() is not None or checks.evidence.digest(checks.JAR)!=jar:
            raise RuntimeError('编码进程退出或构建产物已变化')
    report = dict(time=datetime.now(timezone.utc).isoformat(), jar_sha256=jar,
                  model='bge-small-zh-v1.5', hybrid=stats)
    output.write_text(json.dumps(report,indent=2)+'\n')
    print(report)
    return 0 if stats['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
