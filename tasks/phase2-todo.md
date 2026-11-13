# 阶段 2 任务清单

本清单跟踪阶段 2 执行状态。阶段 1 与阶段 2 准入已完成；账户契约、业务 V1、账户/卡生命周期、OceanBase 账务并发和跨卡预留竞争已落地验证。远端 `admin1@192.168.0.41` 的 `onecard-dev` OceanBase/RocketMQ 服务保持运行供后续复用。全仓 JDK 25 `clean verify`、OpenAPI lint/测试和依赖审计通过；提交后响应丢失、outbox 故障恢复和业务性能报告仍未完成。阶段 2 开发不自动授权公网 API、真实渠道、生产资金写入或终端离线额度。

- [x] 任务 0：阶段 2 准入与基线复核（阶段 1 合并提交及 required checks 已核对；OceanBase/Flyway、安全和网络边界证据已核对；OpenAPI 文件/CI 门禁缺失及未决资金、卡务、调用权限规则已明确记录）
- [x] 任务 1：冻结账户/卡务规则与 DTO/OpenAPI 契约；验证：OpenAPI 4 项工具测试通过、lint 通过，规则见 [ADR-0012](../docs/adr/0012-account-v1-ledger-and-authorization-rules.md)。
- [x] 任务 2：建立业务 V1 迁移与数据库约束；验证：远端 OceanBase 空 schema 安装/重复迁移、运行账号 DDL 拒绝、schema 隔离及 15 项账户账本集成通过，证据见 [迁移报告](../artifacts/oceanbase-smoke-e8cd9e9609f1/report.md)。
- [x] 任务 3：交付账户/卡介质生命周期与余额查询；验证：生命周期、余额、审计和 OAuth scope/azp 路由测试通过。
- [ ] 任务 4：幂等双重记账、OceanBase 并发/跨账户验证及 journal 对账已通过；服务层模拟“提交结果丢失后重试”通过，真实 HTTP 响应断连故障注入仍待验收，证据见 [账本集成测试日志](../artifacts/oceanbase-smoke-e8cd9e9609f1/migration-2.log)。
- [ ] 任务 5：预留创建、复核、结清和释放已实现；OceanBase 跨卡/设备并发预留和同预留并发部分结清均通过，事务故障恢复仍待验收，证据见 [账本集成测试日志](../artifacts/oceanbase-smoke-e8cd9e9609f1/migration-2.log)。
- [ ] 任务 6：远端持久服务已启动；RocketMQ 重复事件与 outbox 重试投递/broker 重启 smoke 已验证，证据见 [消息报告](../artifacts/business-profiles-934337038de7/report.md)；待验收 OceanBase 账务事务崩溃窗口、broker 停机期间账户应用退避恢复与消费端去重。
- [ ] 任务 7：92/7/1 业务 k6 场景与四站点分配已实现并解析检查；完整 96,000 笔运行、热点数据模型、故障期性能报告仍待执行。
- [ ] 任务 8：阶段 2 退出评审

当前入口状态和各任务的验收、依赖、验证命令见 [`phase2-plan.md`](phase2-plan.md)。完成每项任务后，在此清单追加简短证据链接与测试结果；不得仅因服务启动、Actuator 健康或阶段 1 平台压测通过而勾选业务任务。
