# 阶段 6 任务清单

**状态**：开发电脑消费终端模拟器与 mTLS/JWS HTTPS adapter 已通过 38 项 Node 行为测试；跨进程设备 HTTPS 超时切换、真实 RocketMQ broker 消息持久化与消费监听器、交易状态机及账户账本的单笔联合验收通过。独立 broker 停机恢复、消费重试与 DLQ 回放套件 5 项通过；OceanBase 账户/交易迁移、账本集成、设备服务 V1–V16 迁移、schema 隔离和数据库重启验证通过。开发机设备 HTTPS/H2 150 终端基线及交易/账户 H2/RocketMQ 持续与突发容量基线通过。阶段 3 已按 1 TPS/600 笔开发机稳定档结项；高并发生产容量未通过或未验证。离线额度和生产入口保持关闭。

本清单与 [实施计划](phase6-plan.md) 一一对应。只有代码、文档、测试和对应证据均完成后才能勾选。NEED_REVIEW、未知结果、DLQ 和本地待传流水不得通过删除记录来满足“队列清空”。

## 当前基线

- [x] 仓库状态、阶段 3 最新出口、阶段 4/5 依赖、交易扣款状态机、设备消费事件消费者、离线复核服务、OpenAPI 和终端目录已检查。
- [x] 确认消费事件的 ONLINE 默认路径、OFFLINE 复核路径和已有在线 operationId 优先收敛行为。
- [x] 已创建 ADR-0016，记录超时截止时间和补传批大小均可配置、当前未决交易使用原身份转入本地队列、服务端额度策略及冻结名单 0–4 模式。
- [x] 用户确认阶段 6 当前在开发电脑运行模拟器即可，无需先选 POS 型号或实际装机；开发兼容目标为 Android 商用移动 POS，商米 V3 MIX 为可替换参考型号。
- [x] 任务 1：确认终端兼容契约与测试目标。当前开发目标为 Android 商用移动 POS，使用 Node.js 本机模拟器，不要求真实装机；Node v24.21.0 下已运行模拟器和合成策略测试。
- [x] 任务 2：冻结在线请求、离线事件与状态查询契约。设备 `POST /debits`、设备签名 `GET /transactions/{messageId}/status` 与交易服务 `POST /device-consumptions`、`GET /debits/{operationId}` 已加入契约，消费摘要排除 `mode`、`reservationId`、`tokenVersion`；OpenAPI、调用方编译和 TLS/JWS 状态查询通过。
- [x] 任务 3：打通超时交易与离线预留的服务端收敛。（在线状态查询现优先返回离线预留结清状态；Node mTLS/JWS 超时请求经真实设备 HTTPS 服务和 outbox 进入 RocketMQ，由交易消费监听器推进真实交易状态机并通过账户账务幂等释放原在线预留。联合验收核对 operationId 唯一性、单本地账本 journal、book/available/reserved balance 和账本平衡；相同摘要的 ONLINE→OFFLINE inbox 租约、补偿映射和已提交/处理中/未落库相关状态测试通过。）
- [x] 任务 4：建立终端持久化账本与离线额度执行。（本机模拟器已覆盖 WAL、额度池、单笔上限和冻结模式 0–4；设备服务提供管理员策略绑定及终端策略下载，绑定账户服务预留身份并动态读取可用余额。OceanBase 账户账本及设备服务 V16 离线策略迁移通过。生产启用审批仍未完成。）
- [x] 任务 5：实现超时熔断与端侧逐笔重试。（Node HTTPS adapter 已实现策略下载、mTLS/JWS 在线扣款、离线事件和状态查询。跨进程联测验证在线请求超时后原 messageId、localSeqNo、摘要和预留身份通过真实设备服务转离线 outbox。）
- [x] 任务 6：接入设备服务、outbox 与 RocketMQ 补传结果。（RocketMQ 5.3.1 停机/恢复实测通过，设备 outbox 失败后恢复投递；transaction consumer 重试/去重、DLQ 回放及 access inbox 测试均通过。真实 broker 中同一 outbox 消息已由正式交易消费监听器处理并核对账户账本。）
- [x] 任务 7：实现恢复屏障、积压清空与在线回切。（模拟器已验证批间屏障、状态轮询和补偿状态。集成回归发现并修复终端早于服务端离线预留对账完成切回 ONLINE 的竞态；设备状态查询在离线消息只写入 device inbox 时继续返回 PROCESSING，交易消费及预留对账完成后才解除屏障。在线拒绝且预留释放完成时映射为 COMPENSATED。）
- [x] 任务 8：交付消费终端模拟器与端到端故障套件。（本机模拟器、Node adapter 到实际设备 HTTPS 服务的 mTLS/JWS 超时降级、设备 outbox 到隔离 RocketMQ 5.3.1、交易服务正式消费监听器、真实账户领域服务代码和终端 WAL 的单笔联合端到端逐笔对账通过；独立 broker 故障/重试/DLQ 套件通过。集成验证使用 H2、确定性风险替身和设备到交易/预留读取桥接替身，不等同于多进程 OAuth/OceanBase 部署验收。）
- [x] 任务 9：容量、运行指标与模拟器验收。（开发机终端状态机负载、设备 HTTPS/H2 多终端负载及真实 RocketMQ→交易消费监听器→账户账本持续/突发负载均已测量。6000 笔突发期间观察最大积压和结清时间，最终逐笔核对 9000 笔扣款 journal、预留余额与账本平衡。仅为开发机 H2/单机 RocketMQ 容量基线，不代表生产 SLO 或 OceanBase/多实例容量。）

