#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
root="$PWD"
cache="$root/.knowledge"
mkdir -p "$cache/model"
if [[ "${1:-}" == --rerank ]]; then
  shift
  unset RIFTMIND_PG_URL
  export RIFTMIND_RERANK_PORT=18166
elif [[ -z "${RIFTMIND_PG_URL:-}" ]]; then
  if ! docker info >/dev/null 2>&1; then
    echo '请启动 Docker Desktop，或用 start.command 进行关键词检索。'
    exit 1
  fi
  if [[ ! -e "$cache/password" ]]; then
    if docker volume ls --format '{{.Name}}' | grep -qx riftmind_vectors; then
      echo '已有向量库，请恢复 .knowledge/password 后启动。'
      exit 1
    fi
    (umask 077; set -C; openssl rand -hex 24 > "$cache/password")
  fi
  docker compose --profile knowledge up -d --wait vector
  export RIFTMIND_PG_URL='jdbc:postgresql://127.0.0.1:55438/riftmind?connectTimeout=2&socketTimeout=6'
  export RIFTMIND_PG_USER=riftmind
  RIFTMIND_PG_PASSWORD=$(cat "$cache/password")
  export RIFTMIND_PG_PASSWORD
fi
if [[ ! -x "$cache/env/bin/python" ]]; then
  "${PYTHON:-python3}" -m venv "$cache/env"
fi
python="$cache/env/bin/python"
if ! cmp -s knowledge/requirements.txt "$cache/installed"; then
  if [[ -z "${PIP_CERT:-}" && -r /etc/ssl/cert.pem ]]; then
    export PIP_CERT=/etc/ssl/cert.pem
  fi
  "$python" -m pip install --only-binary=:all: -r knowledge/requirements.txt
  cp knowledge/requirements.txt "$cache/installed"
fi
(
  cd "$cache/model"
  while read -r digest file; do
    if ! echo "$digest  $file" | shasum -a 256 -c - >/dev/null 2>&1; then
      curl --fail --location --retry 2 "https://modelscope.cn/models/BAAI/bge-small-zh-v1.5/resolve/master/$file" -o "$file.part"
      echo "$digest  $file.part" | shasum -a 256 -c -
      mv "$file.part" "$file"
    fi
  done < "$root/knowledge/checksums.txt"
)
"$python" knowledge/embed.py "$cache/model" &
encoder=$!
trap 'kill "$encoder" 2>/dev/null || true' EXIT
for n in {1..90}; do
  kill -0 "$encoder" || exit 1
  if curl -fsS --max-time 3 -H 'Content-Type: application/json' -d '["测试"]' http://127.0.0.1:18166/embed >/dev/null 2>&1; then
    kill -0 "$encoder" || exit 1
    if [[ "${1:-}" == --deepseek ]]; then
      ./deepseek.command
    else
      ./start.command "$@"
    fi
    exit 0
  fi
  sleep 1
done
echo '本地向量模型启动超时。'
exit 1
