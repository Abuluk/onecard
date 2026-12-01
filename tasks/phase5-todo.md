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
- 2026-12-01 交易消费重试与 DLQ 切片：设备消费 consumer 由无限重投改为默认 16 次有限重投，配置允许环境覆写 1-100 次；消费 worker 限为 8 个线程，每队列本地 pull cache 限为 64 条。单测覆盖重试数、并发/拉取上限、独立 topic 和非法重试配置拒绝。真实 RocketMQ 5.3.1 集成测试注入畸形合成消费消息，确认有限重试后进入 `%DLQ%<consumer-group>`，消息 key/body 保持原值；`scripts/device-phase5-broker-fault-smoke.ps1` 同次仍验证 broker stop/start、outbox 恢复、Access/Verification topic 隔离和 transaction 下游失败恢复/重复幂等，三份 Surefire suite 无 skip，报告位于 `artifacts/device-phase5-broker-fault-380700f5aced/report.md`，broker 重启后 23.3 秒恢复投递，临时容器/网络清理通过。设备优先级竞争、端到端反压和 DLQ 审核回放仍待验证，任务 7/8 不勾选。
- 任务 9 已完成观测首个切片：设备请求按低基数 route/status/method 暴露 HTTP 计数，outbox 发布失败和 MANUAL_REVIEW 暴露独立计数；Categraf 已抓取 device-service，夜莺新增设备 dashboard 和默认停用的认证失败/outbox 告警模板。指标入库、告警触发恢复和脱敏运维查询仍待测试服务器演练。
- 2026-12-01 任务 9 运行指标切片：设备协议入口新增 401/403 认证拒绝与全部 4xx 入站拒绝计数，标签仅包含归一化 route/status/method，未知 HTTP 方法归一为 OTHER；outbox 新增持久发布成功、重试、pending 数量、manual-review 数量、最老 pending 年龄和观测到的 backlog 排空耗时，数据库快照每 15 秒更新且仅在 Flyway/数据库启用时注册，采样失败保留上次值并增加故障计数。V13 添加 `(delivery_status, create_time)` 积压年龄查询索引；H2 空库/升级/重跑迁移和指标 SQL 测试通过，合成 backlog 30 秒后清空的恢复 Timer 记录 count=1 和 30s。common 指标 fail-closed allowlist 精确增加全部设备指标名，并测试未知指标仍被拒绝。设备模块完整 `verify` 127 项通过、1 项 secure-broker gated 测试因未配置独立 Secret 跳过；本地 embedded Tomcat 对 401 设备管理请求后，Prometheus 实际导出 HTTP、认证拒绝和入站拒绝指标。N9E dashboard/告警模板已同步，远端当前没有 Categraf/GreptimeDB/N9E 运行进程，数据库 gauge 抓取、指标入库、告警触发恢复和运维查询仍待部署演练，任务 9 不勾选。
- 任务 10 已交付 `terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs`，支持多终端证书、签名心跳/事件、三类事件、命令轮询确认、重复/陈旧序号、请求延迟、时钟偏移和签名失败；`scripts/device-phase5-simulator.mjs` 保留兼容启动入口。模拟器的签名失败模式已修正为篡改签名段有效字节，避免只改变 Base64URL 未使用位而签名仍有效。
- 2026-12-01 本地设备端到端模拟器验证：新增 gated `DeviceProtocolTlsHandshakeTest`，生成三台独立测试终端证书并连接实际 embedded mTLS listener，执行 proof activation、管理影子期望版本准备、心跳、消费/通行/核验事件、重复与陈旧序号、影子报告、命令 ACK、错误签名和 121 秒时钟偏移；校验每条成功事件仅有一条 outbox，认证失败不增加 outbox，H2 tenant 数据和临时证书均在测试结束清理。`scripts/device-phase5-simulator-smoke.ps1 -RepeatCount 2` 连续两轮各 2 项测试、0 失败、0 跳过，脱敏报告位于 `artifacts/device-phase5-simulator-b95775861ce0/report.json`；设备模块 `verify` 128 项通过、2 项环境门控测试跳过；两个模拟器入口 `node --check` 通过。任务 10 仍未勾选，低优先级流量竞争下的反压验证、硬件厂商 adapter contract test 和测试服务器证书/数据库验收仍缺证据。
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
- 尚未完成设备端真实 mTLS listener/证书链、命令主动投递租约和失败恢复、访问/核验消费者真实 broker 联测、真实 broker ACL/TLS 与 DLQ 回放、监控告警触发恢复、模拟器真实端到端、故障与压力基线；因此任务 3 至 14 仍按各自完整验收标准保持未勾选。

## 开发任务

- [x] 任务 0：阶段准入和前序遗留项登记。输出阶段 5 证据索引、阶段 3 延期门禁和当前骨架盘点。
- [x] 任务 1：冻结设备协议、身份、证书生命周期、网络入口和消息安全 ADR。
- [x] 任务 2：冻结 `onecard-device-api`、设备外部 DTO/VO、事件/命令/确认状态和 `device-service.yaml`。
- [ ] 任务 3：实现设备登记、启停/吊销、证书指纹绑定、轮换和独立 schema/Flyway 迁移。
- [ ] 任务 4：实现 HTTPS/JSON 协议适配器、mTLS/签名/时效/nonce/序号/摘要校验和畸形报文拒绝。
- [ ] 任务 5：实现心跳、连接状态、重连和带版本条件的设备影子。
- [ ] 任务 6：实现命令创建、版本校验、投递、确认、超时、取消、重试和跨实例恢复。
- [ ] 任务 7：实现 outbox/inbox、RocketMQ 分业务 topic/消费者组、优先级、反压、重试、DLQ 和回放。
- [ ] 任务 8：接入消费、访问和核验事件，验证交易/访问边界、下游失败语义和幂等关联。
- [ ] 任务 9：实现审计、Prometheus 指标、Categraf/夜莺配置、积压/死信/认证告警和脱敏查询。
- [ ] 任务 10：交付多设备证书模拟器、协议一致性套件和端到端设备冒烟。
- [ ] 任务 11：完成安全、故障、恢复、重复/乱序/延迟、重放和数据库/消息权限测试。
- [ ] 任务 12：完成设备连接、消息突发、重连风暴、下游积压和恢复排空开发基线，不替代阶段 3 容量验收。
- [ ] 任务 13：完成 Compose/部署、Secret、网络边界、OpenAPI、迁移、回滚和运维文档交付。
- [ ] 任务 14：完成阶段 5 退出评审，列明真实硬件、生产 CA、现场网络、阶段 3 容量和合规门禁。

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

