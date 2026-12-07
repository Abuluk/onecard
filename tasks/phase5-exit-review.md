# OneCard 阶段 5 退出评审

**评审日期**：2026-12-04
**评审对象**：`onecard-device-service` 阶段 5 开发实现与测试服务器开发栈  
**评审结论**：阶段 5 开发任务 0–14 完成。开发验收及开发栈部署/回滚通过；生产启用不在本评审批准范围内，Phase 3 容量与正式 CA、硬件/站点、通知和合规门禁仍未通过。

## 已验证证据

- 2026-12-04 根 Maven `verify` 通过 19 个模块、107 suites / 449 tests / 0 failures / 0 errors / 41 环境门控跳过；设备服务 141 项测试 / 5 skips。apigen 4 项测试、4 份 OpenAPI lint、API diff、模拟器语法和普通/secure Compose 静态解析均通过。
- 任务 6：测试服务器 OceanBase 上两个独立数据库会话争抢同一设备命令，只有一个有效 `AWAITING_ACK` attempt。临时 device service lifecycle worker 将过期 ACK 租约恢复为 `RETRY_WAIT`/`ACK_TIMEOUT`。开发 Hikari 新连接固定 UTC 会话时区，新增时钟相差 8 小时的 gauge 回归测试。
- 任务 7/8：本机国内 RocketMQ 5.3.1 故障报告 `artifacts/device-phase5-broker-fault-2cefa0c69dbf/report.md` 为 PASS，broker 恢复后 18.7 秒排空；Device/Access/Transaction 集成 suite 共 5 项，0 失败、0 错误、0 跳过，覆盖 topic/group 隔离、重试、重复、DLQ 查询及审计回放。真实 RocketMQ consumer 集成还覆盖风险确认恢复至 `COMPLETED` 和重复事件无第二次账户命令调用。服务器隔离 mTLS/ACL sidecar 的 OceanBase/RocketMQ 发布、交易副作用及 Access inbox 证据见任务清单。
- 任务 9：七条原始 N9E PromQL 均完成触发/恢复验证。认证拒绝来自设备服务指标，backlog age/manual review 来自 OceanBase 合成 outbox，发布失败/metrics refresh failure/transaction DLQ 使用带唯一测试标签的合成 Prometheus remote-write 序列，service availability 使用独立合成 `up` 序列。清除对应时序与本轮 N9E 历史后，活动事件为 0，规则阈值、评估间隔、disabled 状态和通知设置恢复；没有绑定外部通知渠道。
- 最新设备镜像 `sha256:f53419117d7a6c3d565ee7bdbbb649102d83c4582b3589f92d0a050b74cf9c0c` 已部署至 `192.168.0.41`；旧镜像 `sha256:8d7c0fb0db696eeb4d6773d29aea04aed04e876cf7800cddeb39c1b461581bd4` 保留为 `rollback-phase5-device-utc-clock-20261203`。已实际回滚至旧镜像并通过 health/liveness/readiness，再恢复新镜像并再次通过。device/transaction/access 均 healthy、无宿主端口，schema 为 V14/V11/V1。

