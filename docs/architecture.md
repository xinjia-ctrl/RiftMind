# RiftMind 6.3 架构与维护

6.3 的 [关键时段调查](investigation.md) 由 MatchReview 解析事件，浏览器 investigation.ts 核对单局证据，TacticalReview 处理多场复盘的连续三分钟证据。

## 复盘数据如何进入训练计划

```mermaid
flowchart TD
  A["Riot 战绩"] --> B["最新峡谷时间线"]
  C["模拟案例"] --> D{"记录可核对？"}
  B --> D
  D -->|否| E["显示缺失原因与重试"]
  D -->|是| F["单局证据与练习动作"]
  F -->|模拟| G["仅本页演练"]
  F -->|真实且手动保存| H["按账号保存画像与提醒"]
  I["批量读取或导入后台报告"] --> H
  H --> J{"三场有效样本？"}
  J -->|否| K["保留提醒"]
  J -->|是| L["锁定指标与训练前数值"]
  L --> M["记录新开的三场并归档"]
```

| 职责 | 主要入口 | 边界 |
| --- | --- | --- |
| HTTP 接口 | RiotApi、GuideApi | 处理请求、错误状态与 Retry-After。GET /api/v1/capabilities 只返回配置标志，不探测付费服务。 |
| 日服数据 | RiotClient、RiotHistory、MatchReview | 客户端共享限流等待。业务服务管理对局详情、快照和时间线，后台任务与智能复盘直接调用服务。每次至多五场，峡谷地图编号为 11。 |
| 单局复盘 | focus.ts、timeline.ts、FocusCard.vue、MatchFocus.vue | 核对结算与事件后选择回看片段。Demo.vue 用模拟数据执行同一套规则，状态仅存在内存。 |
| 画像采集 | Review.vue、History.vue、timeline.ts | 默认只读一场时间线。批量与后台导入按开局顺序处理，后台记录先核对账号和队列。两者都不调用模型。 |
| 智能复盘 | ReviewAgent、ReviewTools、ReviewTeam | 服务器按快照选场，限制工具集合与轮数，返回证据和练习。memory.ts 只接收匹配场次的样本。 |
| 检索 | Knowledge、VectorIndex | 关键词检索可独立运行。可选的本机编码器和 pgvector 用于混合检索。 |
| 训练 | Profile.vue、Plan.vue、plan.ts、ReviewMemory | 本机计算基线和结果。可选择把计划汇总附给智能复盘，服务端重新检查指标及范围。 |
| 会话 | ReviewDialogue、FollowUp.vue、conversations.ts | 保存副本后可回看，只有匹配当前战绩的同一场次和玩家才能继续。 |
| 运行状态 | ReviewJobs、DistributedReviews、ReviewMetrics、ReviewArchive | 本机队列默认开启。可选 Redis 负责多实例排队和回执，SQLite 保存匿名运行记录。 |
| MCP | mcp/stdio.mjs、mcp/server.mjs | 本机标准输入输出，提供知识、战绩、单局追问三个只读工具。 |

### 教练和复盘的调用边界

应用仍由一个 Spring Boot 进程启动。HTTP 路由和请求体保持兼容，编排逻辑可以在没有 Servlet 请求的情况下执行。

- 对线问答由 CoachController 检查云端授权，Coach 在发送响应前校验问题并准备事件流。Coach 和 ReviewAgent 通过 EventSink 发布有序事件。Sse 负责编码和刷新，任务队列负责保存可分页读取的事件。
- ReviewJobsController 处理提交、读取、取消和模式查询。ReviewJobs 校验任务并调用 ReviewQueue。ReviewConfiguration 启动时只创建 LocalReviewQueue 或 DistributedReviews 中的一种，Spring 关闭时释放对应资源。两种队列和即时复盘共享同一个 ReviewAgent 的并发限制。
- BackgroundReviewWorker 在应用就绪后启动轮询。BackgroundReviews 管理账号、状态、退避和任务代次，调用 ReviewCoach 在本机生成报告。BackgroundReviewStore 原子替换本地快照。停止进程会使在途结果失效，保留重启时的恢复标记。
- Knowledge、BattleCards、DeepSeek、ReviewCoach 各有独立 HTTP 入口。服务间直接传递业务结果。GuideApiTest 检查上述服务的字段依赖、请求参数和响应类型，避免重新引入 Controller 依赖。

### 请求与缓存

实际 Riot HTTP 请求共享同一把锁和限流截止时间。JSON 解析、训练逻辑和缓存命中无需等待其他请求的网络往返。对局详情按玩家与对局编号缓存，时间线按对局、玩家与对手编号缓存。两种缓存各自串行填充未命中的条目，容量各 100。只在明确选择云端解读后提交相关摘要。服务配置只表示已提供相应配置值，不能证明密钥或外部依赖可用。

## 指标与限制

1. 画像最多保留最近 50 场。按对局 ID 去重，训练要求英雄、位置明确且有 10 分钟采样。旧数据仅在存在经济差时推定有采样。选择排位模式后，无法确认队列的旧样本不计入，重新加入可补齐。
2. 安全指标按 600 秒前是否阵亡计数。发育指标使用第 10 分钟采样的本人经济或总补刀减去敌方同位置玩家的相应值。缺少对位不推算。野怪补刀不能换算成营地数量。
3. 参团率为本人击杀与助攻之和除以己方五人击杀之和，每局先四舍五入到百分数整数，再对各局取平均。分母为零、缺玩家或缺统计时跳过。它无法说明具体一波是否参团。
4. 我方史诗野怪占比按归属明确的击杀事件汇总，巢虫逐只计数。资源前零阵亡要求整场每次有效击杀前 60 秒内均没有本人阵亡。没有有效事件时不计入。时间先后不能证明因果。
5. 最近三场必须都有目标指标才允许选该项。推荐依次检查两场及以上前期阵亡、两场及以上资源前阵亡、平均补刀差不高于 −8、平均经济差为负、场均参团率低于 40%，否则建议保持前期安全。辅助跳过补刀及经济。这些阈值是本地规则，未经段位分布校准。
6. 每个账号同时保留一轮计划。新版计划将训练前三场的指标按时间顺序写入 before。旧版没有逐场数据时仅显示汇总。模式在开始时锁定，所有模式允许混合样本。只接收开始后新开的对局，按加入顺序取前三场有效记录，之后冻结。归档保留最近 12 轮。三场对比只适合检查近期变化。

## 隐私与故障恢复

- 下局提醒附在来源对局的画像记录中。画像与计划使用当前浏览器 localStorage，手动保存的追问使用 IndexedDB。两者独立清理。浏览器配置、域名或端口不同会看到不同的记录。
- SQLite 默认文件为 server/review-history.sqlite，仅记录匿名步骤、用量、耗时和回归结果。可选 Redis 暂存任务内容和战绩，开启后台同步还会产生本地 JSON 文件。不要公开这些文件或密钥。
- 复盘提交丢失回执时先恢复原任务。不要直接重复提交。节点失联后，可能已计费的执行中任务不会自动重跑。限流时按提示等待。
- 运行维护检查使用根目录 verify.command。Redis 相关测试需要单独的无密码本机测试实例。实战验收建议使用同一账号的三场同位置样本，核对队列、十分钟差值、资源归属和队伍总击杀，再主动开始计划。不要把历史比赛的结果当作训练后表现。
