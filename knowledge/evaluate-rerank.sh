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
cp=$(sed "s#^#$HOME/.m2/repository/#" tests.classpath | paste -sd ':' -)
src=(src/test/java/riftmind/RerankEvaluation.java)
while IFS= read -r -d '' file; do src+=("$file"); done < <(find src/main/java -type f -name '*.java' -print0)
javac --release 17 -encoding UTF-8 -cp "$cp" -d "$out" "${src[@]}"
java -cp "$out:src/main/resources:$cp" riftmind.RerankEvaluation "$python" "$model" "$out/observations.json"
"$python" ../knowledge/ablation.py "$out/observations.json" --output ../.knowledge/ablation.json "$@"