- 最新根 Maven `verify` 通过，19 个模块、107 个测试 suite 共 447 项测试，0 失败、0 错误，40 项环境门控跳过。设备服务 139 项测试中 4 项环境门控跳过。
- 5 份 OpenAPI 文档 lint、apigen 4 项测试和以 `1c520f3` 为基线的 API 兼容性 diff 通过。设备 API 为 0 major、9 minor、20 patch；transaction API 为 0 major、3 minor、3 patch。
- 设备审计分页查询集成测试覆盖分页、过滤、时间边界、非法分页、缺失设备、租户越权和详情脱敏。
- 独立 secure RocketMQ broker 的 DLQ query ACL/mTLS 集成测试、broker 中断恢复冒烟和本地 mTLS 设备模拟测试已有通过记录，详见 [phase5-todo.md](phase5-todo.md)。
- 2026-12-03 使用国内 1Panel RocketMQ 镜像重跑 broker fault smoke，broker 恢复后 35.2 秒排空，三份 gated suite 零跳过；覆盖 outbox 恢复、topic 隔离、消费者重试/重复去重和审计 DLQ 回放，临时容器和网络清理通过。报告位于 `artifacts/device-phase5-broker-fault-8dc399a4eef4/report.md`。该本机 H2 演练不等价于服务器真实 broker 背景流量竞争和反压。
- 本地 H2 开发负载基线使用 150 张独立测试证书、4 个站点、3,300 条消费事件、150 条状态事件和 2,000 条较旧 ACCESS/VERIFICATION 事件。最新运行中消费事件在 14.723 秒内全部接受，事件 p50/p95/p99 为 544.693/660.430/798.503 ms；背景队列仍有 2,000 条时消费 outbox 经成功发布桩于 1.562 秒排空，状态队列 31 ms，背景队列 403 ms，pending 归零。独立超时后重连场景中，150 个设备在 2.082 秒内重连，heartbeat p95 为 529.186 ms，150 条审计及状态通知均生成。CPU、堆、GC、线程、Hikari 和积压数据见 [phase5-todo.md](phase5-todo.md)。该结果不等价于真实 OceanBase/RocketMQ 压力或阶段 3 容量结果。
- 2026-12-03 使用 150 张测试证书重跑 embedded mTLS 三终端协议模拟和四站点负载套件，3 项测试全部通过、0 跳过。3,300 条消费事件在 13.760 秒接受，239.82 events/s，p50/p95/p99 为 553/658/691 ms；5,300 条 outbox 在旧 ACCESS/VERIFICATION 积压 2,000 条时，消费队列排空 1.426 秒、背景队列排空 399 ms，pending 最终为 0。运行仅使用 H2 和发布成功桩，不能代替真实 RocketMQ/OceanBase 竞争、重连风暴或阶段 3 容量报告。
- 测试服务器运行设备镜像 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb`，healthcheck 和 actuator health 均为 UP，无宿主端口映射。旧镜像 `sha256:25ad0d284dfa23d1ebe4bb52a9a704c9c740f22e753084c31d32a1db623cac05` 已实际恢复并健康，再切回新镜像并健康。新旧镜像分别保留为 `phase5-audit-20261202` 和 `rollback-audit-20261202`。
- 本轮最终设备镜像 `sha256:c0f97591d42030daa10119da25b767d3b6ab9674e27d9646e53711ba9f76f4db` 已从本机构建归档上传，旧镜像 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb` 保存为 `rollback-phase5-final-20261202`；实际切回旧镜像确认 health UP 后恢复新镜像并确认 health UP。最终 device/transaction/access 均 healthy 且无宿主端口，schema 为 V14/V11/V1。transaction/access 当前镜像分别为 `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426` 与 `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99`。
- 2026-12-02 本机 Maven verify 后，本机 Docker 构建并经 SSH Docker context 上传 transaction/access 镜像。当前 transaction `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426`、access `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99` 均 healthy、无宿主端口；旧镜像保留在 `rollback-transaction-stack-20261202` / `rollback-access-stack-20261202`。数据库迁移保持 device V14、transaction V11、access V1，消费者及协议/outbox 开关仍关闭。transaction 旧镜像的主容器实际回滚达到 health UP；Access 旧镜像在隔离容器成功校验 V1 并在 282.7 秒后启动 Tomcat，liveness 为 UP。主 Access 回滚演练在 90 秒健康探测窗口内恢复新镜像，没有等待旧版本完整启动。
- 测试服务器临时 mTLS sidecar 使用测试证书和 OceanBase V14 schema，通过 SSH tunnel 运行终端模拟器。设备激活、heartbeat、消费事件、影子报告及命令轮询完成；数据库结果为 ACTIVE、1 条 activation proof、3 条 heartbeat、1 条 inbox、1 条 outbox、1 条 audit。重复事件未增加 inbox/outbox。全部 tenant 测试记录、sidecar、证书和 tunnel 已清理，原部署实例保持 healthy。该运行验证了测试证书链和协议路径，不启用主实例的协议/消费者开关。
- 隔离 transaction/account sidecar 通过真实 OceanBase V4/V11 和账户服务验证 CNY 100.00 合成余额被 transaction service 扣减 10.00，transaction 达到 `COMPLETED`；重复 operationId 返回原 journal，余额仍为 90.00。风险 PASS 来自临时 stub，且该交易由 transaction API 发起，不是 RocketMQ 消费；全部临时账户、卡、账务、审计/outbox 与 transaction 行已清零。
- Nightingale 已导入 GreptimeDB 数据源、两个 dashboard 和七条默认停用告警；服务不可用规则已用合成时序验证触发和恢复。测试时序及告警当前事件已清除。
- 2026-12-02 在 Nightingale 中将七条 OneCard 规则逐项临时替换为合成 PromQL，7 条全部触发并在切换到空结果后恢复；随后恢复原查询、阈值、30 秒评估周期和 disabled 状态，确认活动事件为 0、本轮合成历史行已清除。七条规则的 `notify_channels` 均为空。该结果验证告警引擎生命周期，不验证原始设备/transaction PromQL 对真实指标的触发或外部通知投递。
- 2026-12-03 在隔离 sidecar 中完成测试服务器 RocketMQ 到 OceanBase 消费联测。设备 outbox relay 通过 TLS/ACL 发布消费、访问、核验事件；transaction consumer 收到消费 envelope 并经真实账户/交易服务提交三笔各 CNY 10.00 的借记，账户余额从 100.00 降至 70.00。重置一条已发布的合成 outbox 记录后再次投递相同 messageId，transaction inbox 保持单条 PROCESSED 记录，账户 operation 保持单笔 POSTED 账务，余额未再次下降。Access consumer 将 VERIFICATION 和后续 ACCESS 事件写入独立 OceanBase inbox。两条使用重复 `sourceRef` 的失败事件保持 RECEIVED 并被重试，没有重复记账。原 broker 消费事件的 transaction state 保持 `POSTED_PENDING_CONFIRMATION`。另一次隔离交易服务复现用有效 operator JWT 重提该状态，风险 stub 明确返回 `PASS/POSTED/usageReserved=false`，服务状态推进至 `COMPLETED`；它证明确认状态转换，但未补齐原 broker 消费事件的最终风险确认，因此任务 8 仍未关闭。
- 测试结束后按唯一租户、账户、卡和 operation 标识清理所有 device outbox、transaction/access inbox、account/card、journal/ledger、audit 和余额测试行，逐表计数为 0。临时 RocketMQ broker、NameServer、device/transaction/access/account/OIDC sidecar 与测试签名密钥目录已移除。主开发服务和已部署镜像未被重启或替换。
- 2026-12-03 增加 oversized device event HTTP 413 回归测试，设备协议 API suite 23 项通过；根 Maven 全量 `verify` 106 suites、439 tests、0 failures/errors、38 gated skips。
- 2026-12-03 新增 outbox 优先级并发测试，验证 ACCESS broker send 阻塞时消费消息仍通过独立调度器发布；新增完整 H2 V11 交易恢复测试，风险确认首次超时后 recovery worker 推进至 `COMPLETED`，原消费事件重放未重复调用借记。根 Maven `verify` 当前结果为 106 suites、441 tests、0 failures/errors、38 gated skips。
- 2026-12-03 新增真实 RocketMQ transaction recovery 集成，国内 1Panel 5.3.1 临时 broker 上消费 listener、H2 V11 inbox、交易服务和 recovery worker 完成风险确认恢复，原 messageId 重投未重复调用账户命令；原有重试/DLQ suite 与新用例共 2/2 通过、0 跳过，所有临时资源清理通过。该证据仍不替代服务器生产 ACL/TLS broker 对同一事件的终态复验。
- 2026-12-03 根 Maven 全量 `verify` 在新增真实 RocketMQ 集成后再次通过，106 suites、442 tests、0 failures、0 errors、39 gated skips。
- 2026-12-03 transaction 恢复配置通过本机 Docker 构建及 SSH Docker context 部署，镜像 `sha256:a2f4337f9df5cc5f5b6c0be47439d987cc47d862f7e3b0f4ff1eb0889fd0da75`；旧镜像 `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426` 保留为 `rollback-phase5-pre-recovery-20261203`。实际回滚到旧镜像，在 OceanBase V11 上约 61 秒后 health UP，再恢复新镜像并 health UP。transaction 开发恢复开关为 true、数据库表无测试交易且容器未发布宿主端口。
- 开发 Compose 与阶段 2/5 RocketMQ 故障脚本使用 `docker.1panel.live` 的 RocketMQ 5.3.1 固定摘要；本机从该国内镜像源拉取返回相同摘要。现有 broker 未重启。
- 2026-12-03 增加设备 `DEVICE_STATE`、`DEVICE_COMMAND` 消息契约与独立 outbox 批次/线程；真实 RocketMQ 5.3.1 集成测试确认两类消息到达各自 topic 和 consumer group。状态/命令正文不进入通知消息，事务性 outbox writer 的完整 H2 V14 测试通过。
- 2026-12-03 设备协议入口改由 `DeviceProtocolAdapter` 和 `HttpsJsonDeviceProtocolAdapter` 承接；设备模块 API、mTLS 和激活测试通过。终端/厂商 adapter 输入仍为外部门禁。
- 2026-12-03 最新设备镜像 `sha256:5821dccd793deea2fabf3c305d47252662b80e4f70015caa74f22c05c6d81d2c` 已部署，旧镜像 `sha256:c0f97591d42030daa10119da25b767d3b6ab9674e27d9646e53711ba9f76f4db` 保留为 `rollback-phase5-pre-state-command-20261203`。实际回切旧镜像 health/Actuator UP 后恢复新镜像并确认 health、liveness、readiness UP；OceanBase device schema 维持 V14，未重建其他服务。

