#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -z "${RIFTMIND_REDIS_PORT:-}" ]]; then
  docker info >/dev/null 2>&1 || { echo '请先启动 Docker Desktop。'; exit 1; }
  mkdir -p .knowledge
  if [[ ! -d .knowledge/review-secrets ]]; then mkdir -m 700 .knowledge/review-secrets; fi
  config=.knowledge/review-secrets/redis.conf
  if [[ ! -e "$config" ]]; then
    if docker volume ls --format '{{.Name}}' | grep -qx riftmind_review_jobs; then
      echo '已有任务数据卷，请先恢复 .knowledge/review-secrets/redis.conf。'
      exit 1
    fi
    secret=$(openssl rand -hex 32)
    (umask 022; set -C; printf 'requirepass %s\n' "$secret" > "$config")
  fi
  read -r option password < "$config"
  [[ "$option" == requirepass && "$password" =~ ^[a-f0-9]{64}$ ]] || { echo 'Redis 配置格式无效。'; exit 1; }
  docker compose --profile jobs up -d --wait redis
  export RIFTMIND_REDIS_PORT=16379 RIFTMIND_REDIS_PASSWORD="$password"
fi
exec ./hybrid.command
