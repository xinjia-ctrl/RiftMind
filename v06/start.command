#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/server"
mode=main
if [[ "${1:-}" == --check ]]; then mode=tests; fi
# 本机离线启动。依赖路径由 Maven 解析结果生成，不下载或修改本地仓库。
cp=""
while IFS= read -r path; do
  jar="$HOME/.m2/repository/$path"
  if [[ ! -f "$jar" ]]; then
    echo "缓存缺少 ${path##*/}，改用 Maven 构建。"
    if [[ "$mode" == tests ]]; then exec mvn test; fi
    mvn package
    exec java -jar target/riftmind-0.6.0.jar
  fi
  cp="${cp:+$cp:}$jar"
done < "$mode.classpath"
out=$(mktemp -d "${TMPDIR:-/tmp}/riftmind.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/static"
cp ../index.html "$out/static/"
cp src/main/resources/* "$out/"
src=(src/main/java/riftmind/*.java)
if [[ "$mode" == tests ]]; then src+=(src/test/java/riftmind/*.java); fi
javac --release 17 -encoding UTF-8 -cp "$cp" -d "$out" "${src[@]}"
if [[ "$mode" == tests ]]; then
  java -cp "$out:$cp" riftmind.GuideApiTest
  echo "接口测试通过"
else
  echo '服务启动后访问 http://127.0.0.1:8096/ ，按 Control+C 停止。'
  java -cp "$out:$cp" riftmind.RiftMind
fi
