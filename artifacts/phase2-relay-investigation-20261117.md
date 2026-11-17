# 阶段 2 relay 调查（2026-11-17）

本记录持续更新。四路并发发送没有显示收益，实验代码已移除；以下并发测试仅记录被放弃方案的验证过程，不代表当前实现。

## 正确性验证

- Java 25.0.4.1 全仓 `clean verify` 通过；外部依赖条件测试未在该命令中执行。
- 新建远端独立 schema `onecard_relay_it_ad84e61315c7`，运行 `AccountLedgerIntegrationTest`：34 项，31 项通过，3 项故障条件测试跳过。没有清理或重建性能库。
- 并发发送单测覆盖同时进入发布器、普通发送异常、意外终止及后续重试。
- 真实 RocketMQ 测试以四个同步发送任务发布八个稳定 ID 的事件；消费者逐个收到，失败重试事件为第二次尝试成功，未留下待投递事件。
- [真实 broker 停机恢复](phase2-rocketmq-fault-e0b1393c2373/report.md)使用四个发送任务、H2 与远端隔离 broker：故障时继续提交，101 个资金事件全部收到；测试消费者验证提交前回滚、提交后重试和重复投递只产生一次效果。此测试不能替代真实业务消费者验收。

## 原配置诊断

- [两分钟基线](phase2-account-performance-01d28a3cf7d84bd1934c281686056264/report.md)：1,796 个合成账户、四站点、3,200 次/分钟、92/7/1、2,500 个预分配/最大 VU。实例/租户/缓存阈值为 6G/2G/4G，旧版单 relay。
- 4,093 个请求完成，失败率 93.43%，1,034 次调度丢弃、1,274 次中断，p95 为 60 秒。中断请求仍可能稍后提交；不能据 HTTP 完成数推断最终入账数。
- 结束快照余额投影差异和不平衡分录均为零，27 条事件待投递，人工复核为零。连接池采样达到 20/20 活跃、180 等待，服务出现无法创建事务异常。随后连接池活跃/等待均归零。
- 运行中向现有 relay JVM 发送六次 QUIT 信号取得线程栈（不停止 JVM）。六次均在 JDBC 等待；三次位于认领事务提交、一次位于成功确认更新、两次位于初始候选查询。短时样本支持优先调查数据库等待，不能证明整个运行中的耗时比例。

## 对照条件

- 后续测试临时使用 7G 实例内存、3G `onecard_unit` 租户内存和 1G `cache_wash_threshold`。停止本轮不使用的隔离故障 nameserver/broker 和 `onecard-dev-account-pool20-phase2`，保留容器及数据。
- 准备 `onecard-dev-account-relay-parallel-phase2`，复用原 relay 的私网及环境，配置 `ACCOUNT_OUTBOX_PUBLISHER_CONCURRENCY=4`；原容器保留。
- 每次从相同 1,796 账户集合创建新的可退款原交易，不复用已经冲正的原交易。

## 发送并发实验结论

| 方案 | 两分钟请求 | 失败/调度丢弃/中断 | p95 | 结束待投递 |
| --- | ---: | --- | ---: | ---: |
| [原串行 relay，7G/3G/1G](phase2-account-performance-2a7de62c10a64013811f15dc941a2573/report.md) | 6,400 | 0/0/0 | 555.7 ms | 2,948 |
| [四路发送，同配置](phase2-account-performance-7e29977f14c140ada23891ea8da13c1c/report.md) | 6,401 | 0/0/0 | 2,982.3 ms | 3,013 |

两次账务快照均无余额投影差异、不平衡分录或人工复核事件。顺序测试未排除缓存及共享 I/O 变化，不能归因尾延迟差异；积压未改善，不保留并发选项。实验容器已停止，原 relay 恢复运行；原有性能库未清理。

## 成组认领实验

线程栈显示认领路径存在数据库等待，下一项实验在事务中按事件 ID 顺序锁定仍满足到期时间、状态和观测尝试次数的行，再用单条 UPDATE 成组认领，提交后发送。保留尝试次数保护和原有确认、退避、租约及稳定事件 ID；不改变公共 API 或数据库结构。与原来每十行十次 UPDATE 比较，是否保留由真实 OceanBase 正确性测试和相同负载实测决定。

