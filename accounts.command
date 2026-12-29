#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
export SPRING_PROFILES_ACTIVE=accounts
export RIFTMIND_ACCOUNTS_DIR="${RIFTMIND_ACCOUNTS_DIR:-$PWD/server/accounts-data}"
export RIFTMIND_REVIEW_DB=""
export SERVER_PORT="${SERVER_PORT:-8099}"
if [[ -z "${RIFTMIND_SIGNUP_CODE+x}" ]]; then
  RIFTMIND_SIGNUP_CODE=$(openssl rand -hex 16)
  printf '本次启动的注册邀请码（仅分享给受信任的用户） %s\n' "$RIFTMIND_SIGNUP_CODE"
fi
export RIFTMIND_SIGNUP_CODE
exec ./server/run.command
