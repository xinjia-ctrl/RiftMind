#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if ! docker info >/dev/null 2>&1; then
  echo '请先启动 Docker Desktop，等引擎运行后再双击 mysql.command。'
  exit 1
fi
if [[ ! -f .mysql-password ]]; then
  (umask 077; set -C; openssl rand -hex 24 > .mysql-password)
fi
if [[ ! -s .mysql-password ]]; then echo '数据库密码文件为空，请检查。'; exit 1; fi
docker compose up -d --wait mysql
export RIFTMIND_DB_URL='jdbc:mysql://127.0.0.1:3307/riftmind?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=10000&characterEncoding=UTF-8'
export RIFTMIND_DB_USER=riftmind
RIFTMIND_DB_PASSWORD=$(cat .mysql-password)
export RIFTMIND_DB_PASSWORD
./start.command --check
if [[ "${1:-}" != --check ]]; then exec ./start.command; fi