## 检查点

- [x] 检查点 A：契约与账务边界通过。已核对稳定交易身份、路径身份写入 broker 消息、在线/离线预留对账、账本守恒和 OpenAPI。
- [x] 检查点 B：端侧降级与恢复通过。Node 本地 WAL、额度/冻结策略、批次屏障和恢复逻辑测试通过，跨进程 mTLS/JWS 超时切换与状态查询通过。
- [x] 检查点 C：阶段退出证据完整。开发机终端、设备 HTTPS/H2、交易服务/RocketMQ/账户 H2 持续与突发负载、恢复积压曲线、逐笔账务核对及单笔故障联合验收均有记录。真实 POS 装机和生产容量未纳入本阶段门槛。

## 本轮证据

- [x] `node --check` 通过 `phase6-consumption-simulator.mjs`、`phase6-device-http-transport.mjs`、`phase6-consumption-demo.mjs` 和 `phase6-consumption-load.mjs`。
- [x] `node --test terminals/onecard-terminal-common/test/*.test.mjs` 通过，38 passed，0 failed。
- [x] 本机性能测量环境记录：Windows 11 专业版 build 22631，AMD Ryzen 7 5800H（8 核/16 线程），15.9 GiB 可见内存；Maven 构建日志显示 Java 25.0.4.1，Node v24.21.0，Docker Engine 29.8.0；RocketMQ broker 镜像为 Apache RocketMQ 5.3.1。
- [x] 覆盖超时降级、同 `operationId`/`messageId`/摘要重试、连续离线受理、额度池与单笔上限、冻结模式 0–4、WAL 重启和尾部修复、批次串行上传、UNKNOWN/处理中阻塞、恢复轮询、服务端预留元数据和演示账本临时目录约束。
- [x] `DeviceConsumptionEventHandlerTest` 通过，10 tests，验证设备消费摘要、在线优先收敛、离线复核持久化和字段顺序兼容；`TransactionDebitQueryServiceTest` 通过 4 tests，覆盖在线拒绝的预留释放状态优先于原在线拒绝结果。
- [x] `.\mvnw.cmd --batch-mode --no-transfer-progress test` 通过，全仓库 487 tests，0 failures，0 errors，45 项环境门控跳过；Phase 6 broker/H2 和 Node→设备 HTTPS 单笔联合验收另按专用脚本启用并通过，OceanBase 专项也单独启用并通过。
- [x] `npm test --prefix tools/apigen` 通过 4 tests，`npm run api:lint --prefix tools/apigen` 通过全部 5 个 OpenAPI 文档。
- [x] 开发机终端状态机负载脚本通过，4 个模拟终端、每终端 20 笔、配置超时 5 ms、批大小 5，在线尝试 4 次，离线受理 80 笔，清空耗时 446.826 ms，清空后积压 0，扣款请求 p50/p95/p99/max 为 19.141/32.809/43.440/43.440 ms。该结果只代表开发机本地状态机和合成传输。
- [x] 设备服务 HTTPS + H2 数据库基线通过，150 个终端证书并发提交 3,300 笔，13.623 秒完成，242.23 条/秒，事件 p50/p95/p99/max 为 473.076/748.590/816.921/895.234 ms，心跳 p50/p95/p99/max 为 892.605/916.080/919.242/920.588 ms，JVM 峰值线程 185，Hikari 最大连接数/峰值活动连接数 10/10；注入 2,000 条后台积压，优先清空消费事件后再清理后台批次，最终积压 0。该测量不包含交易/账户后端和真实 broker 消费吞吐。
- [x] 交易消费/账户账本持续与突发负载通过 `scripts/phase6-e2e-local.ps1` 执行，真实 RocketMQ 5.3.1、正式 outbox relay、正式 transaction consumption listener 和隔离 H2 服务库，单进程 8 个消费 worker。持续阶段 60.04 秒提交 3,000 笔，49.97 笔/秒，采样时 outbox/inbox 未完成均为 29 笔；突发阶段再提交 6,000 笔，outbox 到达约 660.87 笔/秒，其中 3,000 笔已发布到 broker，突发段结束时最大未完成积压 3,031 笔，其中 3,029 笔仍在设备 outbox 等待发布。最后一笔注入后 72.462 秒清空，9,000 笔全部处理，最终 outbox/inbox 待处理均为 0，book/available 余额均为 1,000.00 元，reserved 为 0.00 元；Hikari 峰值活动连接数 device/transaction/account=1/2/4，JVM 峰值线程 119，消费 handler p50/p95/p99/max 为 1.032/2.108/4.618/20.425 ms，失败投递 0，账本差异和不平衡 journal 均为 0。测试使用确定性风险替身并通过同一账户累计 9,000 笔，不代表独立服务 OAuth/Feign、生产风险服务、OceanBase 或生产容量。
- [x] `scripts/phase6-e2e-local.ps1` 通过真实本机 RocketMQ 5.3.1、设备 TLS HTTPS 应用、交易服务消费监听器和 H2 账户/交易隔离账本的 Node 单笔联测与 9,000 笔持续/突发容量联测，2 tests，0 failures/errors/skipped。脚本只清理本轮隔离 broker 容器、网络和临时 broker 配置。
- [x] 独立 broker fault smoke 通过：设备 outbox 在 RocketMQ 停止时保留 PENDING 和失败尝试，broker 恢复 1.5 秒后原 messageId/payload 投递成功；outbox 2 tests、access inbox 1 test、transaction consumer/DLQ 2 tests 均 0 failures、0 skipped。
- [x] `scripts/oceanbase-account-smoke.ps1 -CiProfile -RestartVerification -DeviceSchemaSmoke` 通过，OceanBase CE 4.4.2 上账户业务迁移、账本集成、交易迁移、跨 schema 隔离、设备服务 V1–V16（含离线策略表）和数据库重启后账本验证通过；隔离容器已删除。
- [x] 在 `phase6.device.http.e2e.enabled=true` 下运行 `DeviceProtocolTlsHandshakeTest`，Node HTTPS adapter 使用测试证书/mTLS/JWS 调用实际设备服务；设备服务延迟在线响应超过端侧截止时间后，同一交易转 OFFLINE 写入 outbox，并从状态查询收敛回 ONLINE。定向测试 6 项，0 failures，3 项既有环境门控测试跳过。
- [x] 单笔联合端到端验收：Node 终端使用 100 ms 可配置响应截止时间连接真实设备 mTLS/JWS HTTPS 服务；在线同步响应延迟 450 ms，终端以原 messageId/localSeqNo/digest/reservationId 转离线并写 WAL/outbox。设备 outbox 经本机 RocketMQ 5.3.1 持久化后由交易正式消费监听器处理，在线交易保持唯一 journal 并幂等结清 1.00 元预留。起始 book=10.00、reserved=8.00、available=2.00，结束 book=9.00、reserved=7.00、available=2.00，reservation remaining=7.00；账户余额与 available/reserved 子账、所有 journal 平衡，交易状态 COMPLETED，WAL 恢复 ONLINE。
- [x] 阶段 6 开发验收的容量证据已分别覆盖终端状态机、设备 HTTPS/H2 入口以及真实 broker 至交易消费和账户账本。持续/突发阶段的积压、消费延迟、线程/连接池、最终流水和账本核对均已记录。分项容量结果只适用于开发电脑、本机 H2 和单机 broker，不替代阶段 3 的 1 TPS/600 笔稳定档，也不批准生产 SLO、生产离线额度或高并发生产上线。

## 证据记录

每项完成后记录测试命令、通过/失败/跳过数、配置的响应截止时间和批大小 N、额度/冻结名单版本、隔离数据清理情况、逐批交易与账户对账结果、运行环境及未关闭门禁。真实 POS 装机不属于当前开发电脑测试前置条件。生产设备兼容性未验证时记录具体设备、SDK、卡介质或网络差异。
