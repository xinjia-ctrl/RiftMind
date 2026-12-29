#!/bin/bash
# Open only a loopback listener on the second computer. Do not change SSH server settings.
set -euo pipefail
target="${1:-}"
if [[ -z "$target" ]]; then
  read -r -p '账号服务主机的 SSH 地址（用户名@主机或已有 SSH 别名） ' target
fi
if [[ ! "$target" =~ ^[a-zA-Z0-9_][a-zA-Z0-9._-]*(@[a-zA-Z0-9_][a-zA-Z0-9._-]*)?$ ]]; then
  echo '请输入 SSH 用户名@主机或 SSH 别名。' >&2
  exit 2
fi
echo 'SSH 连接成功后，在本机浏览器访问 http://127.0.0.1:8099/ 。退出训练账号后按 Control+C 断开。'
exec ssh -N -T -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 -o ServerAliveCountMax=3 \
  -L 127.0.0.1:8099:127.0.0.1:8099 "$target"
