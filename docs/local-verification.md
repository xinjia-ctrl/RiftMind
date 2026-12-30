# 本机访问与验证

本文介绍单人模式。多人共用本机时请查看[多用户登录、训练数据隔离与备份](accounts.md)。

## 使用边界

默认仍为单人本机模式。直接打开根目录的离线 HTML 无需 Java。服务启动器需要 JDK 17、Maven 和首次解析依赖的网络连接。服务只监听 127.0.0.1，浏览器请使用 http://127.0.0.1:8098/ 。

需要限制本机访问时，在同一个终端设置环境变量，再从该终端运行启动器。可以用密码管理器生成至少 24 位随机口令。下面的命令在 macOS 默认的 zsh 中隐藏输入。

```zsh
read -rs 'RIFTMIND_LOCAL_TOKEN?输入本机口令 '
export RIFTMIND_LOCAL_TOKEN
./start.command --readonly
```

浏览器提示登录时，用户名为 `riftmind`，密码为刚输入的口令。支持 24 至 256 个非空格可打印 ASCII 字符。变量存在但格式错误会阻止启动。MCP 进程和在线检索评测脚本应继承同一变量。口令不写入 URL、仓库或前端构建产物。退出服务后，可执行 `unset RIFTMIND_LOCAL_TOKEN` 清除当前终端的变量。

共享口令控制整个 HTTP 服务，不能验证 Riot ID 归属。共用口令者共享服务数据。浏览器可能缓存 Basic 凭据，共用电脑时应使用独立系统账户和浏览器配置。能直接读取 SQLite 文件的人仍能看到备份。离线 HTML 和已有浏览器存储不受此口令保护。不要将端口转发到公网。备份与冲突处理见[训练数据与恢复](training-backup.md)。

## 本地复现

仓库根目录运行以下命令。macOS 浏览器测试使用本机 Chrome。Linux 先在 web 目录执行 `./node_modules/.bin/playwright install --with-deps chromium --only-shell`。

```bash
(cd web && npm ci)
(cd mcp && npm ci --ignore-scripts)
./verify.command
(cd web && node browser.mjs)
bash scripts/integration.sh
```

普通检查通过 Maven clean verify 运行 JUnit、打包和 JaCoCo。后端行覆盖率门槛为 85%，报告位于 server/target/site/jacoco/index.html。浏览器测试使用随机端口、一次性口令和临时浏览器上下文，检查认证、读取图鉴、记录目标、完成目标和刷新后恢复。

集成脚本包含普通检查和浏览器测试。它启动独立的 MySQL、pgvector 和 Redis 容器，端口随机且只绑定回环地址，退出时停止本次容器。MySQL 验证图鉴初始化和完整读回。pgvector 验证写入、余弦排序和候选过滤，使用固定 512 维向量。真实 BGE 权重单独执行 `bash knowledge/evaluate-rerank.sh`，详见[检索对照实验](retrieval-ablation.md)。

## 外部接口

默认测试不请求外部账号或付费模型。以下命令各自独立，需事先在当前终端配置对应变量。

- 设置 `RIOT_API_KEY` 和 `RIFTMIND_TEST_RIOT_ID`（游戏名#标签），执行 `(cd server && RIFTMIND_SMOKE_RIOT=true mvn -Dtest=ExternalSmokeTest#riotAccount test)`。仅查询一次亚洲区账号，验证返回非空 PUUID。
- 设置 `DEEPSEEK_API_KEY`，执行 `(cd server && RIFTMIND_SMOKE_DEEPSEEK=true mvn -Dtest=ExternalSmokeTest#deepSeekCompletion test)`。发送一次固定的 ping 请求，最多生成 16 个 token，可能产生费用。不会发送对局数据。

不要长期导出两个 SMOKE 开关。普通 Maven 测试会识别已经开启的开关。

## 监控和容器

先设置上述口令。在仓库根目录执行以下命令，构建运维版并启用运行时配置。

```bash
(cd server && mvn -Pops clean verify)
java -jar server/target/riftmind-7.4.0.jar --spring.profiles.active=ops
```

运维版启用 ECS 格式的框架日志。使用同一登录凭据访问 `/actuator/health` 和 `/actuator/prometheus`。普通构建不引入 Actuator。运行 `(cd web && node browser.mjs --ops)` 可验证运维版 JAR 的指标认证和健康检查。

容器镜像复用上述 Maven 生成的 JAR。以下示例适用于支持 host 网络的 Linux 本机，保留回环地址和同源校验。镜像以 UID 10001 运行，未配置持久卷或备份路径。macOS 可直接运行 JAR。

```bash
docker build -t riftmind:local server
docker run --rm --network host -e RIFTMIND_LOCAL_TOKEN -e SPRING_PROFILES_ACTIVE=ops riftmind:local
```
