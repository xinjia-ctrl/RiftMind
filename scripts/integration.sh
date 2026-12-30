#!/bin/bash
# Only create disposable databases on random loopback ports.
set -euo pipefail
cd "$(dirname "$0")/.."
RIFTMIND_BUILD=$(python3 scripts/release_evidence.py begin)
export RIFTMIND_BUILD
containers=()
cleanup() {
  for id in "${containers[@]:-}"; do
    if [[ -n "$id" ]]; then docker stop -t 5 "$id" >/dev/null || true; fi
  done
}
trap cleanup EXIT
export RIFTMIND_TEST_DB_PASSWORD="$(openssl rand -hex 24)"
mysql=$(docker run -d --rm -p 127.0.0.1::3306 -e MYSQL_DATABASE=riftmind_smoke -e MYSQL_USER=riftmind \
  -e MYSQL_PASSWORD="$RIFTMIND_TEST_DB_PASSWORD" -e MYSQL_RANDOM_ROOT_PASSWORD=yes mysql:8.4)
containers+=("$mysql")
pg=$(docker run -d --rm -p 127.0.0.1::5432 -e POSTGRES_DB=riftmind_smoke -e POSTGRES_USER=riftmind \
  -e POSTGRES_PASSWORD="$RIFTMIND_TEST_DB_PASSWORD" pgvector/pgvector:pg17)
containers+=("$pg")
redis=$(docker run -d --rm -p 127.0.0.1::6379 redis:7.4-alpine)
containers+=("$redis")
for ((i=0;i<90;i++)); do
  if docker exec "$mysql" mysqladmin ping -h127.0.0.1 --silent >/dev/null 2>&1 &&
     docker exec "$pg" pg_isready -h127.0.0.1 -U riftmind -d riftmind_smoke >/dev/null; then break; fi
  sleep 1
done
if ((i==90)); then echo "Database startup timeout" >&2; exit 1; fi
local_port() { docker port "$1" "$2/tcp" | cut -d: -f2; }
export RIFTMIND_TEST_MYSQL_PORT=$(local_port "$mysql" 3306)
export RIFTMIND_TEST_PG_PORT=$(local_port "$pg" 5432)
export RIFTMIND_TEST_REDIS_PORT=$(local_port "$redis" 6379)
unset RIFTMIND_SMOKE_DEEPSEEK RIFTMIND_SMOKE_RIOT
bash verify.command
RIFTMIND_BUILD=$(python3 scripts/release_evidence.py built)
(cd web && node browser.mjs && node accounts.mjs)
python3 scripts/release_evidence.py finish