## 后续启用门禁

- 2026-12-03 服务器原始设备指标采集复验：3 次未认证管理请求返回 401，device actuator 导出认证拒绝和 4xx 计数，Categraf 写入后 GreptimeDB PromQL 查询返回 `onecard_device_authentication_rejections_total{application="onecard-device-service",route="management"}=3`。这证明原始设备指标采集链路可见，但 N9E 规则仍停用且通知路由未验证。
- 2026-12-03 原始 N9E 认证规则触发复验：保持认证失败 PromQL 不变，临时提高真实拒绝计数使 GreptimeDB rate 达到 1.38，N9E rule_id=2 实际生成当前告警；恢复原 disabled/评估配置并删除本轮 rule_id=2 当前与历史事件后，相关记录为 0。通知通道仍为空，因此仅证明原始指标到告警引擎链路，不证明外部通知投递。

- 2026-12-03 修正 Compose recovery 环境变量映射，直接传入 `TRANSACTION_RECOVERY_ENABLED=true` 供 `application-dev.yml` 使用。transaction 容器仅重启一次，镜像摘要不变、health UP，旧变量为空，其他服务未重建。

- 开发服务器主实例 `ONECARD_DEVICE_REGISTRY_ENABLED`、`DEVICE_PROTOCOL_LISTENER_ENABLED`、`DEVICE_OUTBOX_ENABLED`、transaction consumer、Access consumers 和 DLQ replay 均保持关闭；transaction recovery 已开启。以上 feature flag 状态是本次开发部署的 fail-closed 配置。服务器隔离 sidecar 的真实 TLS/ACL 消息交易终态尚未针对之前清理的单条事件重放，但同一 listener、交易 recovery 和 broker 路径已通过本机真实 RocketMQ 集成验证到 `COMPLETED`。正式 consumer 上线前仍应复验目标环境 ACL/TLS 和目标数据。
- 七条 OneCard 原始 PromQL 的规则触发/恢复均已验证；部分 counter 使用合成 remote-write 序列验证规则表达式，并不声称触发了生产故障。所有规则没有绑定 notification channel，外部通知投递尚未验证。
- 150 设备负载/重连风暴基线使用 H2 和成功发布桩，另有远端 OceanBase 行锁竞争和 RocketMQ broker 停机恢复证据。尚未取得持续真实 OceanBase/RocketMQ 低优先级竞争下的远端资源曲线；此项不作为开发任务 0–14 未完成项，仍须由 Phase 3 容量与生产 SLO 验收覆盖。
- 测试服务器 outbox 发布/交易/Access inbox 的真实消息证据和原 broker 事件状态详见任务清单。成功处理、幂等、失败重试及服务端 recovery 各自有对应证据；实际业务部署的正式 broker consumer 仍关闭。
- 冷启动回滚 Access 镜像完成 OceanBase V1 校验并在约 283 秒后启动；Compose Spring 服务健康检查现有 5 分钟 startup period。各服务健康并不替代真实交易/访问消费者和消息积压验收。

## 独立后续门禁

- 阶段 3 已按 1 TPS 当前开发机稳定档结项；96,000 笔/30 分钟过载对照未通过且不再是阶段结项门槛。高并发与生产容量仍需分别验证，本次阶段 5 设备负载结果不能替代这些证据。
- 真实终端/厂商协议与硬件、生产 CA、现场网络、生产告警通道及合规评估仍需各自负责人完成验收后才能生产启用。

本评审确认开发任务 0–14 完成，不代表批准开启生产流量或删除上述门禁。
