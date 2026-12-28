"""Paired six-way retrieval comparisons on labelled local queries only."""
import argparse
import json
import math
from pathlib import Path
from tempfile import NamedTemporaryFile

from evaluate import intent, load_cases, metrics


CHANNELS = ("lexical", "hybrid")
STAGES = ("plain", "rules", "bge")
MODES = [f"{channel}.{stage}" for channel in CHANNELS for stage in STAGES]
PAIRS = [(f"{c}.{left}", f"{c}.{right}") for c in CHANNELS
         for left, right in (("plain", "rules"), ("rules", "bge"))]
PAIRS += [(f"lexical.{s}", f"hybrid.{s}") for s in STAGES]


def rank_of(hits, target):
    if len(hits) > 6 or len(set(hits)) != len(hits):
        raise ValueError("Invalid top six")
    for rank, hit in enumerate(hits, 1):
        matches = hit.startswith(target) if target.endswith("/") else hit == target
        if matches:
            return rank
    return 0


def index_rows(rows, datasets):
    expected = {(name, q, target, c) for name, cases in datasets.items()
                for q, target in cases for c in CHANNELS}
    index = {}
    for row in rows:
        key = tuple(row[k] for k in ("dataset", "question", "target", "channel"))
        if key not in expected or key in index:
            raise ValueError(f"Duplicate or unknown observation: {key}")
        for stage in STAGES:
            if rank_of(row[stage + "_hits"], row["target"]) != row[stage]:
                raise ValueError(f"Inconsistent {stage} ranking: {key}")
        if len(row["plain_hits"]) > 1 and not row["model_called"]:
            raise ValueError(f"Missing model call: {key}")
        index[key] = row
    if expected != index.keys():
        raise ValueError("Incomplete ablation: missing paired observations")
    return index


def paired(before, after):
    if len(before) != len(after) or not before:
        raise ValueError("Expected equally sized non-empty samples")
    # Zero means absent from the first six, never better than rank one.
    changes = [(a or 7) - (b or 7) for a, b in zip(before, after)]
    return {"improved": sum(x > 0 for x in changes),
            "worse": sum(x < 0 for x in changes), "unchanged": changes.count(0),
            "top1_gained": sum(a != 1 and b == 1 for a, b in zip(before, after)),
            "top1_lost": sum(a == 1 and b != 1 for a, b in zip(before, after)),
            "delta_mrr": metrics(after)["mrr"] - metrics(before)["mrr"]}


def diagnose(row, stage):
    if row[stage] == 1:
        return "top1"
    if not row["in_scope"]:
        return "target_outside_scope"
    if stage != "plain" and row["plain"] == 1 and row[stage] != 1:
        return "lost_after_rerank"
    if not row["keyword_rank"] and not row["vector_rank"]:
        return "absent_from_channels"
    return "outside_top6" if not row[stage] else "lower_rank"


def analyze(raw, datasets):
    rows = raw["rows"]
    index = index_rows(rows, datasets)
    times = sorted(raw["rerank_ms"])
    if not times or len(times) != sum(row["model_called"] for row in rows):
        raise ValueError("Model call count mismatch")
    result = {"schema": 1, "rerank_calls": len(times),
              "rerank_p95_ms": times[math.ceil(.95 * len(times)) - 1], "sets": {}}
    for name, cases in datasets.items():
        ranks = {mode: [] for mode in MODES}
        details = []
        for q, target in cases:
            item = {"question": q, "target": target, "intent": intent(target), "channels": {}}
            for c in CHANNELS:
                row = index[name, q, target, c]
                item["channels"][c] = {k: v for k, v in row.items()
                                       if k not in ("dataset", "channel", "target", "question")}
                item["channels"][c]["diagnosis"] = {s: diagnose(row, s) for s in STAGES}
                for stage in STAGES:
                    ranks[f"{c}.{stage}"].append(row[stage])
            details.append(item)
        result["sets"][name] = {
            "n": len(cases), "metrics": {mode: metrics(values) for mode, values in ranks.items()},
            "changes": {a + " -> " + b: paired(ranks[a], ranks[b]) for a, b in PAIRS},
            "cases": details,
        }
    return result


def gate(report, mode):
    fixed = report["sets"]["cases"]
    scores = fixed["metrics"][mode]
    return fixed["n"] >= 48 and scores["top1"] >= fixed["n"] - 2 and scores["top3"] == fixed["n"]


def compare_previous(current, previous, mode):
    """Pair by labels even if the fixture order changed. Never silently drop a case."""
    if previous.get("schema") != current["schema"]:
        raise ValueError("Incompatible report schema")
    channel, stage = mode.split(".")
    comparisons = {}
    for name, cohort in current["sets"].items():
        old = previous["sets"][name]["cases"]
        by_key = {(c["question"], c["target"]): c for c in old}
        cases = cohort["cases"]
        keys = [(c["question"], c["target"]) for c in cases]
        if len(by_key) != len(old) or set(by_key) != set(keys):
            raise ValueError(f"Changed labels or sample set: {name}")
        before = [rank_of(by_key[k]["channels"][channel][stage + "_hits"], k[1]) for k in keys]
        after = [c["channels"][channel][stage] for c in cases]
        changes = paired(before, after)
        changes["regressions"] = [
            {"question": q, "target": target, "before": a, "after": b}
            for (q, target), a, b in zip(keys, before, after) if (a or 7) < (b or 7)
        ]
        comparisons[name] = changes
    return comparisons


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("observations", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--baseline", type=Path)
    parser.add_argument("--gate", choices=MODES, default="lexical.plain")
    args = parser.parse_args()
    datasets = {name: load_cases(name + ".tsv") for name in ("cases", "paraphrases")}
    result = analyze(json.loads(args.observations.read_text(encoding="utf-8")), datasets)
    passed = gate(result, args.gate)
    if args.baseline:
        previous = json.loads(args.baseline.read_text(encoding="utf-8"))
        changes = compare_previous(result, previous, args.gate)
        result["vs_previous"] = changes
        for name, delta in changes.items():
            print(f"{name} 相比历史结果，首位新增 {delta['top1_gained']}，丢失 {delta['top1_lost']}")
            for row in delta["regressions"]:
                print("  排名下降", row["question"], row["before"], "->", row["after"] or "未命中")
        passed = passed and changes["cases"]["top1_lost"] == 0
    result["gate"] = {"mode": args.gate, "passed": passed}
    for name, data in result["sets"].items():
        for mode, m in data["metrics"].items():
            print(f"{name} {mode} n={data['n']} Top1={m['top1']} Top3={m['top3']} "
                  f"Recall@6={m['recall6']} MRR@6={m['mrr']:.4f}")
        for label, delta in data["changes"].items():
            print(f"  {label} 改善 {delta['improved']} 下降 {delta['worse']} "
                  f"持平 {delta['unchanged']} ΔMRR={delta['delta_mrr']:+.4f}")
    with NamedTemporaryFile(mode="w", dir=args.output.parent, encoding="utf-8", delete=False) as tmp:
        json.dump(result, tmp, ensure_ascii=False, indent=2, allow_nan=False)
    Path(tmp.name).replace(args.output)
    print("固定集门槛", args.gate, "通过" if passed else "失败", args.output)
    raise SystemExit(0 if passed else 1)


if __name__ == "__main__":
    main()
