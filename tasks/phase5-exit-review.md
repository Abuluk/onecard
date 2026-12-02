# OneCard 阶段 5 退出评审

**评审日期**：2026-12-02  
**评审对象**：`onecard-device-service` 阶段 5 开发实现与测试服务器开发栈  
**评审结论**：未批准阶段 5 退出。核心功能代码、契约和本地开发验证已交付，远端开发栈已部署并验证镜像回滚；仍有必须在退出前完成的实时消息/数据库验收。

## 已验证证据

- 根 Maven `verify` 通过，19 个模块、437 项测试，0 失败、0 错误，38 项环境门控跳过。设备服务 133 项测试中 3 项环境门控跳过。
- 5 份 OpenAPI 文档 lint、apigen 4 项测试和以 `1c520f3` 为基线的 API 兼容性 diff 通过。设备 API 为 0 major、9 minor、20 patch；transaction API 为 0 major、3 minor、3 patch。
- 设备审计分页查询集成测试覆盖分页、过滤、时间边界、非法分页、缺失设备、租户越权和详情脱敏。
- 独立 secure RocketMQ broker 的 DLQ query ACL/mTLS 集成测试、broker 中断恢复冒烟和本地 mTLS 设备模拟测试已有通过记录，详见 [phase5-todo.md](phase5-todo.md)。
- 本地 H2 开发负载基线使用 150 张独立测试证书、4 个站点、3,300 条消费事件和 2,000 条较旧 ACCESS/VERIFICATION 事件。消费事件在 13.991 秒内全部接受，事件 p50/p95/p99 为 494/713/760 ms；消费 outbox 在背景队列仍有 2,000 条时经成功发布桩于 1.443 秒排空，背景队列随后 308 ms 排空，pending 归零。JVM/线程/Hikari/outbox 年龄数据见 [phase5-todo.md](phase5-todo.md)。该结果不等价于真实 OceanBase/RocketMQ 压力结果。
- 测试服务器运行设备镜像 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb`，healthcheck 和 actuator health 均为 UP，无宿主端口映射。旧镜像 `sha256:25ad0d284dfa23d1ebe4bb52a9a704c9c740f22e753084c31d32a1db623cac05` 已实际恢复并健康，再切回新镜像并健康。新旧镜像分别保留为 `phase5-audit-20261202` 和 `rollback-audit-20261202`。
- 本轮最终设备镜像 `sha256:c0f97591d42030daa10119da25b767d3b6ab9674e27d9646e53711ba9f76f4db` 已从本机构建归档上传，旧镜像 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb` 保存为 `rollback-phase5-final-20261202`；实际切回旧镜像确认 health UP 后恢复新镜像并确认 health UP。最终 device/transaction/access 均 healthy 且无宿主端口，schema 为 V14/V11/V1。transaction/access 当前镜像分别为 `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426` 与 `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99`。
- 2026-12-02 本机 Maven verify 后，本机 Docker 构建并经 SSH Docker context 上传 transaction/access 镜像。当前 transaction `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426`、access `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99` 均 healthy、无宿主端口；旧镜像保留在 `rollback-transaction-stack-20261202` / `rollback-access-stack-20261202`。数据库迁移保持 device V14、transaction V11、access V1，消费者及协议/outbox 开关仍关闭。transaction 旧镜像的主容器实际回滚达到 health UP；Access 旧镜像在隔离容器成功校验 V1 并在 282.7 秒后启动 Tomcat，liveness 为 UP。主 Access 回滚演练在 90 秒健康探测窗口内恢复新镜像，没有等待旧版本完整启动。
- 测试服务器临时 mTLS sidecar 使用测试证书和 OceanBase V14 schema，通过 SSH tunnel 运行终端模拟器。设备激活、heartbeat、消费事件、影子报告及命令轮询完成；数据库结果为 ACTIVE、1 条 activation proof、3 条 heartbeat、1 条 inbox、1 条 outbox、1 条 audit。重复事件未增加 inbox/outbox。全部 tenant 测试记录、sidecar、证书和 tunnel 已清理，原部署实例保持 healthy。该运行验证了测试证书链和协议路径，不启用主实例的协议/消费者开关。
- 隔离 transaction/account sidecar 通过真实 OceanBase V4/V11 和账户服务验证 CNY 100.00 合成余额被 transaction service 扣减 10.00，transaction 达到 `COMPLETED`；重复 operationId 返回原 journal，余额仍为 90.00。风险 PASS 来自临时 stub，且该交易由 transaction API 发起，不是 RocketMQ 消费；全部临时账户、卡、账务、审计/outbox 与 transaction 行已清零。
- Nightingale 已导入 GreptimeDB 数据源、两个 dashboard 和七条默认停用告警；服务不可用规则已用合成时序验证触发和恢复。测试时序及告警当前事件已清除。
- 2026-12-02 在 Nightingale 中将七条 OneCard 规则逐项临时替换为合成 PromQL，7 条全部触发并在切换到空结果后恢复；随后恢复原查询、阈值、30 秒评估周期和 disabled 状态，确认活动事件为 0、本轮合成历史行已清除。七条规则的 `notify_channels` 均为空。该结果验证告警引擎生命周期，不验证原始设备/transaction PromQL 对真实指标的触发或外部通知投递。

## 退出前待验收

- 开发服务器主实例 `ONECARD_DEVICE_REGISTRY_ENABLED`、`DEVICE_PROTOCOL_LISTENER_ENABLED`、`DEVICE_OUTBOX_ENABLED`、transaction consumer、Access consumers 和 DLQ replay 均保持关闭。已通过隔离 audit-management sidecar、临时 RSA/JWKS 和租户绑定 JWT，在 OceanBase V14 上登记并分页查询合成设备审计记录；详情未返回，跨租户请求返回 403，测试行与 sidecar 均已清理。真实 transaction/access 消费者链路仍待验收。
- 七条规则均完成合成触发/恢复；认证拒绝、outbox backlog、manual review、metrics DB 和 transaction DLQ 的原始指标表达式仍未逐项用真实采集指标触发验证。各规则没有绑定 notification channel，实际通知路由未验证。
- 当前 150 设备基线使用 H2 和发布桩。OceanBase 锁等待、真实 RocketMQ topic backlog、broker 恢复 drain、低优先级竞争下消费补传优先级、重连风暴期间资源曲线尚无端到端证据。
- 交易 service 到真实账户服务的账本扣款与幂等已在 OceanBase 侧验证，但设备消费事件仍未通过测试服务器 RocketMQ consumer 触发该副作用；Access 服务真实事件消费者也未在测试服务器启用。重复/乱序开发测试与直接 transaction API 验证均不替代完整 broker 消费链路。
- 冷启动回滚 Access 镜像完成 OceanBase V1 校验并在约 283 秒后启动；Compose Spring 服务健康检查现有 5 分钟 startup period。各服务健康并不替代真实交易/访问消费者和消息积压验收。

## 独立后续门禁

- 阶段 3 的 96,000 笔容量出口、OceanBase 资源调优和生产容量报告继续延期，不计入本次开发负载结论，也不能从阶段 3 清单删除或标记通过。
- 真实终端/厂商协议与硬件、生产 CA、现场网络、生产告警通道及合规评估仍需各自负责人完成验收后才能生产启用。
