# RiftMind · 峡谷智库

一款本地运行的《英雄联盟》中文攻略工具。选人时搜「蒙多」看优先禁用的英雄，搜「谁克制蒙多」看反选和风险，进入对线攻略后还能切换双方视角。

**Vue 3 · TypeScript · Vite · Spring Boot 4.1 · Java 17 · MySQL 8.4**

## v1.8 训练记录与多工具查询

在「对线教练」下方展开「训练记录」。完成一轮对话后默认带入当前英雄和对手，也可以手动选择。选「所有对手」会为这个英雄建立通用目标。按换血、兵线、防抓、团战、出装、其他分类记录下次要练的具体动作。支持编辑、完成、重新练习和删除。

未完成目标会出现在教练、排位选人和作战卡。最多显示三条，优先匹配相同对局，再补充同英雄通用目标。重复出现的待练主题会在训练记录里提示。记录只存在当前浏览器同一地址的 localStorage（`rm.training.v1`），不会上传给模型。清空聊天不会删除目标，清除网站数据会删除记录。

后端通过 AgentScope Java 2.0.2 的 Toolkit 注册十类只读查询，每轮共享同一份攻略快照。可试「纳尔打青钢影，敌方打野盲僧，三级怎么打，出装和连招呢？」。一次按顺序调用最多四项，分别返回检索依据和选答。工具顺序由规则控制，模型在意图不明确时辅助选择类别。

## 对线教练

从「对线教练」输入「纳尔打青钢影，三级怎么换血？」。接下来可以问「那六级后呢」「盲僧来抓怎么办」「换边看开局」。展开检索依据即可打开对应英雄或对线原文。界面保留最近 20 轮，跨轮只传递我方、对手和敌方打野的 ID。新对话或刷新会清空上下文，服务端不保存聊天记录。

启动前先停止旧版服务，以下脚本任选一个。

| 启动方式 | 功能 |
| --- | --- |
| `./coach.command` | 本地 Qwen 选答、BGE 混合检索，依赖下节所述的向量库环境 |
| `./coach.command --keyword` | 本地 Qwen 选答、关键词检索，无需向量库 |
| `./coach.command --keyword --readonly` | 只使用内置攻略和本地模型，无需 Docker 或数据库 |
| `./start.command` 或 `./knowledge.command` | 规则选答，分别配合关键词或混合检索 |

