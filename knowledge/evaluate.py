"""Small fixed retrieval regression set, not a benchmark of overall game knowledge."""
import argparse
import json
from urllib.parse import urlencode
from urllib.request import urlopen

cases = [
    ("纳尔打青钢影6级后", "Gnar/vs/Camille/2"),
    ("青钢影打纳尔撤退", "Camille/vs/Gnar/3"),
    ("剑魔打蒙多三级", "Aatrox/vs/DrMundo/1"),
    ("蒙多建议ban谁", "DrMundo/ban/"),
    ("谁克制蒙多", "DrMundo/pick/"),
    ("盲僧怎么防抓", "LeeSin/防抓"),
    ("怎么躲盲僧的天音波", "LeeSin/防抓"),
    ("兰博团战", "Rumble/团战"),
    ("纳尔怎么接技能", "Gnar/连招"),
    ("小纳尔变大怎么开团", "Gnar/团战"),
    ("阿狸出装", "Ahri/出装"),
    ("青钢影符文", "Camille/符文"),
]

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=8098)
parser.add_argument("--hybrid", action="store_true")
args = parser.parse_args()
first = top3 = 0
for question, target in cases:
    url = f"http://127.0.0.1:{args.port}/api/v1/knowledge?" + urlencode({"q": question})
    with urlopen(url, timeout=10) as response:
        result = json.load(response)
    ids = [d["id"] for d in result["hits"][:3]]
    if args.hybrid and result["mode"] != "hybrid":
        raise SystemExit("向量检索未就绪：" + result["mode"])
    first += bool(ids and ids[0].startswith(target))
    top3 += any(i.startswith(target) for i in ids)
    print(question, result["mode"], ids)
print(f"首条命中 {first}/{len(cases)}，前三命中 {top3}/{len(cases)}")
if top3 != len(cases):
    raise SystemExit(1)
