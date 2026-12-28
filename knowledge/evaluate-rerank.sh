#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../server"
python=../.knowledge/env/bin/python
model=../.knowledge/model
if [[ ! -x "$python" || ! -s "$model/model.safetensors" ]]; then
  echo "请先运行 knowledge.command 安装本地 BGE 模型和依赖。" >&2
  exit 1
fi
out=$(mktemp -d "${TMPDIR:-/tmp}/riftmind-eval.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
RIFTMIND_RERANK_OUTPUT="$out/observations.json" mvn -B -ntp -Dtest=RegressionTest#rerank test
"$python" ../knowledge/ablation.py "$out/observations.json" --output ../.knowledge/ablation.json "$@"
