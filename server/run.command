#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export RIFTMIND_REVIEW_DB="${RIFTMIND_REVIEW_DB-$PWD/review-history.sqlite}"
mode=main
if [[ "${1:-}" == --check ]]; then unset RIFTMIND_REVIEW_DB RIFTMIND_REDIS_PORT; mode=tests; fi
# 本机离线启动。依赖路径由 Maven 解析结果生成，不下载或修改本地仓库。
cp=""
while IFS= read -r path; do
  jar="$HOME/.m2/repository/$path"
  if [[ ! -f "$jar" ]]; then
    echo "缓存缺少 ${path##*/}，改用 Maven 构建。"
    if [[ "$mode" == tests ]]; then exec mvn test; fi
    mvn package
    exec java -jar target/riftmind-6.1.0.jar
  fi
  cp="${cp:+$cp:}$jar"
done < "$mode.classpath"
if [[ -n "${RIFTMIND_DB_URL:-}" ]]; then
  driver="com/mysql/mysql-connector-j/9.7.0/mysql-connector-j-9.7.0.jar"
  jar="$HOME/.m2/repository/$driver"
  if [[ ! -f "$jar" ]]; then
    for candidate in "$HOME/Library/Application Support/JetBrains/"*/jdbc-drivers/"MySQL ConnectorJ/9.7.0/$driver"; do
      if [[ -f "$candidate" ]]; then jar="$candidate"; break; fi
    done
  fi
  if [[ ! -f "$jar" ]]; then
    if [[ "$mode" == tests ]]; then exec mvn test; fi
    mvn package
    exec java -jar target/riftmind-6.1.0.jar
  fi
  cp="$cp:$jar"
fi
if [[ -n "${RIFTMIND_PG_URL:-}" ]]; then
  driver="$HOME/.m2/repository/org/postgresql/postgresql/42.7.11/postgresql-42.7.11.jar"
  if [[ ! -f "$driver" ]]; then
    mvn package
    exec java -jar target/riftmind-6.1.0.jar
  fi
  cp="$cp:$driver"
fi
out=$(mktemp -d "${TMPDIR:-/tmp}/riftmind.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/static"
cp ../index.html "$out/static/"
cp -R src/main/resources/* "$out/"
src=()
roots=(src/main/java/riftmind)
if [[ "$mode" == tests ]]; then roots+=(src/test/java/riftmind); fi
while IFS= read -r -d '' file; do src+=("$file"); done < <(find "${roots[@]}" -type f -name '*.java' -print0)
javac --release 17 -encoding UTF-8 -cp "$cp" -d "$out" "${src[@]}"
if [[ "$mode" == tests ]]; then
  if [[ -n "${RIFTMIND_TEST_REDIS_PORT:-}" ]]; then
    java -cp "$out:$cp" riftmind.ReviewRedisTest "$RIFTMIND_TEST_REDIS_PORT"
  fi
  java -cp "$out:$cp" riftmind.training.TrainingBackupTest
  java -cp "$out:$cp" riftmind.JdbcTransactionTest
  java -cp "$out:$cp" riftmind.ReviewJobStateTest
  java -cp "$out:$cp" riftmind.WebConcurrencyConfigurationTest
  java -cp "$out:$cp" riftmind.SseLifecycleTest
  java -cp "$out:$cp" riftmind.TraceCorrelationTest
  java -cp "$out:$cp" riftmind.DeepSeekCancellationTest
  java -cp "$out:$cp" riftmind.RetrievalEvaluation
  java -cp "$out:$cp" riftmind.GuideApiTest
  java -cp "$out:$cp" riftmind.RiotHistoryTest
  java -cp "$out:$cp" riftmind.BackgroundReviewsTest
  java -cp "$out:$cp" riftmind.SqlCatalogTest
  java -cp "$out:$cp" riftmind.EditorTest
  echo "接口与数据库测试通过"
else
  echo '服务启动后访问 http://127.0.0.1:8098/ ，按 Control+C 停止。'
  java -cp "$out:$cp" riftmind.RiftMind
fi
