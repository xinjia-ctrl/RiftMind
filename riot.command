#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -z "${RIOT_API_KEY:-}" ]]; then
  read -rs -p '请输入 Riot API Key（输入不显示，回车确认）：' RIOT_API_KEY
  echo
  [[ -n "$RIOT_API_KEY" ]] || exit 1
  export RIOT_API_KEY
fi
exec ./start.command --readonly
