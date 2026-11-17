# 阶段 2 退出评审草稿

状态：未通过。以下结论基于当前未提交工作树及开发服务器测试证据，不代表生产启用。

## 已取得证据

- 账户和卡状态、按操作授权、幂等资金操作、预留、不可变复式分录、余额投影、审计和 outbox 已实现；账户 HTTP 契约保存在 `docs/api/openapi/account-service.yaml`。
- Java 25 全仓 `clean verify` 通过；OpenAPI 规则测试和 lint 通过，基于当前 HEAD 的兼容性检查无契约变更，npm audit 重试结果为零已知漏洞。条件运行的远端测试另见其独立日志。
- [OceanBase 重启和账本回归](oceanbase-smoke-a261547da0de/report.md)覆盖并发、连接中断、进程崩溃和重启；[真实 broker 故障验证](phase2-rocketmq-fault-0a8c896e33fb/report.md)覆盖恢复期写入、消息重试、测试专用消费者去重及账务核对。
- [四站点均匀负载](phase2-account-performance-4f86244838874c46a9a4ec324d2d2bde/report.md)在临时开发配置下完成 30 分钟、96,000 笔且无失败或丢弃；结束时 6,224 条待投递约 14 分钟后观察到清零，恢复期间有其他隔离测试共享主机，详见[环境与恢复记录](phase2-account-performance-4f86244838874c46a9a4ec324d2d2bde/context.md)。
- [目标速率两分钟 broker 故障观察](phase2-account-performance-8894e1a9d2f94cc8afe43395346a8a2e/fault-recovery.md)期间 6,400 笔请求成功并全部对应已发布事件；负载结束后积压排空。此观察未验证真实业务消费者。
- [目标速率三分钟 broker 停机观察](phase2-account-performance-82106190c43344c7b894fe5d9facf51e/fault-recovery.md)期间 16,001 次请求成功，结束账务和本轮事件/分录完整性无差异，事件最终全部发布；未验证真实消费者。
- [四账户两分钟热点测试](phase2-account-performance-22ec7144e2da491fbb5bf3680f491bde/report.md)6,400 笔均成功，对应事件最终发布；p95 26.70 秒，长期稳定性及热点延迟目标尚未确认。
- [四账户五分钟热点预检](phase2-account-performance-42fe314fcb2b412688c5be2259f19524/report.md)16,000 笔均成功，结束时 9,022 条待投递最终排空；p95 19.11 秒，账务复核无差异。
- [四账户 30 分钟热点复测](phase2-account-performance-150ca97bc20441aab292e9eeea921da7/report.md)96,001 次请求成功、零丢弃或中断，p95 4.84 秒，结束快照账务无差异、43,641 条待投递，之后全部发布；实际活跃 VU 峰值 699，恢复时切换了数据库配置。
- [双 relay 两分钟观察](phase2-account-performance-f30e43b2a2ef4bc2b6cf6249fe560e0a/context.md)6,401 笔成功、零丢弃或中断，结束有 3,215 条待投递，之后全部发布；此顺序观察不能证明相比单 relay 的吞吐改善。
- [50 条批次 relay 的最新 30 分钟复测](phase2-account-performance-944aa7e7115b4f16a0b7bcdf4b216375/report.md)完成 96,000 笔，零失败、零丢弃、零中断，账务余额和借贷平衡无差异，操作到 outbox、资金操作到 journal 均无缺失；p95 19.58 秒、p99 28.77 秒，结束积压 3,992 条并在停止写入后约 3 分钟清零，连接池等待峰值 180。该结果不能作为阶段性能通过。

## 尚未通过

- [四账户极端热点诊断](phase2-account-performance-c4b4e2afe8f34e939d6cd787eb0b6bfa/context.md)在 3,200 笔/分钟到达率下未满足请求门槛，p95 约 38.5 秒并有 411 次中断；实际热点分布及该场景的验收目标未确定。
- [四账户 30 分钟热点测试](phase2-account-performance-d8de4eaf462f45d6afb0008778a3224a/report.md)完成 95,760 笔且响应全部成功，但达到 1,500 VU 上限并丢弃 240 次计划迭代；p95 20.35 秒，结束时 44,961 条事件待投递，之后全部发布。余额、借贷平衡及本轮分录/事件完整性无差异；恢复期间切换了数据库配置，见[记录](phase2-account-performance-d8de4eaf462f45d6afb0008778a3224a/context.md)。
- [清理其他容器后的四账户和十六账户对照](phase2-hotspot-configuration-comparison-20261116.md)仍有大量中断；账务快照无差异，停止负载后积压已排空。完整锁等待和连接池数据未采到，根因仍需进一步区分。
- 开启 relay 后分散到 1,796 个账户的短测也未通过，并观察到数据库分录插入和较高主机 I/O pressure；设备隔离与连接池等待仍需验证，见[存储观察](phase2-hotspot-configuration-comparison-20261116.md)。
- 独立管理端口复测确认连接池饱和及超时，负载结束后等待和 outbox 排空；数据库和存储层的具体贡献仍未完成隔离。
- 真实业务消费者尚未实现；测试消费者的一次业务效果不能证明未来消费者正确去重。目标速率下已观察到三分钟 broker 故障后的发布恢复，但超过人工复核阈值的故障和消费者的端到端效果尚未验收。
- 两次四账户 30 分钟测试结束时分别积压 44,961 和 43,641 条事件；双 relay 两分钟观察结束时积压 3,215 条。它们都在负载停止后排空，但不能据此认定 relay 可持续跟上目标写入速率；实际热点分布、允许积压及恢复目标尚未批准。
- 50 条认领/确认批次的 OceanBase、51 条竞争和 broker 故障测试均通过，但 30 分钟实测未显示可归因收益，已回退到 10 条批次串行实现；见 [relay 调查](phase2-relay-investigation-20261117.md) 和 [回滚记录](phase2-relay-serial-rollback-20261117.md)。
- [数据库与 relay 顺序对照](phase2-storage-relay-isolation-20261117.md)显示共享环境中连接池满载时存在大量提交等待；relay 开启/停止两轮 p95 分别为 14.32 秒和 0.77 秒。日志 I/O 模式切回默认后仍有低延迟样本，无法归因于参数；当前仅有一块虚拟持久盘，物理日志/数据隔离尚未验证。
- 用户确认继续使用现有单盘。[60 连接池与 relay 批次实验](phase2-relay-pool60-batching-20261117.md)中，10 条和 50 条十分钟运行均完成目标请求但有持续积压；100 条三十分钟运行完成 85,291 次、丢弃 10,566 次、中断 143 次，p95 41.74 秒，账务与关联完整性无差异。100 条已回退，远端恢复 10 条；租户内存 3G→4G 的单参数实验尚待验证。
- 阶段任务要求的性能报告仍需补齐目标资源下的索引规模增长、充分的 I/O 和故障期测量。当前结果为共享开发环境样本，不能认定生产容量。
- 单笔/余额上限、财务科目编码与异常款时点，以及生产身份、备份恢复和部署条件仍按现有规则作为生产启用门禁。

详细任务及历史结果见 [阶段任务计划](../tasks/phase2-plan.md)和[执行清单](../tasks/phase2-todo.md)。
