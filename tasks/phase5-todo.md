# 阶段 5 任务清单

**状态**：开发进行中。已实现设备登记管理首个垂直切片；任务 0 至 14 尚未全部验收。阶段 3 容量出口按用户要求暂不纳入本阶段开发阻断，但仍保留为阶段 5 退出及生产启用的独立门禁。

本清单与 [实施计划](phase5-plan.md) 一一对应。只有任务的代码、文档、测试和证据均完成后才能勾选。阶段 5 不开放真实设备、生产证书、真实离线额度或未经审批的设备公网入口。

## 当前基线

- [x] 阶段 1 开发平台基线已完成，阶段 2 开发验收已完成，阶段 4 在线交易编排开发已完成。
- [x] 阶段 0 的设备责任边界、在线优先和消息至少一次方向已有暂定方案。
- [x] `onecard-device-api`、`onecard-device-service` 已纳入 Maven 聚合；登记管理首个垂直切片已实现。
- [x] ADR-0015 已冻结阶段 5 开发协议、身份/证书生命周期、入口矩阵、威胁模型、消息安全与默认关闭策略；真实硬件、生产 CA、厂商协议和站点网络仍是后续启用门禁。
- [x] 设备 API/事件/命令完整契约已冻结；`device-service.yaml` 已覆盖登记管理、内部读取、设备事件、命令轮询和命令确认。
- [ ] 设备协议适配、影子、命令、RocketMQ 消费者、模拟器及阶段 5 故障/性能测试尚未完成。

## 当前开发记录