本地模型需要 Node.js 24、npm 和受支持的 node-llama-cpp 预编译包。首次启动从 ModelScope 下载 [Qwen2.5-0.5B-Instruct GGUF](https://modelscope.cn/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF) 的 Q4_0 权重（约 409 MiB），校验 SHA-256 后保存在已忽略的 `.knowledge/coach`。在 Apple Silicon 上使用 CPU 推理。模型只监听 127.0.0.1:18167，无需云端 API 密钥。

`POST /api/v1/coach` 接收问题和可选上下文，使用 SSE 返回工具、检索依据、回答片段和结束事件。示例请求体如下。

```json
{"question":"那六级后呢？","context":{"ally":"Gnar","enemy":"Camille","jungle":"LeeSin"}}
```

明确的问题由 Spring Boot 路由，单英雄意图不明确时由模型在允许的攻略类型里选择。检索后，模型只能选择一条候选原文，服务端逐段验证前缀。模型繁忙或不可用时改用排名首条并标记来源。没有专属攻略时会提示缺口，不提供实时胜率。此版本不执行游戏操作，不读取个人笔记。

## v1.6 攻略知识库

「知识库」按版本、英雄、对手和类型检索原文。输入「纳尔打青钢影六级后」「盲僧怎么防抓」「谁克制蒙多」或「兰博团战」。点结果进入英雄、出装或对应方向的对线攻略。当前只收录 16.24.1，图标 CDN 的动态版本不改变攻略版本。检索结果是原文片段，不生成回答。

- 普通启动用 `./start.command`，无需模型即可搜索关键词。双击 HTML 无法调用检索接口。
- 混合检索用 `./knowledge.command` 替代普通启动。先停止占用 8098 的旧服务。需要 Docker Compose、Java 17、Maven、Python 3.12、curl 和 shasum。首次启动会创建独立向量库、安装 Python 虚拟环境，并从 ModelScope 下载 [BAAI/bge-small-zh-v1.5](https://modelscope.cn/models/BAAI/bge-small-zh-v1.5) 的权重与分词器，校验 SHA-256。模型缓存和向量库密码位于已忽略的 `.knowledge/`。请保留密码以便重用 Docker 卷。
- MySQL 仍保存可编辑攻略。PostgreSQL 只存派生的片段和向量，使用独立的 `vectors` 卷和本地端口 55438。本地编码器使用 18166，NumPy 实现四层 BERT 推理，GELU 使用 tanh 近似，取归一化 CLS 向量。查询与攻略在本机编码，个人笔记不进入知识库。
- 如已有独立 pgvector 库，可设置 `RIFTMIND_PG_URL`（JDBC）、`RIFTMIND_PG_USER`、`RIFTMIND_PG_PASSWORD` 跳过向量库容器。账户需要有建表权限，且 vector 扩展已安装或可创建。已有 MySQL 服务可用 `./knowledge.command --existing`。
- 首次建库在后台进行。已有条目按版本、模型和稳定 ID 比对正文，只重新编码变化的内容。攻略编辑后，下一次检索会触发同步。建库期间或向量查询失败时回退为关键词检索，页面显示实际模式。

### 检索接口和验证

`GET /api/v1/knowledge?q=纳尔打青钢影6级后&patch=16.24.1&kind=对线`。仅 q 必填，限 120 字。其他版本返回 unavailable 和空结果。空类型表示全部类型。初始数据有 1,856 条片段，包含每位英雄的六类基础攻略、禁用、反选、四阶段对线和防抓。MySQL 编辑后数量可能变化。

先识别英雄名和别名，按我方、对手顺序过滤。中文双字关键词与 pgvector 余弦距离各取前 40 条，以 RRF（k=60）合并，再按问题类型和对线阶段调整，返回前 6 条。混合检索的排序是经验规则，不代表胜率。

启动后运行 `python3 knowledge/evaluate.py --hybrid` 校验 12 个固定问题的首条和前三命中情况。关键词模式去掉 `--hybrid`。测试用例是回归样本，不能评估任意对局的攻略质量。

## 本局作战卡

在「排位选人」设定对手后，点击候选英雄右侧的「本局作战卡」。也可以直接搜「纳尔打青钢影」，进入对线攻略再打开卡片。选择敌方打野后，卡片会显示防抓提醒。未选打野时不猜测敌方路线或到达时间。

Spring Boot 接口 `GET /api/v1/battle-card?ally=Gnar&enemy=Camille&jungler=LeeSin` 只接收英雄 ID，打野可省略。对线内容来自当前攻略库，58 位打野的防抓要点维护在 `server/src/main/resources/jungle.json`。未收录专属对局时，显示已有反选或禁用依据及通用打法。前三点和基石符文沿用英雄攻略。个人笔记由浏览器本地合并，作战卡需要启动本地服务。

## 排位选人

先在英雄池设置熟练度，再打开「排位选人」。本局可以临时换位置。未指定对手时，选「综合英雄池」或指定准备玩的英雄，查看前三个禁用目标。搜索对方英雄并点「设为对手」即可切换到选人。点「已选禁」排除其他被选或被禁的英雄。重置本局不会修改个人英雄池。

`POST /api/v1/draft` 由 Spring Boot 的 `DraftService` 处理，读取当前 MySQL 攻略，使用只读模式时读取内置快照。请求不带笔记，不保存本局状态。直接双击 HTML 时仍可查看图鉴，排位推荐需要启动服务。

```json
{"lane":1,"members":[{"id":"Gnar","rank":0},{"id":"Gwen","rank":1}],"enemy":"DrMundo","intended":null,"unavailable":[]}
```

位置 0 至 5 依次对应不限、上路、打野、中路、下路、辅助。英雄使用图鉴 ID。指定对手和指定己方意向互斥。推荐规则可以从返回的禁用理由、反选记录和风险记录核对。

- 禁用时，主力、备选、练习中分别计 3、2、1 分，第一禁用目标权重加倍，同一目标累加。平分保留录入顺序。
- 选人时，熟练度序号 0、1、2 从小到大排列。对手的反选列表收录该英雄减 2，该英雄的禁用列表收录对手加 2。同分优先熟练英雄。仅有对线攻略不加分。
- 排序属于经验规则，没有使用实时胜率或大模型。

## 个人英雄池

在「英雄池」中搜索英雄、从收藏添加，或一键加入纳尔、兰博、青钢影。也可在英雄详情中加入。新成员默认为备选，可以设置主力、备选或练习中，并记录最多 120 字的个人提醒。收藏和英雄池互不影响。

常用位置优先排列，选择「已收录对手」后仅列出有对应攻略的池内英雄，按偏好预览开局、三级后、六级后或撤退信号。点击攻略可查看全文及自己的提醒。该列表按位置和熟练度排序，不代表胜率。

设置和笔记保存在当前浏览器的 localStorage（`rm.pool.v1`）。请固定使用同一地址，切换端口、浏览器或直接打开 HTML 时数据不互通。清除网站数据会移除本地配置。

## 收录内容

| 内置资料 | 数量 | 可以查什么 |
| --- | ---: | --- |
| 英雄 | 173 | 名称、称号、别名、位置、收藏 |
| 禁用建议 | 174 | 优先级、克制原因、没禁到怎么打 |
| 反选建议 | 186 | 选谁、怎么打、有什么风险 |
| 详细打法 | 173 | 加点、出装、符文、连招和团战 |
| 单向对线攻略 | 100 | 开局、三级后、六级后和撤退信号 |

v1.7 为每名英雄提供一套推荐路线。连招中的 A 表示普攻。选中「有对线攻略」可筛出有具体对手拆解的英雄，50 组对局均有双方视角，共 100 篇。上路 30 组、中路 8 组、下路射手和辅助各 6 组。首页和对线页均可搜「纳尔怎么打青钢影」「蒙多 vs 剑魔」。

英雄和装备资料来自 [Riot Data Dragon 16.24.1](https://ddragon.leagueoflegends.com/cdn/16.24.1/data/zh_CN/championFull.json)，新增路线参考 [OP.GG 英雄页](https://op.gg/lol/champions) 的出装、加点与符文搭配（2026-12-24 整理）。推荐适用于所标位置，未接入实时排位胜率。

从 v1.0 或 v1.1 升级时先停止旧服务，再启动新版。首次连接已有数据库会在事务内补齐缺失的打法、装备方案和装备名称，保留现有记录和编辑历史。v1.2 仅在首次升级时补入缺少的对局，已有同方向自定义稿优先。

## 快速体验

仅浏览图鉴可直接打开根目录的 [index.html](index.html)。攻略正文已内嵌，原画、技能等在线资源依赖 Riot CDN。双击网页使用内置副本，不读取本地数据库。

**完整模式**需要 JDK 17、Maven 和带 Compose 的 Docker Desktop。首次安装需要联网。启动 Docker Desktop 后，在 Mac 上双击根目录的 `start.command`，或在项目根目录运行以下命令。

```bash
./start.command
```

看到 `Started RiftMind` 后，打开 [英雄图鉴](http://127.0.0.1:8098/) 或 [攻略编辑](http://127.0.0.1:8098/admin.html)。页面右上角显示 MySQL 即表示已连通。服务仅监听本机，编辑接口没有账号认证，请勿暴露到公网。

| 命令 | 用途 |
| --- | --- |
| `./start.command` | 启动或复用 Docker 中的 MySQL 和本地应用 |
| `./start.command --existing` | 使用已运行的本地 MySQL 容器，跳过 Docker 操作 |
| `./start.command --readonly` | 使用内置数据，不启用编辑接口 |
| `./start.command --check` | 离线验证接口、导入、编辑冲突、回滚和版本恢复 |
| `docker compose stop mysql` | 停止数据库，保留数据卷 |

在服务终端按 Control+C 停止 Java 进程。收藏保存在浏览器中，不同端口和浏览器之间独立。

## 从 v0.7–v0.9 升级

1. 保留原来的 `v07/.mysql-password` 和 `riftmind_db_data` 数据卷，升级前备份数据库。旧版 8096 和 8097 服务可在对应终端按 Control+C 停止。
2. 在原目录更新代码，已有容器运行时可直接用 `./start.command --existing`。启动脚本优先读取旧版密码文件。换目录后可将其安全复制为新目录的 `.mysql-password`，切勿提交。
3. 访问 8098。新库首次导入内置资料，已有英雄数据会保留。新后台会创建历史表，首次修改时保存原稿，无法追溯历史功能启用前的每次编辑。

默认数据库端口为 3307，账号及库名均为 riftmind。使用自己管理的 MySQL 时，提供环境变量 `RIFTMIND_DB_URL`、`RIFTMIND_DB_USER`、`RIFTMIND_DB_PASSWORD`，指定独立的 utf8mb4 数据库。请勿将密码写进仓库。

## 编辑流程

搜索英雄后点击「攻略编辑」，页面会定位到该英雄。修改 Ban、反选、出装或对线，点击「检查并保存」逐项确认差异。点击「查看图鉴」回到同一英雄。已打开的其他页面需要刷新。

「修改历史」按英雄列出快照，每页 20 条。恢复会覆盖该英雄当前的整份攻略，包含移除目标版本之后新增的对线。恢复操作本身会生成新版本。多窗口同时修改时，后提交的窗口会提示冲突。

## 开发与测试

- [web/src](web/src) 是图鉴前端。进入 web 后执行 `npm ci` 和 `npm run dev`，Vite 会把 API 请求转发到 8098。
- [server/src/main/java/riftmind](server/src/main/java/riftmind) 包含图鉴查询、事务编辑和历史版本接口。
- [server/src/main/resources/static](server/src/main/resources/static) 包含编辑页面。[catalog.json](server/src/main/resources/catalog.json) 是前端和服务端共用的内置数据源。
- 更新前端或内置数据后重新构建，并一并提交生成的根目录 index.html。Maven 打包时将其放入应用。

```bash
(cd web && npm ci && npm run build)
(cd server && mvn test && mvn package)
java -jar server/target/riftmind-1.8.0.jar
```

直接运行 JAR 且未配置数据库时使用只读模式。启动脚本优先使用本机 Maven 缓存，依赖缺失时回退到 Maven 构建。修改服务端依赖后请同步更新 server 下的 classpath 清单。

### 常用只读接口

| 路径 | 内容 |
| --- | --- |
| `GET /api/v1/catalog` | 图鉴及数据来源响应头 X-RiftMind-Source |
| `GET /api/v1/heroes?q=鳄鱼&lane=1` | 按别名和位置筛选 |
| `GET /api/v1/heroes/DrMundo` | 蒙多的打法与选人建议 |
| `GET /api/v1/matchups?ally=Gwen&enemy=DrMundo` | 格温对蒙多 |
| `GET /api/editor/DrMundo/history` | MySQL 模式下的修改历史 |

RiftMind 为非官方玩家项目，与 Riot Games 无隶属关系。英雄联盟及相关商标归 Riot Games 所有。
