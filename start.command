#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
case "${1:-}" in
  --check|--readonly)
    unset RIFTMIND_DB_URL RIFTMIND_DB_USER RIFTMIND_DB_PASSWORD
    exec ./server/run.command "$1" ;;
  --existing|"") ;;
  *) echo '用法：./start.command [--existing|--readonly|--check]'; exit 2 ;;
esac

if [[ -z "${RIFTMIND_DB_URL:-}" ]]; then
  # 保留旧版 Docker 卷对应的密码，避免升级时生成不匹配的新密码。
  if [[ -z "${RIFTMIND_SECRET_FILE:-}" ]]; then
    if [[ -f v07/.mysql-password ]]; then
      RIFTMIND_SECRET_FILE="$PWD/v07/.mysql-password"
    else
      RIFTMIND_SECRET_FILE="$PWD/.mysql-password"
    fi
  fi
  export RIFTMIND_SECRET_FILE
  if [[ "${1:-}" != --existing ]]; then
    if ! docker info >/dev/null 2>&1; then
      echo '请先启动 Docker Desktop。已有 MySQL 服务可用 --existing，仅读图鉴可用 --readonly。'
      exit 1
    fi
    if [[ ! -e "$RIFTMIND_SECRET_FILE" ]]; then
      volumes=$(docker volume ls --format '{{.Name}}')
      if grep -qx riftmind_db_data <<< "$volumes"; then
        echo '已有数据库卷，请先恢复配套的 .mysql-password 或指定 RIFTMIND_SECRET_FILE。'
        exit 1
      fi
      (umask 077; set -C; openssl rand -hex 24 > "$RIFTMIND_SECRET_FILE")
    fi
    [[ -s "$RIFTMIND_SECRET_FILE" ]] || { echo '数据库密码文件为空'; exit 1; }
    docker compose up -d --wait mysql
  fi
  [[ -s "$RIFTMIND_SECRET_FILE" ]] || { echo '找不到数据库密码文件'; exit 1; }
  export RIFTMIND_DB_URL='jdbc:mysql://127.0.0.1:3307/riftmind?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=10000&characterEncoding=UTF-8'
  export RIFTMIND_DB_USER=riftmind
  RIFTMIND_DB_PASSWORD=$(cat "$RIFTMIND_SECRET_FILE")
  export RIFTMIND_DB_PASSWORD
fi
exec ./server/run.command
