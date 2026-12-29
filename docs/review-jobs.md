# Agent 复盘任务状态与恢复

## 状态约定

复盘任务使用同一套生命周期：

| 当前状态 | 允许的后续状态 |
| --- | --- |
| queued | running、cancelled、timeout |
| running | running（追加进度）、done、failed、cancelled、timeout |
| done / failed / cancelled / timeout | 不允许再次转换 |

终态不会被迟到的模型结果覆盖。任务被取消、超时或执行节点失去租约后，不会自动重发模型请求，避免重复调用和重复计费。

## Redis 模式

设置 `RIFTMIND_REDIS_PORT` 后，任务由 Redis Lua 脚本原子协调：

- 每个 JVM 保留一个消费者，同一命名空间的并发上限由 `RIFTMIND_REDIS_CONCURRENCY` 指定，默认 1，最多 4。任务独立续租，队列排空后才能调整上限。
- 消费者续租失败或失去连接时，当前任务停止写入；新消费者不会接管并重放正在执行的模型请求。
- 服务重启后，仍在队列中的 queued 任务可以继续被领取；没有有效租约的 running 任务会被标记为 failed，保留已有事件。
- 任务回执、事件和队列成员保留 24 小时；提交频率限制仍按原来的 10 分钟窗口计算；Riot 对局快照缓存仍保留 10 分钟。

**Redis 模式的跨重启恢复依赖 Redis 自身开启持久化。** 部署环境建议启用 AOF，例如 `appendonly yes`，并按可接受的数据丢失窗口配置 `appendfsync`。仅运行一个未启用 RDB/AOF 的临时 Redis 容器，不能视为持久化部署。

## Local 模式

未设置 `RIFTMIND_REDIS_PORT` 时使用本地单线程队列。它适合单机试用，但任务回执只保存在进程内存中，服务重启后不会恢复。需要跨进程恢复时，应使用配置了持久化的 Redis 模式。

## 验证

`server/run.command --check` 覆盖状态转换契约和本地队列行为；设置 `RIFTMIND_TEST_REDIS_PORT` 可额外运行双实例、租约失效、排队任务恢复和回执读取测试。
