"""Fixed regression set. Compare the two modes against the same local catalog."""
import argparse
import json
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import urlopen

def load_cases(filename):
    return [line.split("\t") for line in Path(__file__).with_name(filename).read_text(encoding="utf-8").splitlines()]


def evaluate(port, mode, cases):
    ranks = []
    for question, target in cases:
        params = {"q": question, "keywordOnly": str(mode == "keyword").lower()}
        url = f"http://127.0.0.1:{port}/api/v1/knowledge?" + urlencode(params)
        with urlopen(url, timeout=15) as response:
            result = json.load(response)
        if result["mode"] != mode:
            raise SystemExit(f"需要 {mode}，实际为 {result['mode']}，停止统计。")
        ids = [d["id"] for d in result["hits"][:6]]
        rank = next((i for i, doc in enumerate(ids, 1)
                     if (doc.startswith(target) if target.endswith("/") else doc == target)), 0)
        ranks.append(rank)
        if rank != 1:
            print(question, "目标排名", rank or "未命中", ids[:3])
    first = ranks.count(1)
    top3 = sum(0 < r <= 3 for r in ranks)
    mrr = sum(1 / r for r in ranks if r) / len(ranks)
    print(f"{mode} 首条 {first}/{len(ranks)}，前三 {top3}/{len(ranks)}，MRR@6 {mrr:.4f}")
    return top3 == len(ranks)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8098)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--hybrid", action="store_true")
    group.add_argument("--compare", action="store_true")
    args = parser.parse_args()
    modes = ["keyword", "hybrid"] if args.compare else ["hybrid" if args.hybrid else "keyword"]
    print("回归集")
    passed = [evaluate(args.port, mode, load_cases("cases.tsv")) for mode in modes]
    print("独立改写集（观察指标，不设通过门槛）")
    for mode in modes:
        evaluate(args.port, mode, load_cases("paraphrases.tsv"))
    raise SystemExit(0 if all(passed) else 1)
