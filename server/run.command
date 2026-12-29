#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ "${1:-}" == --check ]]; then
  unset RIFTMIND_REVIEW_DB RIFTMIND_REDIS_PORT
  exec mvn -B -ntp clean verify
fi
export RIFTMIND_REVIEW_DB="${RIFTMIND_REVIEW_DB-$PWD/review-history.sqlite}"
mvn -B -ntp -Dmaven.test.skip=true package
echo "服务启动后访问 http://127.0.0.1:${SERVER_PORT:-8098}/ ，按 Control+C 停止。"
exec java -jar target/riftmind-6.1.0.jar
