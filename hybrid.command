#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
exec ./knowledge.command --deepseek
