"""Fixed retrieval regression set with per-intent metrics.

The sets are hand-labelled development examples, not a statistical estimate of
production accuracy. Only cases.tsv is a release gate; paraphrases are diagnostic.
"""
import argparse
import base64
import os
import json
from collections import defaultdict
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, ProxyHandler, build_opener


def load_cases(filename):
    cases = []
    seen = set()
    for number, line in enumerate(Path(__file__).with_name(filename).read_text(encoding="utf-8").splitlines(), 1):
        fields = line.split("\t")
        if len(fields) != 2 or not all(field.strip() for field in fields):
            raise SystemExit(f"{filename}:{number}: 每行必须包含问题和目标文档两列")
        question, target = fields
        if question in seen:
            raise SystemExit(f"{filename}:{number}: 重复问题 {question}")
        seen.add(question)
        cases.append((question, target))
    if not cases:
        raise SystemExit(f"{filename}: 评测集为空")
    return cases


def intent(target):
    if "/vs/" in target:
        return "对线"
    if "/ban/" in target:
        return "禁用"
    if "/pick/" in target:
        return "反选"
    return target.rsplit("/", 1)[-1]


def metrics(ranks):
    return {
        "top1": sum(rank == 1 for rank in ranks),
        "top3": sum(0 < rank <= 3 for rank in ranks),
        "recall6": sum(rank > 0 for rank in ranks),
        "mrr": sum(1 / rank for rank in ranks if rank) / len(ranks),
    }


def report(mode, cases, ranks):
    groups = defaultdict(list)
    for (_, target), rank in zip(cases, ranks):
        groups[intent(target)].append(rank)

    overall = metrics(ranks)
    print(
        f"{mode} n={len(ranks)} Top1={overall['top1']}/{len(ranks)} "
        f"Top3={overall['top3']}/{len(ranks)} Recall@6={overall['recall6']}/{len(ranks)} "
        f"MRR@6={overall['mrr']:.4f}"
    )
    group_mrr = []
    for name in sorted(groups):
        values = metrics(groups[name])
        group_mrr.append(values["mrr"])
        print(
            f"  {name}: n={len(groups[name])} Top1={values['top1']}/{len(groups[name])} "
            f"Top3={values['top3']}/{len(groups[name])} "
            f"Recall@6={values['recall6']}/{len(groups[name])} MRR@6={values['mrr']:.4f}"
        )
    print(f"  意图宏平均 MRR@6={sum(group_mrr) / len(group_mrr):.4f}")
    return overall


def evaluate(port, mode, cases):
    ranks = []
    for question, target in cases:
        params = {"q": question, "keywordOnly": str(mode == "keyword").lower()}
        url = f"http://127.0.0.1:{port}/api/v1/knowledge?" + urlencode(params)
        request = Request(url)
        token = os.getenv("RIFTMIND_LOCAL_TOKEN")
        if token:
            auth = base64.b64encode(("riftmind:" + token).encode()).decode()
            request.add_unredirected_header("Authorization", "Basic " + auth)
        with build_opener(ProxyHandler({})).open(request, timeout=15) as response:
            result = json.load(response)
        if result["mode"] != mode:
            raise SystemExit(f"需要 {mode}，实际为 {result['mode']}，停止统计。")
        ids = [doc["id"] for doc in result["hits"][:6]]
        rank = next((i for i, doc in enumerate(ids, 1)
                     if (doc.startswith(target) if target.endswith("/") else doc == target)), 0)
        ranks.append(rank)
        if rank != 1:
            print(question, "目标排名", rank or "未命中", ids[:3])
    summary = report(mode, cases, ranks)
    return summary["top3"] == len(cases)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8098)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--hybrid", action="store_true")
    group.add_argument("--compare", action="store_true")
    args = parser.parse_args()
    modes = ["keyword", "hybrid"] if args.compare else ["hybrid" if args.hybrid else "keyword"]
    print("固定回归集（Top3 全命中为通过门槛）")
    passed = [evaluate(args.port, mode, load_cases("cases.tsv")) for mode in modes]
    print("独立改写集（观察指标，不设通过门槛）")
    paraphrases = load_cases("paraphrases.tsv")
    for mode in modes:
        evaluate(args.port, mode, paraphrases)
    raise SystemExit(0 if all(passed) else 1)
