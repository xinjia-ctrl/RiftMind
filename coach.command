#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
cache="$PWD/.knowledge/coach"
mkdir -p "$cache"
if ! cmp -s coach/package-lock.json "$cache/installed" || [[ ! -d "$cache/node_modules/node-llama-cpp" ]]; then
  cp coach/package*.json "$cache/"
  npm ci --prefix "$cache" --ignore-scripts --no-audit --no-fund
  cp coach/package-lock.json "$cache/installed"
fi
cp coach/server.mjs "$cache/"
# 使用私有缓存内的 CPU 后端，避免无图形会话初始化 Metal 队列。
for plugin in "$cache"/node_modules/@node-llama-cpp/mac-arm64-metal/bins/*/libggml-metal.so; do
  if [[ -f "$plugin" ]]; then mv "$plugin" "$cache/libggml-metal.so.disabled"; fi
done
file="$cache/qwen2.5-0.5b-instruct-q4_0.gguf"
digest=7671c0c304e6ce5a7fc577bcb12aba01e2c155cc2efd29b2213c95b18edaf6ed
if ! echo "$digest  $file" | shasum -a 256 -c - >/dev/null 2>&1; then
  curl -fSL --retry 2 "https://modelscope.cn/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/master/${file##*/}" -o "$file.part"
  echo "$digest  $file.part" | shasum -a 256 -c -
  mv "$file.part" "$file"
fi
node "$cache/server.mjs" "$file" &
runner=$!
trap 'kill "$runner" 2>/dev/null || true' EXIT
for n in {1..60}; do
  kill -0 "$runner" || exit 1
  if curl -fsS --max-time 2 http://127.0.0.1:18167/health >/dev/null 2>&1; then
    kill -0 "$runner" || exit 1
    export RIFTMIND_COACH=true
    if [[ "${1:-}" == --smoke ]]; then
      (cd server && RIFTMIND_TEST_QWEN=true mvn -B -ntp -Dtest=PlannerTest#liveQwen test)
    elif [[ "${1:-}" == --evaluate ]]; then
      (cd server && RIFTMIND_TEST_QWEN=true mvn -B -ntp -Dtest=PlannerTest#liveQwen+evaluateQwen test)
    elif [[ "${1:-}" == --riot ]]; then
      ./riot.command
    elif [[ "${1:-}" == --keyword ]]; then
      shift
      ./start.command "$@"
    else
      ./knowledge.command "$@"
    fi
    exit 0
  fi
  sleep 1
done
echo 'Qwen 启动超时，请检查 Node 版本与 18167 端口。'
exit 1