- 已实现设备登记和管理查询；新登记设备固定为 `REGISTERED`。证书指纹标准化为小写并全局唯一，登记自然键为 `tenantId + terminalId`，同内容重放返回原记录，不同内容返回冲突。
- 管理和内部读取入口均默认关闭。开启后分别要求指定 scope、`azp` 调用方 allowlist、匹配的 `tenant_id`，并验证 JWT issuer、audience、签名和过期时间。
- 已实现管理停用、吊销、证书历史和指纹轮换。所有管理写入要求 `Idempotency-Key`；数据库按设备锁定并持久化请求摘要与原结果，审计、证书历史和状态更新处于同一事务。指纹全局不可复用，吊销不可逆；ACTIVE 设备轮换时新证书立即成为当前凭证，旧证书最多保留 300 秒认证重叠并受旧证书有效期约束，停用/吊销立即撤销重叠凭证。V3 迁移和 H2 空库/重跑测试已通过，OceanBase 实际迁移验证仍待完成。
- 已新增设备注册、管理操作快照、审计、证书历史、事件/心跳 inbox、序号游标和连接快照的 Flyway V1–V4 迁移，当前通过 H2 MySQL 兼容模式验证，尚无 OceanBase/MySQL 环境验证证据。
- 当前代码证据：`services/onecard-device-service`、`apis/onecard-device-api`、`docs/api/openapi/device-service.yaml`、`docs/adr/0015-device-protocol-and-identity.md`。
- 首轮登记管理切片验证基线：设备模块 27 项测试通过；全量 Maven `verify` 通过；apigen 4 项测试通过，5 份 OpenAPI lint 通过，`git diff --check` 通过。该基线不包含后续命令和心跳代码。
- 全量 Maven 验证跳过 32 项通过环境变量启用的集成测试，覆盖 Valkey、真实数据库迁移/隔离、RocketMQ、Keycloak、故障注入和负载场景；相应 `ONECARD_*_ENABLED`/`*_TEST_ENABLED` 环境变量未配置，因此未验证这些真实依赖行为。
- 任务 2 证据：`onecard-device-api` 契约测试 4 项通过，覆盖事件信封、命令版本/影子版本、确认结果和状态枚举；`npm run api:lint --prefix tools/apigen -- docs/api/openapi/device-service.yaml` 通过。
- 首个 `device-service.yaml` 尚无已提交旧版本可供兼容性 diff；当前工具只比较已提交合同的修改/删除，需在初始合同进入基线后执行后续兼容性 diff。
- 任务 0/1 证据：全阶段规划已链接本计划和清单；前序遗留映射见计划第 2.2 节，阶段 3 容量门禁保留在本清单末尾。2026-11-27 本地工作区基线干净，Compose 将设备服务放在 `onecard-private` 且不映射宿主端口，debug override 仅发布到 `127.0.0.1`。测试服务器当前容器镜像为 `onecard-dev-onecard-device-service`，容器创建时间 2026-11-23，未发布宿主端口，早于本轮代码，不能作为本轮实现验证。
- ADR-0015 已固定开发入口矩阵、256 KiB 单事件请求上限、5 秒请求时限、mTLS + ES256 开发签名、±120 秒请求时钟偏差、10 分钟 nonce 保留和每设备 5 RPS/突发 20 的开发限流值；专用 8090 TLS listener、PKCS12 key/trust store 校验和设备级令牌桶限流已进入运行配置，默认关闭并有单测。临时 PKCS12 测试 CA 的实际 TLS 握手见后续证据；测试服务器专属证书、生产 CA 和站点网络仍待联测。
- 已冻结事件、命令、确认信封与设备协议 OpenAPI；任务 4/6/7/8 仍负责协议实现、状态持久化和可靠投递，不把契约冻结误记为功能完成。
- 任务 4 当前进度：已实现并测试独立的 ES256 JWS 校验器，覆盖方法/路径/租户/终端绑定、body SHA-256、±120 秒 issuedAt、128 bit nonce、messageId/localSeqNo 提取和非法算法拒绝；事件、心跳、影子上报和激活证明共用校验器、持久 nonce 与统一设备消息序号账本。真实厂商 CA 链和网关注明仍待联测。
- 任务 4 又完成协议入口运行切片：协议 flag 默认关闭，开启测试 flag 后按 X509 指纹匹配生命周期对应的当前凭证；事件写入 `device_inbox`，全局序号 cursor 涵盖事件、心跳、影子上报和激活 proof，同消息重试去重、跨类型序号冲突返回 409，缺少证书返回 401；专用 listener 使用独立 8090 TLS 监听、TLS 1.2/1.3、PKCS12 server key store 和 client trust store，设备级 5 RPS/20 burst 令牌桶限流可独立开启。测试 CA TLS 握手已通过，生产/厂商 CA 与站点网络仍待验收。
- 任务 5 已实现心跳首个切片：heartbeat 与事件共用设备证书、ES256 JWS、时钟、nonce 和 tenant/terminal 校验；独立 inbox 对重复消息和重复序号去重，较旧序号以 STALE 持久化但不会回退连接快照，ONLINE/OFFLINE 按 90 秒默认窗口派生，管理入口可查询设备和连接状态。影子期望状态已实现 256 KiB 限制、规范化摘要、版本条件更新、幂等重放、并发设备行锁和事务审计，并接入命令的 `expectedShadowVersion` 比较。
- 任务 5 追加完成签名影子上报切片：新增 `device_shadow_report` 迁移和设备协议入口，校验证书、ES256 JWS、nonce、消息/序号、状态摘要和 256 KiB 限制；上报版本只允许推进当前 reported shadow，重复消息返回原结果，旧版本保留为 STALE，版本冲突返回 409，并写入审计。H2 迁移、服务单测和 MockMvc 协议测试通过。
- 已补充 `device_nonce` 过期窗口表和唯一约束；同租户/终端 nonce 重放返回 `DEVICE_REPLAY_DETECTED`，过期 nonce 会在新请求到达时清理。协议集成测试已覆盖重复 nonce。
- 2026-11-30 任务 4/5 统一设备消息序号切片：V8 为事件、心跳和影子上报共用 tenant+terminal 下的 `localSeqNo` 与 `messageId` 唯一占用，迁移聚合历史跨类型冲突且保留原 inbox 记录；协议入口统一锁定设备行，重复键冲突事务回滚，事件回执游标涵盖三种消息并兼容旧游标惰性校正。H2 历史迁移测试和 MockMvc 跨类型冲突、游标测试通过；OceanBase 实际迁移仍待远端 schema/账号。
- 2026-11-30 统一序号最终模块验证：`.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am verify` 通过，73 项设备服务测试全部通过，包含历史冲突回填、连续游标和事件/心跳并发争用测试；device-service OpenAPI lint 通过，apigen 4 项测试通过，`git diff --check` 通过。
- 2026-11-30 proof-of-possession 激活切片：设备 `/activation` 在协议 flag 开启后校验 mTLS peer 证书指纹必须是设备当前、未过期 `CURRENT` 证书，使用该证书 EC 公钥验证绑定 POST 路径、tenant/terminal、messageId/localSeqNo、issuedAt、nonce 和精确 body digest 的 ES256 JWS。V10 `device_activation_proof` 持久化 proof identity/body digest，并与统一序号 ledger、nextExpected cursor、REGISTERED 到 ACTIVE 状态及 DEVICE_ACTIVATED 审计在一个事务中提交；cursor 不是 nextExpected、序号被其他消息占用、身份异内容均冲突。相同 proof identity/body 使用新 nonce 可重放原结果，nonce 唯一约束防重放。管理端新增 SUSPENDED 到 REGISTERED 的幂等恢复，不允许管理员直接激活；模拟器先激活并从下一序号发送 heartbeat/event/shadow，覆盖消息序号缺口下的延迟 heartbeat。已覆盖无证书、错证书、错路径签名、序号冲突、nonce 重放、并发激活、恢复权限、状态冲突及审计失败整体回滚。设备模块 `.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am verify` 通过，92 项测试全绿；OpenAPI lint、apigen 4 项测试、模拟器 Node 语法检查、Compose config 和 `git diff --check` 通过。MockMvc 使用合成 X509 证书，真实 PKCS12 mTLS/CA 链握手仍待测试服务器证书联测；远端 `DEVICE_DB_ENABLED` 与协议 flag 仍关闭，V10 尚未在 OceanBase 执行。
- 2026-12-01 mTLS 真实握手自动化验证：新增 SpringBootTest 启动 Tomcat 专用 HTTPS connector，测试运行时使用 keytool 生成临时 PKCS12 服务端/客户端证书和互信 trust store。带客户端证书连接 TLS 1.2/1.3 listener，使用客户端证书私钥签名 activation JWS 并成功完成 REGISTERED 到 ACTIVE；同一 listener 拒绝无客户端证书的 TLS 握手。测试使用临时自签证书，仅证明 connector 和双向认证配置的运行行为，不覆盖测试服务器部署证书、生产/厂商 CA 链或站点网络。设备模块完整 `verify` 通过，94 项测试全绿。
- 任务 6 已完成命令创建、签名查询和确认首个垂直切片：管理 API 仅在 registry flag 开启并通过 provisioning caller、scope 和租户匹配后可用；命令只接受 ACTIVE 设备，按设备行锁和版本游标事务化分配递增版本，以独立请求摘要实现同键重放/冲突，持久化命令和创建审计。最初版本的设备查询为只读 GET，确认校验命令版本、结果摘要、合法状态转换和设备证书签名，重复确认返回原结果，审计 ACKNOWLEDGED。`expectedShadowVersion` 已在当前 desired shadow 版本上校验并持久化。
- 任务 6 取消与过期扫描切片：管理入口新增基于 commandId 的幂等取消，已确认/已过期/失败/死信命令拒绝取消；新增默认关闭的定时过期扫描和配置，过期命令更新为 EXPIRED，取消和生命周期单测通过。持久领取、租约恢复和死信进度见 2026-12-01 新增证据。
- 2026-12-01 命令投递租约切片：保持既有 GET `/commands` 只读，新增设备签名 POST `/commands/poll` 执行数据库原子领取，新增 V11 `device_command_delivery` 逐次记录 ACK 摘要、lease timeout 或过期/取消原因。命令在 60 秒 ACK 租约到期后按 1/2/4/8/16 秒退避重试，最多六次后命令与末次 attempt 转为 `DEAD_LETTERED`；ACK、取消、超时状态同事务写回。设备行锁和条件更新使同设备并发领取仅有一个有效 attempt，模拟器已改用 POST。`DeviceProtocolApiTest` 覆盖只读 GET、重试游标、退避窗口、并发领取、超限死信、过期和 ACK 幂等，20 项接口测试通过；设备完整 `verify` 98 项全绿，device-service OpenAPI lint 与 apigen 4 项测试通过，基于 `1c520f3` 的兼容性 diff 为 0 major/4 minor/10 patch，模拟器 `node --check` 与 `git diff --check` 通过。并发领取测试为共享 H2 数据库上的并发 HTTP 请求，尚未验证独立 JVM/远端数据库竞争；V11 尚未在 OceanBase 执行，生命周期 worker 默认关闭。管理端最终状态查询已补充，投递历史查询、DLQ 人工回放、真实 broker ACL/TLS 和服务器双向证书联测仍待完成。
- 2026-12-01 管理端最终命令状态查询：新增受 registry flag、provisioning caller、scope 和 tenant claim 保护的 GET `/commands/{commandId}`，只返回命令元数据、终态和投递次数，不返回 payload；未知 ID 返回统一 NOT_FOUND。Service/controller 测试通过；device-service OpenAPI lint 和基于 `1c520f3` 的兼容性 diff 通过，完整设备模块 `verify` 101 项全绿，apigen 4 项测试通过。端到端管理员 JWT/OceanBase 环境尚未联测。
- 2026-12-01 命令投递历史管理查询：新增受 registry flag、provisioning caller、scope 和 tenant claim 保护的 GET `/commands/{commandId}/deliveries`，按 attempt 升序返回最多六条投递状态、租约、ACK 摘要、失败类别和时间，不返回命令或 ACK 原文。Service、Controller、带签名管理员 JWT 的 H2 集成测试覆盖顺序、错误 scope/tenant、跨终端隔离、NOT_FOUND、payload 脱敏及默认关闭。任务 6 仍待独立 JVM/远端数据库竞争、OceanBase V11 迁移及启用生命周期 worker 的环境验收。
- 任务 7 已完成可靠投递首个切片：V6 创建 `device_outbox`，设备事件在 inbox 持久化同一事务写入 pending outbox；relay 按消费、访问、核验三类独立 topic 路由，使用 60 秒 claim 租约、`1s/2s/5s/10s/30s` 退避和次数阈值进入 `MANUAL_REVIEW`，RocketMQ producer 默认关闭且 namesrv/topic 全部由环境配置注入。真实 broker ACL/TLS、消费者组和 broker 故障演练仍未完成。
- 2026-12-01 RocketMQ ACL/TLS 客户端安全切片：`common` 增加只在生产客户端创建时读取的 ACL Secret 文件校验、RocketMQ ACL `RPCHook`、TLS server CA/client identity 文件验证；账户和设备 producer、交易和访问 consumer 均配置 ACL 与 TLS，安全 Compose overlay 默认不使用，ACL 文件、证书和密钥只从宿主只读目录挂载。RocketMQ 5.3.1 Nameserver/Broker 本地隔离实测通过：独立 device PUB 身份发送、独立 access SUB 身份按 topic/group 收取、错误 ACL 凭据发布被拒绝。Netty 4.2.19 的默认 HTTPS endpoint 校验与 RocketMQ 5.3.1 无 peer-host TLS engine 不兼容，secure profile 仅在四个 MQ 客户端 JVM 设置 `io.netty.handler.ssl.defaultEndpointVerificationAlgorithm=NONE`；客户端工厂缺少该参数时 fail-fast，CA 链验证仍开启，server CA 必须专用于 RocketMQ。该参数为 JVM 全局 Netty TLS 设置，已在 runbook 标明影响。远端安全 profile、OceanBase 启用、broker 停止/恢复和 DLQ 回放演练仍未执行，任务 7 不勾选。
- 2026-12-01 V12 manual-review 回放：新增受 management scope/allowlist/tenant 约束的 `POST .../outbox/{eventId}/replays`，使用按 tenant+terminal 唯一的 `Idempotency-Key` 持久化操作；只有 `MANUAL_REVIEW` 可重排，重置 relay attempt 并审计之前尝试数，重放请求不重复改状态或审计。Compose 映射 registry 开关和管理/只读 caller allowlist，runbook 记录启用条件。Service、Controller、H2 端到端 replay/审计、V12 migration 测试通过；设备模块完整 `verify` 109 项全绿，OpenAPI lint/diff、apigen 和 Compose config 检查通过。真实 RocketMQ ACL/TLS、broker DLQ/故障回放和 OceanBase V12 迁移仍待执行。
- 2026-12-01 设备 outbox broker 故障恢复联测：新增 `DeviceOutboxRelayTest`，覆盖 consumption/access/verification topic 隔离、消息键与租户/设备/序号元数据、发布失败退避和 `MANUAL_REVIEW` 指标；H2 联测确认失败尝试、错误类型、claim 释放及耗尽状态持久化。新增 `scripts/device-phase5-broker-fault-smoke.ps1` 与 gated `DeviceOutboxRelayRocketMqIntegrationTest`，本机隔离 RocketMQ 5.3.1 实测 broker stop/start、PENDING 重试后 PUBLISHED、消费者收到唯一原始消息。报告落在忽略的 `artifacts/device-phase5-broker-fault-*/`，脚本绑定 loopback 并清理临时容器和网络。任务 7 仍待测试服务器 secure profile 故障恢复、真实业务消费者重复/乱序/DLQ 回放及 OceanBase 迁移验收。
- 任务 8 已完成消费事件首个下游切片：交易服务以独立 consumer group 订阅消费 topic，V10 inbox 按 messageId、payloadDigest 和确定性 operationId 去重，校验事件 payload 摘要和消费字段后调用既有交易编排；下游异常保留 RECEIVED 并返回 RocketMQ 重试。访问/核验消费者实现见追加切片，所有下游的真实 broker 演练仍未完成。设备服务不直接访问账户、交易或风控数据库。
- 任务 8 追加完成访问/核验下游接收切片：Access 服务为 ACCESS、VERIFICATION 配置独立 consumer group/topic，V1 inbox 校验事件类型、schema、payload 摘要，幂等持久化 envelope 摘要、规范化 payload 与时间元数据，不执行权限或核验裁决。Access 模块 11 项单测/迁移/启动测试通过；真实 broker、下游 OceanBase schema、ACL/TLS 和回放演练仍待完成。
- 2026-12-01 Access/transaction 真实 broker 消费联测：gated `DeviceEventInboxRocketMqIntegrationTest` 在 ACCESS 与 VERIFICATION 独立 topic/group 投递三条消息，重复 ACCESS 被 ACK 且 H2 inbox 只有两条记录。gated `DeviceConsumptionRocketMqIntegrationTest` 在 broker 上验证下游首次失败后重试成功、同 messageId 再投递去重并保留稳定 `operationId`；该用例使用 mock 交易服务，不覆盖真实账务提交。`device-phase5-broker-fault-smoke.ps1` 同时执行上述消费者和 outbox broker stop/start，三份 Surefire 报告均无 skip，恢复投递耗时 23.2 秒，临时容器/网络清理通过。transaction OceanBase schema、ACL/TLS broker profile 和真实交易副作用关联仍待验收，任务 8 不勾选。
- 2026-12-01 新增默认跳过的 RocketMQ secure broker 集成测试，使用真实 producer/consumer、不同 ACL 身份、mTLS、topic/group 最小权限和错误凭据拒绝断言；本地隔离 RocketMQ 5.3.1 broker 实测通过。测试需要专用合成消息 topic 和外部 Secret 文件，不能对业务 broker 执行；测试服务器业务消费者/OceanBase 和 secure profile 验收仍待演练。
- 2026-12-01 交易消费重试与 DLQ 切片：设备消费 consumer 由无限重投改为默认 16 次有限重投，配置允许环境覆写 1-100 次；消费 worker 限为 8 个线程，每队列本地 pull cache 限为 64 条。单测覆盖重试数、并发/拉取上限、独立 topic 和非法重试配置拒绝。真实 RocketMQ 5.3.1 集成测试确认消费事件有限重试后进入 `%DLQ%<consumer-group>`，消息 key/body 保持原值；`scripts/device-phase5-broker-fault-smoke.ps1` 同次验证 broker stop/start、outbox 恢复、Access/Verification topic 隔离和 transaction 下游失败恢复/重复幂等，三份 Surefire suite 无 skip，broker 重启后恢复投递。后续已补 outbox 消费优先调度和独立预算；真实负载下的反压仍待验证，任务 7/8 不勾选。
- 2026-12-01 交易 DLQ 审计回放切片：新增 V11 审计表和默认关闭的 transaction DLQ replay API；只从固定 consumer-group DLQ 按原事件 UUID 查询 broker 原消息，校验来源 topic、message key、事件 ID 和 payload digest，再调用现有消费 inbox/交易处理器，不接受请求载荷。API 使用独立 OAuth scope 与 operator allowlist，Broker 查询用独立 ACL 凭据；审计保存 broker message ID、topic、摘要、actor、trace、状态和失败类别，不保存原始 body。新增服务单测、scope/allowlist MockMvc 测试和真实 RocketMQ 5.3.1/H2 集成验证，合成消息经有限重试进 DLQ 后回放为 REPLAYED；第二个 Idempotency-Key 返回 DUPLICATE，未再次提交交易调用。`scripts/device-phase5-broker-fault-smoke.ps1` 完整通过，三份 suite 均 1/1、零失败、零跳过，broker 恢复排空 35.0 秒，报告位于 `artifacts/device-phase5-broker-fault-b5937852509c/report.md`，临时 broker/network 清理通过。消费者和回放共享校验入口另加 256 KiB 限制，5 项 handler 单测通过。任务 7 仍待低优先级竞争/反压、secure broker DLQ query ACL 和服务器 OceanBase 迁移验收；任务 8 仍待真实交易副作用联测。
- 2026-12-01 DLQ replay 指标切片：transaction 服务用固定 `result` 标签 (`REPLAYED`/`DUPLICATE`/`FAILED`) 暴露 `onecard_transaction_device_consumption_dlq_replays_total`，重复提交同一 Idempotency-Key 不重复累计。Service 单测覆盖三种结果且未把 messageId/actor 加入标签；Categraf 已有 transaction `/actuator/prometheus` 抓取，新增默认停用的 N9E failed-replay 规则和 service overview panel。N9E JSON 解析、5 项 replay service test 和 transaction 模块 `verify` 通过（89 项，8 项环境门控跳过）；GreptimeDB 入库、告警触发/恢复仍待服务器验收。
- 2026-12-01 设备消费补传优先级切片：消费 outbox 事件先通过 `(delivery_status,event_type,next_attempt_at,event_id)` 复合索引独立领取，再用剩余批量领取 ACCESS/VERIFICATION。两个类别分别运行在独立单线程调度器，开发默认预算分别为 100 条/100 ms 与 25 条/250 ms，Compose 提供独立环境变量覆盖。V14 仅新增索引，旧版本仍可运行；H2 mapper 测试确认旧于消费事件的背景积压不会挤掉消费事件，调度器/事件类别测试通过。`DeviceOutboxRelayTest`、`DeviceOperationalMetricsServiceTest`、`DeviceRegistryMigrationTest` 共 12 项测试全部通过。低优先级竞争下的真实 broker 反压和 OceanBase V14 执行仍待验证。
- 2026-12-01 优先 outbox 调度器 Broker 联测：隔离 RocketMQ 5.3.1 故障演练通过，两个调度器在真实 service test context 启动，broker stop/start 后 outbox 恢复为 PUBLISHED，恢复排空 19.1 秒；transaction 消费、有限重试、DLQ 回放和重复去重仍全部通过，三份 gated suite 均 0 skip，报告位于 `artifacts/device-phase5-broker-fault-430c9e6c7645/report.md`，容器/network 清理通过。设备模块完整 `verify` 通过，130 项测试、0 失败、0 错误，2 项外部环境门控测试跳过。低优先级突发反压、secure broker 的 DLQ 查询权限和 OceanBase V14 迁移仍待服务器验收。
- 任务 9 已完成观测首个切片：设备请求按低基数 route/status/method 暴露 HTTP 计数，outbox 发布失败和 MANUAL_REVIEW 暴露独立计数；Categraf 已抓取 device-service，夜莺新增设备 dashboard 和默认停用的认证失败/outbox 告警模板。指标入库、告警触发恢复和脱敏运维查询仍待测试服务器演练。
- 2026-12-01 任务 9 运行指标切片：设备协议入口新增 401/403 认证拒绝与全部 4xx 入站拒绝计数，标签仅包含归一化 route/status/method，未知 HTTP 方法归一为 OTHER；outbox 新增持久发布成功、重试、pending 数量、manual-review 数量、最老 pending 年龄和观测到的 backlog 排空耗时，数据库快照每 15 秒更新且仅在 Flyway/数据库启用时注册，采样失败保留上次值并增加故障计数。V13 添加 `(delivery_status, create_time)` 积压年龄查询索引；H2 空库/升级/重跑迁移和指标 SQL 测试通过，合成 backlog 30 秒后清空的恢复 Timer 记录 count=1 和 30s。common 指标 fail-closed allowlist 精确增加全部设备指标名，并测试未知指标仍被拒绝。设备模块完整 `verify` 127 项通过、1 项 secure-broker gated 测试因未配置独立 Secret 跳过；本地 embedded Tomcat 对 401 设备管理请求后，Prometheus 实际导出 HTTP、认证拒绝和入站拒绝指标。N9E dashboard/告警模板已同步，远端当前没有 Categraf/GreptimeDB/N9E 运行进程，数据库 gauge 抓取、指标入库、告警触发恢复和运维查询仍待部署演练，任务 9 不勾选。
- 2026-12-02 监控栈服务器验收：MySQL、Redis、GreptimeDB、Nightingale、Categraf 已在 `192.168.0.41` healthy/running，MySQL 首次初始化耗时约 8 分钟，Compose 将其健康检查启动宽限期设为 10 分钟；Nightingale 的 MySQL schema 首次建表/升级耗时约 28 分钟，增加基于 17000 监听端口的 healthcheck 和 30 分钟启动宽限期。MySQL、Redis、GreptimeDB、Nightingale 使用 `docker.1panel.live`，Categraf 使用 `docker.m.daocloud.io`，这些国内地址均已在服务器拉取运行；Nacos 也使用 1Panel 的 digest 镜像。RocketMQ、OceanBase 的已部署 digest 镜像在国内候选 registry 的 manifest 检查超时或缺少 tag，继续使用服务器现有缓存镜像，未触发重新拉取。由于本地 Windows 到远端 Docker 的 bind mount 源路径不兼容，经 `N9E_CONFIG_FILE`、`CATEGRAF_PROMETHEUS_CONFIG_FILE` 指向服务器 Linux 配置路径后启动成功。GreptimeDB PromQL 查询实际返回 9 个应用 `up=1`，`onecard_device_outbox_pending_events=0`，transaction DLQ replay counter 当前无样本（尚无回放事件）；transaction/device 端点由 Categraf 抓取并入库已验证。N9E UI/查询接口可访问，相关端口仅绑定服务器 loopback。数据源、dashboard、告警导入和合成触发/恢复结果见下方 2026-12-02 监控验收修订记录。
- 2026-12-02 监控验收修订：上一条监控记录中的“仍待验收”已由本次实测覆盖。已通过 N9E API 导入 GreptimeDB 数据源、2 个 OneCard dashboard 和 7 条默认停用告警规则，规则全部精确绑定数据源 ID 1；服务不可用规则使用合成 `up=0`/`up=1` 实测触发与恢复，当前事件已清零且合成时序已删除。实际通知路由、生产告警启用仍待单独验收。
- 2026-12-02 审计查询切片：新增受保护的 `GET /api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/audit-events`，要求 registry manage scope、allowlist caller 和匹配的 `tenant_id`；支持稳定降序分页（最大 100）、audit/trace/action/outcome/reference/time 过滤，租户与设备严格隔离，设备不存在返回 404。响应仅返回固定 allowlist 的关联字段，不序列化 `details`、证书指纹或 payload digest。`DeviceRegistryApiTest#auditEventsArePagedScopedFilteredAndOmitDetails` 通过，覆盖分页、过滤、时间边界、非法 page size、404 和错误租户 403；OpenAPI lint 与 apigen 4 项测试通过。远端审计接口部署、真实通知路由和生产级告警启用仍需单独验收。
- 2026-12-02 设备审计查询部署/回滚：本机 Maven `verify` 通过后使用本地 Docker 29.8.0 构建镜像并经 Docker SSH context 导入开发服务器，避免远端构建和外网拉取；构建过程使用缓存的固定 Temurin digest，Alpine 包索引配置为阿里云镜像。新镜像 `onecard-dev-onecard-device-service:phase5-audit-20261202` digest 为 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb`，部署后容器 healthy、位于私有网络且没有宿主端口。旧镜像 digest `sha256:25ad0d284dfa23d1ebe4bb52a9a704c9c740f22e753084c31d32a1db623cac05` 保存为 `rollback-audit-20261202`；已实际切回旧镜像并通过健康检查，再恢复新镜像并通过健康检查。远端 registry 管理 flag 仍关闭，因此生产样式审计 API 未对外开启；数据服务 DB flag 仍开启，无新迁移。
- 2026-12-02 阶段 12 开发负载基线：环境门控的四站点/150 独立测试证书场景发送 3,300 条消费事件，并加入 2,000 条已积压 10 分钟的 ACCESS/VERIFICATION 事件；采集事件时延、JVM 进程 CPU、堆内存、GC、线程峰值、Hikari 池活动和 outbox 年龄，通过正式 `DeviceOutboxRelay`/mapper 状态迁移及成功发布桩先排消费队列、再排背景队列。最近一次运行 13.991 秒完成，消费 3,300/3,300 接受，235.87 events/s；事件 p50/p95/p99 为 494/713/760ms，max 899ms；16 个逻辑 CPU 下进程 CPU 时间增量 34.47s，堆使用 63.4MB 至 154.4MB，GC 48 次/159ms，JVM 线程峰值 187，Hikari 最大池/活跃峰值 10；outbox 共 5,300 条、最老 600.072s。背景积压仍有 2,000 条时消费队列 1.443 秒排空，随后背景队列 308ms 排空，最终 pending 归零。运行于本机嵌入式 HTTPS + H2，测试后四站点数据和临时证书清理。真实 OceanBase 锁等待、RocketMQ backlog/真实 broker drain、同时竞争下优先级和宿主资源峰值仍未测，任务 12 保持未勾选。
- 2026-12-02 测试服务器 mTLS/模拟器端到端验收：在 `onecard-dev_onecard-private` 网络临时启动设备 sidecar，使用本机生成的单设备测试证书，OceanBase 现有 device schema V14，无迁移变更。经 SSH tunnel 直接转发到 sidecar bridge IP 执行终端模拟器后，设备激活成功，心跳/重复与陈旧序号处理、消费事件、影子报告和命令轮询均返回，DB 最终记录 ACTIVE、1 条 activation proof、3 条 heartbeat、1 条 inbox、1 条 outbox、1 条 audit，重复事件未增加 inbox/outbox。测试期间 `DEVICE_OUTBOX_ENABLED=false` 且下游消费者保持关闭。验收后删除全部 tenant 子表 fixture，device_registry/inbox/outbox/audit 查询均为 0；移除临时 sidecar、远端/本机测试证书与 SSH tunnel，原设备镜像及容器未变化并保持 healthy。首次尝试分别遇到转发到未发布 host port 和临时 sidecar Flyway 查询超时；改为 bridge IP 转发并关闭该 sidecar Flyway（schema 已在 V14）后完整模拟通过，未影响原服务。
- 任务 10 已交付 `terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs`，支持多终端证书、签名心跳/事件、三类事件、命令轮询确认、重复/陈旧序号、请求延迟、时钟偏移和签名失败；`scripts/device-phase5-simulator.mjs` 保留兼容启动入口。模拟器的签名失败模式已修正为篡改签名段有效字节，避免只改变 Base64URL 未使用位而签名仍有效。
- 2026-12-01 本地设备端到端模拟器验证：新增 gated `DeviceProtocolTlsHandshakeTest`，生成三台独立测试终端证书并连接实际 embedded mTLS listener，执行 proof activation、管理影子期望版本准备、心跳、消费/通行/核验事件、重复与陈旧序号、影子报告、命令 ACK、错误签名和 121 秒时钟偏移；校验每条成功事件仅有一条 outbox，认证失败不增加 outbox，H2 tenant 数据和临时证书均在测试结束清理。`scripts/device-phase5-simulator-smoke.ps1 -RepeatCount 2` 连续两轮各 2 项测试、0 失败、0 跳过，脱敏报告位于 `artifacts/device-phase5-simulator-b95775861ce0/report.json`；设备模块 `verify` 128 项通过、2 项环境门控测试跳过；两个模拟器入口 `node --check` 通过。任务 10 仍未勾选，低优先级流量竞争下的反压验证和硬件厂商 adapter contract test 仍缺证据。
- 任务 13 已补充 Compose feature flags、设备/交易服务 RocketMQ 配置、8090 listener 配置映射和 `docs/ops/phase5-device.md` 部署回滚 runbook；安全 RocketMQ Compose profile 通过静态配置检查，设备/交易构建部署及 Access 部署/回滚证据见下文。2026-12-01 提交 `f887e42` 的部署尝试因 `192.168.0.41:22` 连接超时未执行，远端容器未改变。安全 profile 尚未部署到测试服务器，外部 Secret、OceanBase schema/migration、broker 故障演练和应用消费者真实业务链路仍待测试服务器验收。
- 2026-11-30 测试服务器部署证据：通过 `ssh admin1@192.168.0.41` 使用 Compose 构建并部署设备、交易服务，当前镜像分别为 `sha256:25d0f4e251a8ebca94350d5ae72fe58b05fb4161e0b8a539e11b0ae3faf1c15e` 和 `sha256:f28f0711245533c42750e253d072ec74f4e85c64acfc836718c0e11b86a92c14`；两个容器健康、均无宿主端口发布并加入 `onecard-private`，RocketMQ NameServer/Broker 健康。远端 `DEVICE_DB_ENABLED`、`DEVICE_OUTBOX_ENABLED`、`DEVICE_PROTOCOL_LISTENER_ENABLED`、`DEVICE_PROTOCOL_RATE_LIMIT_ENABLED`、`TRANSACTION_DB_ENABLED`、`TRANSACTION_DEVICE_CONSUMER_ENABLED` 均为 `false`，因 OceanBase 尚无 `onecard_device`/`onecard_transaction` schema 和迁移账号，未执行真实迁移、TLS 握手或消息消费验收。
- 2026-11-30 回滚证据：使用 `rollback-c2368b1` 设备/交易镜像强制重建并确认健康，再恢复 `phase5-aa7c3c0` 当前镜像并确认健康；原有业务容器和数据卷保留。远端回滚演练通过，但不替代真实数据库、证书链和 broker 故障演练。
- 2026-11-30 新提交部署证据：`2264f91` 构建后的设备、交易镜像分别为 `sha256:21f501ea005386be0d06b90f2fbb6bea7c3398daded833667e64807532647ef8` 和 `sha256:58de7b2833354582e1be22dd883a2f8977c164e6ab1388414f8e987242c308dd`，两个容器健康且 actuator liveness/readiness 为 UP，镜像保留为 `phase5-2264f91`。
- 2026-11-30 新提交回滚证据：将 `rollback-aa7c3c0` 旧镜像强制重建并确认设备、交易服务健康，再恢复 `phase5-2264f91` 并确认健康；RocketMQ NameServer/Broker 在回滚前后均健康，现有业务容器和数据卷保留。
- 2026-11-30 Access 消费者切片验证：`.\mvnw.cmd --batch-mode --no-transfer-progress verify` 全量 19 个 Maven 模块成功，Access 服务 11 项测试通过；Docker Compose `config --quiet`、`git diff --check` 通过。消费者默认关闭，远端尚未执行 OceanBase 迁移或 RocketMQ 消费。
- 2026-11-30 Access 部署和回滚证据：提交 `1bfcb2f` 镜像 `sha256:3af546d8bcb0604b665932278a1752bcc215dd77c43d7628bdf9429de1fa3277` 已部署，容器健康、actuator health/readiness/liveness 为 UP、没有宿主端口并位于 `onecard-dev_onecard-private`；`ACCESS_DB_ENABLED` 和两个消费者 flag 均为 `false`。部署前容器的精确镜像 `sha256:81bbb64e4cd6316f2adc6a8dcaa8df06a1f449e2b7ba3816c3b8fc1ddfd37142` 已从远端清理，因此从直接父提交 `30cc4ed` 重建基线镜像 `sha256:8d34533f227eaf7afb1f7c56b9676282a33a9863468568d00ef8ccfa148c9447`，强制重建并确认健康后再恢复 `1bfcb2f` 镜像并确认健康；设备和交易服务镜像及状态未变化。回滚镜像保留为 `rollback-access-pre-1bfcb2f`。
- 2026-11-30 V8 统一序号设备服务部署/回滚证据：提交 `3427bcb` 镜像 `sha256:ad7392a25173898e0b84a46aa4c7d139d76f04a5401e51cbfcc15678bfc82c56` 已部署并恢复为当前镜像，actuator health/readiness/liveness 为 UP、无宿主端口且位于 `onecard-dev_onecard-private`；当时 `DEVICE_DB_ENABLED`、`DEVICE_OUTBOX_ENABLED`、`DEVICE_PROTOCOL_LISTENER_ENABLED`、`DEVICE_PROTOCOL_RATE_LIMIT_ENABLED` 均为 `false`，所以远端未运行 V8 OceanBase 迁移或启用协议入口。部署前镜像 `sha256:21f501ea005386be0d84b90f2fbb6bea7c3398daded833667e64807532647ef8` 已按实际运行容器 ID 保存为 `rollback-device`，强制回退重建后健康，再恢复 `3427bcb` 镜像并确认健康；Access、transaction 镜像及状态未变化。
- 2026-11-30 `62b556d` proof activation 部署/回滚证据：device 镜像 `sha256:1e32a077ad8a44a0b7948a07dadf2976cdf4a9b252392f9c688e23a9e23f45f7` 已部署，health、liveness、readiness 均 UP，无宿主端口且位于 `onecard-dev_onecard-private`。旧运行镜像 `sha256:ad7392a25173898e0b84a46aa4c7d139d76f04a5401e51cbfcc15678bfc82c56` 保存为 `rollback-62b556d`；实际强制回退并确认健康后恢复新镜像并再次确认健康。transaction `sha256:58de7b2833354582e1be22dd883a2f8977c164e6ab1388414f8e987242c308dd` 与 access `sha256:3af546d8bcb0604b665932278a1752bcc215dd77c43d7628bdf9429de1fa3277` 保持不变。远端 `DEVICE_DB_ENABLED`、`DEVICE_OUTBOX_ENABLED`、protocol listener、rate limit 和 connection monitor 均为 `false`，因此 V10 未在 OceanBase 执行，设备激活 API 未启用。
- 统一序号切片最终验证：设备模块 Maven `verify` 通过，73 项测试全部通过；OpenAPI lint 与基于 `454b2d6` 的兼容性 diff 通过，diff 为 0 major、0 minor、12 patch；apigen 4 项测试通过，`git diff --check` 通过。
- 最近验证：`.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am verify` 通过，60 项测试通过；`device-service.yaml` OpenAPI lint 通过，apigen 4 项测试通过，`git diff --check` 通过。设备服务集成库目前为 H2 MySQL 模式。
- 2026-11-30 最终验证：`.\mvnw.cmd --batch-mode --no-transfer-progress verify` 通过，19 个 Maven 模块成功；设备服务 68 项测试通过，交易服务现有测试通过，环境门禁跳过 32 项 Valkey、真实数据库、RocketMQ、Keycloak、故障注入和负载测试。apigen 4 项测试、5 份 OpenAPI lint、模拟器 `node --check` 和 `git diff --check` 均通过。
- 2026-12-01 测试服务器 OceanBase 迁移：通过受限 DML 运行账号和独立 schema 迁移账号建立 `onecard_account`、`onecard_risk`、`onecard_transaction`、`onecard_access`、`onecard_device`；实际 Flyway 版本分别为 account V4、risk V2、transaction V11、access V1、device V14，迁移成功，设备/访问/交易 inbox 与账户账本无测试数据。应用 DB flag 已开启，服务 health/readiness 均 UP；设备 outbox、协议入口、transaction consumer、Access consumers 与 DLQ replay 仍关闭。先前 OceanBase 拒绝 `LONGVARCHAR`，已把设备 V1/V2/V5/V6/V7 和 access V1 改为 `LONGTEXT`，增加迁移类型回归测试，并在空 schema 重放成功。
- 2026-12-01 测试服务器部署与回滚：本机使用服务器缓存的固定 JRE 基础镜像构建设备/访问/交易镜像，经 SSH 归档上传；Docker Hub 不可达时改为传统 builder 和缓存镜像。保存原设备/交易/Access 镜像 `rollback-device-phase5-20261201` / `rollback-transaction-phase5-20261201` / `rollback-access-phase5-20261201`；将三服务实际回退并确认 healthcheck healthy，再恢复 `phase5-20261201` 镜像并确认健康。所有 OceanBase 迁移均为增量迁移，回滚期间数据库保持原位；设备端口未映射宿主机，现有业务 RocketMQ 未重建。
- 2026-12-01 secure RocketMQ DLQ 查询实测：在开发服务器单独启动隔离 RocketMQ 5.3.1 broker，NameServer/broker 端口只绑定服务器 `127.0.0.1`，本机通过 SSH 隧道测试，未触碰业务 broker。临时 server/client CA 签发设备、交易和 `transaction-dlq-replay` 三个独立客户端证书与 ACL 身份；ACL 默认 DENY，设备只有合成 topic PUB，交易只有源 topic/group SUB，回放身份只有 `%DLQ%<group>` SUB。`DeviceConsumptionSecureDlqQueryIntegrationTest` 实际通过，验证源消息送入 DLQ、回放身份可按原 key 查询，并且不能查询源 topic 或向源 topic 发布；测试后 broker、network、远端 secret dir、本机 CA/私钥和 SSH tunnel 均清理。首次冷 broker 消息写盘超过测试 3 秒超时，测试发送预算调整为 15 秒。首次发现 reader 对 `QUERY_NOT_FOUND` / `TOPIC_NOT_EXIST` 报服务不可用，已增加空结果语义和两个回归用例；transaction 模块 `verify` 随后通过。
- 2026-12-01 transaction DLQ replay 使用独立 TLS 配置：secure overlay 挂载 `/run/onecard/rocketmq/tls-dlq-replay-client.properties`，从交易 Secret 目录读取 `dlq-replay-client.crt`/`.key`；测试覆盖 replay producer 实际选用独立 TLS 配置，secure broker 积分测试按创建后立即启动各身份客户端，确保其 SSLContext 捕获各自证书。
- 2026-12-01 secure broker reader 行为验证：隔离 broker 上测试首次证实原 topic publish ACL、TLS 与交易 consumer SUB 成功，当前 DLQ route 尚未创建时 broker 返回 `TOPIC_NOT_EXIST`；reader 修正为 `QUERY_NOT_FOUND`/`TOPIC_NOT_EXIST` 返回空结果后，gated `DeviceConsumptionSecureDlqQueryIntegrationTest` 通过 1/1，完整走过 DLQ 生成、独立回放身份查询及对原 topic 查询/发布的拒绝断言。模拟器测试只使用生成证书与合成消息，所有临时资源已清理。
- 2026-12-01 最终本地验证：`mvnw verify` 通过，19 个模块成功，汇总 435 项测试、0 失败、0 错误、37 项环境门控跳过；apigen 4 项测试、5 份 OpenAPI lint 和基于 `1c520f3` 的兼容性 diff、模拟器 Node 语法检查、business-messaging 与 secure-smoke Compose 配置、`git diff --check` 均通过。
- 2026-12-01 transaction reader 最终镜像部署/回滚：远端镜像 `sha256:3e4ac7d3cd5b522596a87f5b2b41fc78f2fdc76569c39361ee69283ed371957a` 已部署健康，旧镜像 `sha256:b8cbc856d640476c3c98aa14450c9f6f31a16c298dfa1df95f2e7cb177b2f6c8` 保存为 `rollback-reader-final-20261201`。旧镜像在 transaction V11 schema 上实际回退并达到 healthy，再恢复最终 reader 镜像并 healthy；OceanBase 迁移保持 V11，transaction consumer 和 DLQ replay flags 均关闭。
- 2026-12-02 退出评审更新：测试服务器隔离 audit-management sidecar 使用临时 RSA/JWKS 和租户绑定管理 JWT，在 OceanBase V14 上通过 API 登记合成终端并查询到 1 条 `DEVICE_REGISTRATION_CREATED` 审计记录，详情字段缺失；同 token 跨 tenant 查询返回 403。测试后 registry/certificate/audit 行计数均为 0，sidecar 与 JWKS 服务已移除。主设备服务 registry flag 仍关闭。阶段 5 仍未批准退出，待完成项改为真实 transaction/access 消费者及交易副作用链路、各类设备/transaction 告警分别触发恢复与通知路由、OceanBase/RocketMQ 条件下低优先级竞争和恢复 drain、重连风暴资源采样及逐笔访问副作用联测。阶段 3 的 96,000 笔容量出口、资源调优和生产容量报告继续作为独立延期门禁。
- 2026-12-02 测试服务器交易/账户 OceanBase 副作用联测：隔离 account/transaction sidecar 使用临时 OIDC/JWKS 和风险决策 stub，数据库 schema 保持 account V4、transaction V11。通过账户 API 创建合成账户/卡并充值 CNY 100.00，再经真实 `TransactionDebitService` API 扣款 10.00；transaction 状态达到 `COMPLETED`，账户可用/账面余额降至 90.00。相同 operationId 重提返回原交易及 journalId，余额仍为 90.00。风险 PASS 由测试 stub 提供，未启用 RocketMQ transaction consumer；该项证明真实账户账本和交易表幂等，不替代 device outbox 到 consumer 的端到端消息链路。测试后按 operation/account/card ID 删除 transaction、account operation、journal/line、outbox、audit、balance、ledger、binding、card 和 account 行，相关计数均为 0；测试 sidecar 停止，主服务未重启。
- 2026-12-02 任务 3 Flyway 恢复验收：新增 `DeviceRegistryMigrationTest#repairsFailedMigrationAndContinuesFromLastSuccessfulVersion`，H2 真实 Flyway 流程验证失败 V2 留下失败历史，执行 `repair` 清除失败标记，修正迁移重试成功并检查目标列。设备迁移测试 3 项通过。测试服务器设备 V14、transaction V11、Access V1 迁移均已验证；远端 audit API 登记和跨租户拒绝证据见上文。
- 2026-12-02 最终设备镜像与回滚：根 Maven `verify` 通过后，本机 Maven package 和 Docker Desktop 使用固定 Temurin digest 及阿里云 Alpine 镜像构建；新设备镜像 `sha256:c0f97591d42030daa10119da25b767d3b6ab9674e27d9646e53711ba9f76f4db` 经 SSH Docker context 上传部署，旧设备镜像 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb` 保存为 `rollback-phase5-final-20261202`。实际切回旧镜像 health UP，再恢复新镜像 health UP；设备/transaction/access 三服务最终均 healthy、无宿主端口，Flyway V14/V11/V1，consumer/protocol/outbox 开关保持关闭。transaction/access 镜像继续为 `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426` / `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99`。
- 2026-12-02 N9E 七条 OneCard 告警生命周期联测：临时将规则 PromQL 改为合成 `vector(1)` 并缩短评估周期，确认 7 条规则全部进入 `alert_cur_event`；再改为返回空向量的 `vector(0) > 0`，确认所有活动事件恢复。测试期间未绑定通知通道。测试后逐项恢复原 PromQL、阈值、30 秒评估周期和 disabled=1，并删除本轮生成的合成历史事件；最终活动 OneCard 告警 0、七条规则均 disabled、每条 `notify_channels` 为空。该验证覆盖规则引擎触发/恢复机制，不验证各规则原始 PromQL 对真实设备指标的触发或通知投递。
- 2026-12-02 本机打包构建并更新测试服务器 transaction/access 镜像：根 Maven `verify` 通过，19 个模块，设备服务 133 项测试中 3 项环境门控跳过；使用本机 Docker 缓存的固定 Temurin digest 构建，交易/访问 Alpine 包索引使用阿里云镜像，通过 Docker SSH context 上传，未在远端拉取基础镜像。transaction 新镜像 `sha256:b00ad5393542a0e4e8da9553704c81e1eff30331b1014aaeb97fccc60a9fe426`、access 新镜像 `sha256:89491bc549041956623f19751ca235b187bc7599a145b61532c4b569fa90cc99`；运行设备镜像保持 `sha256:b25c56c87ba858f8e4e59c8eecb2c6701e746cf3fd1ffb513aacc6cd2bcbeceb`。新旧 transaction/access 镜像分别保留为 `latest` 与 `rollback-transaction-stack-20261202` (`sha256:3e4ac7d3cd5b522596a87f5b2b41fc78f2fdc76569c39361ee69283ed371957a`)、`rollback-access-stack-20261202` (`sha256:4a48747268f558b9363fb6312d1d32466e073bd9ca0f6bc0aa81e8e1aacd7352`)；新版本部署后 health/readiness 均 UP、无宿主端口，设备/transaction/access Flyway 分别为 V14/V11/V1，数据库开启而协议、outbox、transaction/Access consumers、DLQ replay 均关闭。transaction 旧镜像实际回滚后 health UP；Access 旧镜像在 OceanBase V1 上的隔离启动验证完成迁移校验并在 282.7 秒后启动 Tomcat，liveness UP。本轮主服务 Access 回滚观察在 90 秒健康探测窗口内提前恢复新镜像，因此该次主容器回滚未等待旧镜像完整启动；已有 2026-12-01 三服务实际回滚记录仍保留。Compose Spring 健康检查新增 5 分钟启动宽限期以覆盖本次冷启动观察。

## 开发任务

- [x] 任务 0：阶段准入和前序遗留项登记。输出阶段 5 证据索引、阶段 3 延期门禁和当前骨架盘点。
- [x] 任务 1：冻结设备协议、身份、证书生命周期、网络入口和消息安全 ADR。
- [x] 任务 2：冻结 `onecard-device-api`、设备外部 DTO/VO、事件/命令/确认状态和 `device-service.yaml`。
- [x] 任务 3：实现设备登记、启停/吊销、证书指纹绑定、轮换和独立 schema/Flyway 迁移。
- [ ] 任务 4：实现 HTTPS/JSON 协议适配器、mTLS/签名/时效/nonce/序号/摘要校验和畸形报文拒绝。
- [ ] 任务 5：实现心跳、连接状态、重连和带版本条件的设备影子。
- [ ] 任务 6：实现命令创建、版本校验、投递、确认、超时、取消、重试和跨实例恢复。
- [ ] 任务 7：实现 outbox/inbox、RocketMQ 分业务 topic/消费者组、优先级、反压、重试、DLQ 和回放。
- [ ] 任务 8：接入消费、访问和核验事件，验证交易/访问边界、下游失败语义和幂等关联。
- [ ] 任务 9：实现审计、Prometheus 指标、Categraf/夜莺配置、积压/死信/认证告警和脱敏查询。七条规则的合成触发/恢复已验证；原始指标表达式与通知路由仍待真实指标验收。
- [ ] 任务 10：交付多设备证书模拟器、协议一致性套件和端到端设备冒烟。
- [ ] 任务 11：完成安全、故障、恢复、重复/乱序/延迟、重放和数据库/消息权限测试。
- [ ] 任务 12：完成设备连接、消息突发、重连风暴、下游积压和恢复排空开发基线，不替代阶段 3 容量验收。
- [ ] 任务 13：完成 Compose/部署、Secret、网络边界、OpenAPI、迁移、回滚和运维文档交付。
- [x] 任务 14：完成阶段 5 退出评审并记录未批准退出的条件，列明真实硬件、生产 CA、现场网络、阶段 3 容量和合规门禁。

## 检查点

### 检查点 A：协议、身份和契约

- [x] 任务 0 至 2 完成。
- [ ] 设备协议入口、设备身份、证书生命周期和厂商网关边界有 ADR 和入口矩阵。
- [ ] API 模块、外部 DTO/VO、错误/幂等/版本语义和 OpenAPI lint/diff 通过。
- [ ] 普通用户 Gateway 路由无法访问设备入口，管理和服务间身份边界有负向测试。

### 检查点 B：设备核心链路

- [ ] 任务 3 至 6 完成。
- [ ] 登记、认证、影子、命令和连接状态可通过模拟器端到端运行。
- [ ] 证书吊销、轮换、消息重放、序号回退、影子版本冲突和命令乱序测试通过。
- [ ] 设备服务不直接写账户、交易、风控或访问业务数据库。

### 检查点 C：可靠投递和业务隔离

- [ ] 任务 7 至 9 完成。
- [ ] 消费、访问、核验和命令队列独立，消费补传优先级和反压可观测。
- [ ] 重复、乱序、延迟、broker 中断、服务重启、下游不可用、重试耗尽和 DLQ 回放测试通过。
- [ ] 事件 ID、业务幂等键、投递状态、审计事件和告警可关联查询。

### 检查点 D：验证和交付

- [ ] 任务 10 至 13 完成。
- [ ] 设备模拟器、API 冒烟、集成/故障/安全/性能报告和清理步骤可重复。
- [ ] Compose、RocketMQ ACL/TLS、Secret、数据库迁移、监控和告警配置已落盘。
- [ ] 阶段 3 容量未通过、真实厂商协议/硬件未联测和生产启用限制均在报告中明确保留。

## 阶段 5 退出评审

- [ ] 设备身份不可伪造，吊销/轮换和认证拒绝可证明。
- [ ] 设备登记、影子、连接、命令和投递状态可追踪，状态转换无无法解释终态。
- [ ] 可靠投递至少一次语义、幂等、顺序/缺口、重试、死信、回放、限流和恢复通过。
- [ ] 消费、访问、核验和命令通道隔离，低优先级流量不能挤占消费补传。
- [ ] 审计事件不丢、不被无依据合并；日志/指标不含敏感数据和高基数设备标识。
- [ ] 设备服务不越权执行账户、交易、风控或门禁决定。
- [ ] 单测、契约、集成、故障、API 冒烟、性能基线、OpenAPI、迁移和全量 Maven 验证通过。
- [ ] 阶段 3 容量、真实硬件/厂商协议、生产 CA、现场网络和合规验收被记录为后续门禁，未被本阶段结论覆盖。

## 验证命令

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl apis/onecard-device-api,services/onecard-device-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am verify
.\mvnw.cmd --batch-mode --no-transfer-progress verify
npm test --prefix tools/apigen
npm run api:lint --prefix tools/apigen
$env:OPENAPI_BASE_SHA = '<阶段5基线提交>'
npm run api:diff --prefix tools/apigen
git diff --check
```

每次未运行的测试必须在任务证据中注明环境条件和影响。不得使用 `-DskipTests`、删除测试或放宽断言关闭任务。

## 阶段 3 延期门禁

- [ ] 阶段 3 真实 96,000 笔容量出口通过。
- [ ] 阶段 3 OceanBase 资源调优和生产容量报告通过。
- [ ] 阶段 3 风险业务、正式 IdP、终端可信时间/序号协议和生产消息安全门禁通过。

上述条目不阻断本阶段的协议、契约、模拟器和设备可靠投递开发，但在阶段 5 退出及生产启用时必须重新检查，不能从本清单删除或标记为已完成。

