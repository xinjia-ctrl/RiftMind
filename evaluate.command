#!/bin/bash
# 对比已启动的本机知识库，不调用云端模型。
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p .knowledge
python3 knowledge/evaluate.py --compare 2>&1 | tee .knowledge/retrieval-evaluation.txt
