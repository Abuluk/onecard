# 阶段 2 开发验收记录

结论：按 2026-11-18 用户确认的单机开发标准通过；本结论不代表生产容量或尚未实现的下游业务消费者通过验收。

## 主要发现与处理

- 远端账户 API、relay 的 JAR 不一致：旧 relay 的认领/确认批次为 10，源码为 100；性能容器也运行旧版本。已部署相同 JAR 并将其构建为 `onecard-dev/account-service:phase2`，压测脚本现在在执行前核验两个容器的 JAR SHA-256。
- OceanBase 单盘事务提交等待较高，旧的 10 条批次增加提交次数。实例内存调整为 9G、租户 6G、缓存淘汰阈值 1G，relay 使用现有 100 条批次并将默认轮询间隔设为 100ms。业务性能容器使用 60 连接和独立管理端口；Compose 的 9G/6G 环境变量主要用于新建集群，已有集群须检查实际参数。
- 旧性能 schema 含约 142 万操作，30 分钟运行 p95 2.04 秒，未达门槛。为隔离历史压测数据影响，重建了 `onecard_account_perf` 测试 schema 并重新生成 480 个合成账户；这删除了该开发测试库此前的数据。账户规模和测试容器也发生了变化，不能把差异单独归因于数据或索引增长；历史数据规模下的性能仍需后续容量工作处理，不能以本轮结果推断。
- performance Keycloak 的启动脚本缺少测试用 card client，已补齐。压测器预分配 100 VU 的两次长测分别丢弃 128 和 129 次，增加最大值本身未解决；本次使用预分配 500 VU。

## 验证结果

- [30 分钟业务报告](../phase2-account-performance-4010b183b9a5409d9bdefaf9395be32f/report.md)：四站点合计 3,200 笔/分钟，96,000 笔，HTTP 失败 0、调度丢弃 0、中断 0；p50 95ms、p95 391ms、p99 1,112.2ms。账户均匀分布，无读取请求；不代表极端热点或生产流量。
- 同一运行的 138 次 outbox 采样最大待投递年龄 3.071 秒、最大 pending 216；结束时 pending 和 manual review 均为 0，余额投影和借贷平衡差异均为 0。运行使用的 API/relay JAR SHA-256 为 `d411fb6ba6c7a7de79fa442906ca183cd91329035786bc08423d1c8d4cdedbfc`。
- 2026-11-18 09:13 左右停止开发 broker，继续提交 20 笔合成扣款；数据库观察到 20 条 PENDING、最大尝试次数 2。启动 broker 后，09:13:58 剩 11 条，09:14:03 确认全部排空。此次为低流量恢复验证；此前[目标速率故障记录](../phase2-account-performance-82106190c43344c7b894fe5d9facf51e/fault-recovery.md)与[真实 broker/OceanBase 联合测试](../phase2-rocketmq-fault-0a8c896e33fb/report.md)提供补充证据，后者使用测试专用消费者。
- [故障后对账](post-fault-invariants.txt)：本轮操作缺失事件 0、缺失 journal 0，全库借贷差异 0、余额差异 0、待投递及人工复核 0。
- [OceanBase 回归](oceanbase-regression.log) 33 项通过、0 跳过，覆盖并发、进程崩溃、数据库连接中断和 outbox 恢复；[全仓 clean verify](repository-verify.log)通过。OpenAPI 工具 4 项及 lint、性能场景测试和脚本测试通过。

生产资金启用、财务限制、HA、数据增长后的容量、极端热点、真实下游消费者的幂等处理仍由相应后续阶段或上线门禁负责。outbox 重试次数超过配置上限后进入人工复核，不承诺所有时长的依赖中断都自动恢复。
