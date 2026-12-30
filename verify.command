#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
for launcher in ./*.command server/run.command; do bash -n "$launcher"; done
(cd web && RIFTMIND_CHECK_BUNDLE=1 npm run build && node --test ./*.test.mjs)
(cd mcp && npm test)
(cd server && python3 -m unittest -q test_riot_launcher)
(cd knowledge && python3 -m unittest -q test_evaluate)
(cd scripts && python3 -m unittest -q test_verify_release)
bash server/run.command --check
if command -v docker >/dev/null && docker compose version >/dev/null 2>&1; then
  docker compose --profile jobs --profile knowledge config -q
fi
echo "RiftMind 7.1 本地检查通过"