- [独立 OceanBase 回归](phase2-relay-bulk-oceanbase-test.log)：32 项，29 项通过，3 项条件测试跳过；包括双 relay 读取相同 20 条快照的竞争、失败回滚、过期认领和旧发送者保护。
- [真实 RocketMQ 停机恢复](phase2-rocketmq-fault-73607be1e0a8/report.md)：H2 与远端隔离 broker，101 个资金事件全部收到，测试专用 inbox 验证重复投递及提交前后失败；未替代真实消费者验证。
- [变异测试](phase2-relay-bulk-mutation-test.log)：将更新行数检查取反，异常行数用例失败（预期没有抛异常）；随后恢复源码。
- [Java 25 全仓 clean verify](phase2-relay-bulk-clean-verify.log)通过；真实外部依赖测试结果以上述独立记录为准。
- [试部署记录](phase2-relay-bulk-deployment-20261117.md)：备份 JAR 后更新原 relay 容器，不更换容器或数据卷。
- [两分钟对照](phase2-account-performance-ab24ee6b9fa74d049117cac504739ccd/report.md)：6,401 笔全部成功、零丢弃或中断，p95 1,072.7 ms，结束待投递 2,653 条，余额及借贷平衡无差异。单次顺序样本不足以证明优于原方案的 2,948 条，且仍持续积压；源码回退，不保留该 SQL 方案。
- 同轮 relay 数据库审计 30 秒样本：95 次事务结束平均 96.27 ms，190 次更新平均 49.08 ms；字段为空时不根据 SQL 文本推断具体语句。样本支持继续调查事务提交成本，不代表整个测试的耗时分布。

## 50 条批次实验

- 恢复原认领 SQL，将认领和成功确认批次从 10 增至 50；稳定 ID、60 秒租约、尝试次数保护与重试策略不变。批次加大意味着确认前崩溃可能使更多消息重复投递，仍要求消费者按事件 ID 幂等。
- [Java 25 全仓构建](phase2-relay-batch50-clean-verify.log)通过；[OceanBase 账本回归](phase2-relay-batch50-oceanbase-test.log)32 项中 29 项通过、3 项条件跳过；[51 条跨批次双 relay 竞争](phase2-relay-batch50-race-oceanbase-test.log)通过。
- [真实 RocketMQ 停机恢复](phase2-rocketmq-fault-06db6d6150ad/report.md)：H2、远端隔离 broker 和测试专用 inbox；101 个资金事件送达，重复投递及提交前后失败只产生一次测试效果。不能替代真实业务消费者验证。
- 试部署到原容器 `onecard-dev-account-phase2`，JAR SHA-256 `6a8d67f5d89a23e706c473ae03eba54dc76b2c3c8d23a874baaaf552fd3d6671`；远端 `/home/admin1/onecard-dev/phase2/releases/relay-batch50-6a8d67f5d89a` 保存新包及部署前包，原始串行版本另有备份。
- [受干扰诊断样本](phase2-account-performance-df7733697bdb45f287542ec6fac39d4e/report.md)中错误启动后停止了隔离 broker；6,400 笔均成功、p95 22.66 秒，结束快照 280 条待投递。环境变化及请求排队使其不能作为受控对照。
- [无额外服务启停的两分钟复测](phase2-account-performance-0ecc13bcc10546228697c56b5c6da9ec/report.md)6,401 笔均成功，零丢弃/中断，p95 1.97 秒、p99 2.40 秒；测试结束后数据库快照无待投递、人工复核、余额或分录差异。快照采集时间晚于停写，不构成精确排空时间；与先前测试为顺序样本，延迟差异不能直接归因。

## 长时结论与环境恢复

- [30 分钟长测](phase2-account-performance-944aa7e7115b4f16a0b7bcdf4b216375/report.md)在 3,200 笔/分钟、92/7/1、1,796 个均匀合成账户下完成 96,000 笔，零失败、零丢弃、零中断；p50 244.4 ms、p95 19.58 s、p99 28.77 s。结束快照有 3,992 条待投递，峰值采样约 4,196 条，停止写入后约 3 分钟清零；余额投影、借贷平衡、操作到 outbox、资金操作到 journal 均无差异。
- 长测连接池等待最高 180，故障样本和持续负载都说明资源等待仍是阶段性能阻断项。上述报告是开发环境证据，不是生产容量结论。
- 50 条批次运行后按“未测出可归因改善即回退”的性能规则恢复 10 条批次串行版本；远端当前 `onecard-dev-account-phase2` 健康，JAR SHA-256 为 `f510632ebad5e9d213d9bc09086e419f9c9f5a48d38015f808f86a4d64b6704a`。7G/3G/1G 临时 OceanBase 配置已恢复为 6G 实例、2G `onecard_unit` 和 4G `cache_wash_threshold`；故障测试容器保留但停止。
- 回退后 [Java 25 全仓 clean verify](phase2-relay-serial-clean-verify.log)通过，[独立 OceanBase 最终账本回归](phase2-relay-serial-final-oceanbase-test.log)32 项中 29 项通过、3 项条件跳过。
