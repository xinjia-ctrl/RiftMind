#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
base=../v07
mode=main
if [[ "${1:-}" == --check ]]; then mode=tests; fi
cp=""
while IFS= read -r path; do
  jar="$HOME/.m2/repository/$path"
  [[ -f "$jar" ]] || { echo "缺少 $path，请先安装 v07 的 Maven 依赖"; exit 1; }
  cp="${cp:+$cp:}$jar"
done < "$base/server/$mode.classpath"
out=$(mktemp -d "${TMPDIR:-/tmp}/rift-editor.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
cp -R static "$out/"
cp "$base/index.html" "$out/static/"
cp "$base"/server/src/main/resources/* "$out/"
src=("$base"/server/src/main/java/riftmind/*.java src/*.java)
if [[ "$mode" == tests ]]; then src+=(test/*.java); fi
javac --release 17 -encoding UTF-8 -cp "$cp" -d "$out" "${src[@]}"
if [[ "$mode" == tests ]]; then
  java -cp "$out:$cp" riftmind.EditorTest
  exit
fi
driver=com/mysql/mysql-connector-j/9.7.0/mysql-connector-j-9.7.0.jar
for jar in "$HOME/.m2/repository/$driver" "$HOME/Library/Application Support/JetBrains/"*/jdbc-drivers/"MySQL ConnectorJ/9.7.0/$driver"; do
  if [[ -f "$jar" ]]; then cp="$cp:$jar"; break; fi
done
secret="${RIFTMIND_SECRET_FILE:-$base/.mysql-password}"
if [[ ! -s "$secret" ]]; then echo '请先启动 v07/mysql.command'; exit 1; fi
export RIFTMIND_DB_URL='jdbc:mysql://127.0.0.1:3307/riftmind?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=10000&characterEncoding=UTF-8'
export RIFTMIND_DB_USER=riftmind
RIFTMIND_DB_PASSWORD=$(cat "$secret")
export RIFTMIND_DB_PASSWORD
echo '管理后台 http://127.0.0.1:8097/admin.html'
java -cp "$out:$cp" riftmind.RiftMind --server.address=127.0.0.1 --server.port=8097
