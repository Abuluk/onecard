# 阶段 9 任务清单

**状态**  事件消费、模板、偏好、fake provider profile、重试、人工重放、结果查询、生产方 outbox、运行时指标与 Knife4j 聚合已落地；真实 RocketMQ/OceanBase、支付宝沙箱、交易/支付/通知链路、provider 限流告警、OceanBase 过期租约接管、持久任务重启接管和 RocketMQ DLQ 恢复已有运行证据；真实供应商配额及最终容量评审仍未完成。
**日期**  2026-12-14
**实施计划**  [phase9-plan.md](phase9-plan.md)

本清单只跟踪阶段 9 通知服务。每项只有在代码、契约、测试和证据完整后才能勾选。阶段 8 沙箱非空账单缺口按用户决定不作为阶段 9 阻断，但不得在本清单或阶段 8 记录中写成已完成。

## 阶段 9 启动时基线

- [x] 已检查 `docs/项目说明.md`、阶段规划、阶段 0 责任矩阵、阶段 1/8 清单、架构图和当前 Git 工作区。
- [x] 阶段 1 开发基线已完成，阶段 8 支付开发证据可供支付通知事件设计复用。
- [x] 已确认通知服务从骨架开始，通知事件 DTO、基础查询 Feign 契约和首段消费业务实现已分别落地。
- [x] 已确认并冻结通知 broker/outbox 契约，topic 为 `onecard-notification-events`，通知消费组为 `onecard-notification-service`。
- [x] 已落地通知事件 DTO、事件类型、渠道和投递状态枚举、结果查询 Feign 契约、超时配置与降级结果。
- [x] 已运行通知模块及依赖定向 Maven 测试，构建成功。该结果只覆盖当前已实现切片，不能作为阶段 9 功能通过证据。
- [x] 当前工作区在计划编写前干净，未发现用户已有未提交改动。

**验证记录（2026-12-15）**  `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 全仓 20 个模块通过，189 个测试套件共 770 项，失败 0、错误 0、跳过 47。通知服务 23 项、交易服务 119 项（10 项环境跳过）、支付服务 66 项测试全部通过，Gateway Knife4j 测试 42 项通过、5 项环境跳过。跳过项属于仓库现有环境门控集成测试，包含 RocketMQ broker、OceanBase、Keycloak、Valkey、S3 和 phase6 外部链路；因此这些环境的联调仍待执行。

**阶段推进记录（2026-12-15）**  通知服务新增 V2 投递字段与索引、模板草稿/发布/停用和安全变量渲染、租户偏好与退订、fake provider、独立发送线程池、退避/限流/失败/死信/人工重放、结果查询 Controller、JWT scope/allowlisted client 鉴权和 Springdoc 运行时定义。交易与支付服务新增各自本地通知 outbox、稳定事件 key、RocketMQ relay 和通知服务依赖配置。Gateway Knife4j 已增加通知服务分组。通知模块 23 项测试通过，交易模块 119 项测试（10 项环境跳过）通过，支付模块 66 项测试通过。

## 任务 0  阶段准入和基线盘点

- [x] 核对阶段 1 开发基线、阶段 8 支付状态、通知服务骨架、Gateway 占位路由、RocketMQ、Nacos、数据库和监控配置。
- [x] 记录阶段 8 沙箱账单不可导出的用户例外，不把它写成阶段 9 依赖。
- [x] 记录当前通知模块定向测试结果、首段业务测试和迁移验证的覆盖范围。

**验证**  代码与文档盘点、`git status --short`、通知模块 Maven 定向测试。
**依赖**  无。 **预计规模**  小。

## 任务 1  冻结通知事件契约和架构决策

- [x] 冻结通用事件信封、三类事件、字段白名单、敏感级别和 `schemaVersion` 规则。
- [x] 冻结 `eventId`、`payloadDigest`、`aggregateVersion`、租户边界和冲突处理规则。
- [x] 冻结 RocketMQ topic、producer group、consumer group、消息 key、确认时机和死信语义。
- [x] 冻结交易服务、支付适配服务和通知服务各自的 outbox/inbox 责任，不跨服务共享数据库。
- [x] 新增 ADR-0019，记录异步通知与资金事务隔离、至少一次投递和状态独立保存的决策。

**验证**  事件 DTO 契约测试和 Feign 降级测试。inbox 幂等、冲突、旧版本和乱序状态测试在任务 4 实现后执行。
**依赖**  任务 0。 **预计规模**  中。

**完成记录**  ADR-0019、通知事件 DTO、事件枚举和基础通知查询契约已提交。RocketMQ topic 和消费组已冻结。

## 检查点 A  事件和边界

- [x] 事件契约、版本兼容、排序、幂等、重放和敏感字段规则已评审并落盘。
- [x] ADR-0019 已完成，通知事件生产和消费责任清晰。
- [x] 初始 API 模块和依赖方向通过检查。偏好、模板、人工操作和发送接口仍属于后续任务。

## 任务 2  通知 API 契约和运行时文档

- [x] 在 `apis/onecard-notification-api` 增加事件 DTO、通知结果 VO 和必要的 Feign 接口。按单条 UUID 路径查询，不另造查询 DTO。
- [x] 增加 fallbackFactory，配置调用超时、统一失败结构和调用方可重试语义。
- [x] 实现 Controller 后，配置 Springdoc 运行时定义并接入 Knife4j 通知服务分组。
- [x] 为查询、偏好、模板和重放接口补齐鉴权、幂等键、错误码和状态枚举。
- [x] 同步 Gateway `/api/notifications/**` 路由矩阵、通知服务文档路由、角色、scope 和启用条件。

**验证**  API 契约单测、Feign/WireMock 降级测试和 Knife4j 开发环境接口展示测试。
**依赖**  任务 1。 **预计规模**  中。

## 任务 3  通知数据库和迁移

- [x] 在 `services/onecard-notification-service/src/main/resources/db/migration/` 增加事件 inbox、模板、偏好、投递、供应商尝试、死信和人工重放迁移。
- [x] 为每张表设置主键、`create_time`、`update_time`、唯一键、状态索引和租户边界索引。
- [x] 在 Docker Compose 部署配置中登记 notification service 独立 schema、运行账号、迁移账号和 Flyway fail-closed 行为。
- [x] 明确并运行验证应用账号不得访问账户、交易、支付或风险 schema。
- [x] 为状态更新、租约、重试时间和人工操作保留可审计字段。
- [x] 开发 OceanBase 中 notification schema 独立迁移成功，Flyway V1/V2 均成功；应用账号仅有 notification schema 的 CRUD 权限，读取 transaction schema 被拒绝。

**验证**  H2 迁移测试、空库安装、重复迁移、checksum 篡改拒绝、应用账号权限拒绝、失败迁移恢复。
**依赖**  任务 1、2。 **预计规模**  大。

**当前完成记录**  V1/V2 迁移已覆盖九张通知表及投递处理字段，H2 空库迁移、重复迁移和事件身份唯一约束测试通过。目标 OceanBase schema/账号和权限隔离仍待部署配置与环境验证。

## 检查点 B  存储和 API 基础

- [x] H2 测试覆盖空库迁移和 V1 到 V2 升级；开发 OceanBase 中 V1/V2 均成功执行。
- [x] 表唯一约束和租户隔离测试通过。
- [x] 查询和写入接口只使用 DTO/VO，未暴露实体或跨服务数据库表。

## 任务 4  事件消费、inbox 去重和任务登记

- [x] 实现 RocketMQ consumer、ACL/mTLS 配置和独立消费组。
- [x] 验证事件信封、租户、版本、字段白名单和正文摘要。
- [x] 以 `eventId` 和摘要建立 inbox 幂等，重复事件返回原处理结果。
- [x] 同一身份不同摘要、租户、聚合或事件类型进入冲突状态，不覆盖原事件。
- [x] inbox 与投递任务在同一事务落库，consumer 在事务方法成功返回后确认消息。
- [x] 消费租约过期后可安全恢复，支持服务重启和失败节点接管。H2 与 OceanBase 实例均已验证过期 `SENDING` 任务重试至 `SENT`。
- [x] 未知版本、非法字段和无效 JSON 写入可查询人工审查隔离记录，不保存原始正文。
- [x] 临时消费失败在有限重试后可从 RocketMQ 死信队列查询和恢复。见 opt-in 集成测试 `NotificationBrokerDlqIntegrationTest`。

**验证**  RocketMQ 测试、重复/乱序/冲突/未知版本、服务重启、租约恢复和积压恢复测试。
**依赖**  任务 1、3。 **预计规模**  大。

**阶段进度（2026-12-14）**  已实现受 Flyway 与消费开关共同控制的 RocketMQ consumer、ACL/mTLS 配置、有限重试、消息 key 与 `eventId` 比对、payloadDigest 校验、事件字段白名单、inbox 幂等和冲突标记。JSON 无效、消息 key 不符及契约校验失败会写入隔离表，只保存 RocketMQ 消息 ID、正文摘要和原因码，写入成功后确认消息。租户与聚合版本检查点在同一事务内加锁，迟到版本不生成通知任务，新版本会抑制仍待发送的旧任务，同版本冲突进入人工审查。通知模块及依赖测试通过，共 16 项服务测试，其中 H2 并发测试验证版本检查点。真实 RocketMQ、OceanBase 权限、租约恢复、服务重启恢复和供应商调用前版本复核尚未验证，本任务保持未完成。

## 任务 5  模板版本和安全渲染

- [x] 实现模板草稿、发布、停用、版本锁定和按渠道/语言选择。
- [x] 只允许模板声明的变量，未知变量、缺失变量、停用模板和非法版本拒绝发送。
- [x] 模板渲染使用最小展示字段，禁止读取任意事件字段或原始渠道报文。
- [x] 日志和指标不记录手机号、设备 token、完整卡号、支付凭据、完整消息正文或敏感模板变量。
- [x] 模板发布和停用记录操作者、版本、原因和审计引用。

**验证**  模板缺失、变量缺失、错误版本、非法表达式、敏感字段、发布/停用并发和重复操作测试。
**依赖**  任务 2、3、4。 **预计规模**  中。

## 任务 6  用户偏好和退订

- [x] 实现按租户、用户引用、通知类型和渠道的偏好查询与更新。
- [x] 实现短信、Push、模板消息的退订和恢复订阅，重复写入保持幂等。
- [x] 发送前重新读取有效偏好，退订成功后不再发送新的任务。
- [x] 偏好更新时间与事件版本由发送前再次读取规则约束，过期聚合任务先抑制。
- [x] 用户查询和管理员操作执行 scope、tenant 和 caller 校验。

**验证**  退订、恢复、重复请求、并发更新、租户越权、旧偏好缓存和乱序事件测试。
**依赖**  任务 2、3、5。 **预计规模**  中。

## 检查点 C  任务生成和内容安全

- [x] 交易与支付真实 outbox 事件经 RocketMQ、通知 inbox 和 fake provider 到达 SENT；事件去重、模板、字段白名单、偏好及退订逻辑有定向测试覆盖。
- [x] 模板版本、字段白名单、用户偏好和退订行为通过单元及迁移测试。
- [x] 已完成交易保持 COMPLETED，重复 operationId 返回同一 journal；通知结果只写入通知 schema。

## 任务 7  供应商适配、限流和发送结果

- [x] 定义 provider-neutral adapter、请求上下文、结果分类和安全摘要。
- [x] 实现 fake provider 和临时失败、限流、永久失败、不可用、成功及未知结果故障注入。
- [x] 为短信、Push、模板消息保留独立渠道配置和 provider profile，未登记的真实 profile 默认关闭。
- [x] 为每个渠道配置连接超时、读取超时、并发上限、速率上限和供应商配额处理。
- [x] 使用独立发送线程池和消费组，不占用交易关键线程池。
- [x] 每次供应商调用前重新核验通知聚合版本，已过期任务不得开始发送。
- [x] 供应商结果只能更新通知状态，不调用账户或交易写接口。

**验证**  fake provider、WireMock/MockWebServer、超时/限流/未知结果、连接隔离和账户状态不变测试。
**依赖**  任务 3、5、6。 **预计规模**  大。

## 任务 8  重试、死信、人工重放和结果查询

- [x] 实现暂时错误的退避、随机抖动、最大尝试次数和确定失败分类。
- [x] 实现 `RETRY_WAITING`、`RATE_LIMITED`、`FAILED`、`MANUAL_REVIEW` 和 `SUPPRESSED` 的状态转换。
- [x] 重试使用稳定通知身份，供应商未知结果不得创建新的支付、交易或资金事件。
- [x] 实现死信查询和人工重放，重放使用独立幂等键、授权主体和审计记录。
- [x] 人工重放重新执行偏好、模板、字段白名单和敏感信息校验。
- [x] 实现按通知 ID、业务引用查询发送结果，不返回敏感正文。

**验证**  重试耗尽、死信、重复重放、越权重放、退订后重放、过期任务和服务重启恢复测试。
**依赖**  任务 4、5、6、7。 **预计规模**  大。

## 任务 9  生产方 outbox 和端到端链路

- [x] transaction-service 为消费回执和风险复核结果发布已提交状态事件。
- [x] payment-adapter-service 为支付状态通知发布已提交状态事件。
- [x] 生产方事件使用各自本地 outbox 和 relay，消息 key 和事件 ID 稳定。
- [x] 生产方重试、积压中的服务重启、通知服务不可用和 broker 恢复后端到端收敛。已分别停掉通知容器和 RocketMQ broker，确认交易资金结果保持终态，broker 恢复或服务容器重建后 outbox/inbox/delivery 均收敛。
- [x] 通知失败不阻塞资金事务确认，也不改变账户、交易或风险最终状态。
- [x] 交易、支付、通知三方通过业务 ID 和 eventId 可追踪关联。

**验证** 交易与支付模块定向测试、RocketMQ 集成测试、生产方 outbox 重放、重复/乱序/延迟和通知服务停机恢复测试。
**依赖** 任务 1、4、7、8。 **预计规模**  大。

## 任务 10  可观测性和运行配置

- [x] 增加事件接收、发送结果、provider 结果、分状态积压、开放死信和最老积压年龄低基数指标。
- [x] 指标标签只使用低基数的事件类型、渠道、provider profile 和结果分类。
- [x] 增加并核对 Categraf `input.prometheus.toml` 的通知服务采集和 application 标签。
- [x] 增加或更新 N9E 通知积压、死信、持续失败、供应商限流和恢复告警规则，规则默认禁用并待运行演练后启用。
- [x] 通知消费失败日志包含 eventId、aggregateId、traceId 与异常类型，日志审查确认不输出手机号、token、消息正文、密钥或原始 provider 响应。
- [x] 记录通知失败不会改变资金状态的运行告警和查询路径。

**验证**  Prometheus scrape、低基数检查、日志敏感信息扫描、告警触发/恢复和积压排空测试。
**依赖**  任务 4、7、8、9。 **预计规模**  中。

## 检查点 D  运行和隔离

- [ ] 交易关键线程池、连接池和通知消费线程池资源隔离证据通过。
- [x] 通知积压、供应商临时失败、限流、delivery 失败、死信和恢复告警已有 N9E 实际触发/恢复演练，规则阈值和启用状态已恢复。
- [x] 业务 ID、eventId、notificationId 和 provider attempt 可关联查询。

## 任务 11  功能、故障、安全和性能验证

- [x] 模板缺失/错误、供应商超时/限额/临时失败、重复事件、乱序状态、退订和字段白名单相关测试通过。
- [x] 重试耗尽、死信、人工重放、服务重启、消息重复和依赖恢复测试通过。fake provider 5 次限流、开放死信、人工重放、任务积压后服务重启和重复事件已运行验证。RocketMQ secure broker 消费重试耗尽后读取 DLQ 并重新发布恢复消息的 opt-in 集成测试通过。
- [x] 证明通知状态不会反向改变交易、支付、账户或风险状态。通知失败期间交易保持 `COMPLETED` 且 journal 不变，支付宝支付保持 `SUCCEEDED/SUCCEEDED/POSTED`。
- [ ] 使用开发 fake provider 或批准供应商测试配额执行 Docker/RocketMQ 异步队列稳态、批量通知、慢供应商、停机和恢复排空测试。已完成 H2/fake provider 并发基线、provider 停机/限流单测与 RocketMQ DLQ 单消息恢复，生产容量和长时间依赖中断后的排空仍未测试，基线见 `docs/ops/phase9-notification-performance.md`。
- [x] H2/fake provider 本地性能报告记录环境规格、配置、数据量、预热、并发、吞吐、p50/p95/p99、失败/超时率、CPU/内存/GC、连接池和积压。
- [ ] 性能场景验证通知消费不会占用交易关键线程池，队列有界且恢复后能排空。

**验证**  受影响 Maven 测试、Testcontainers/MockWebServer 或 RocketMQ 集成测试、性能脚本和故障报告。
**依赖**  任务 7、8、9、10。 **预计规模**  大。

## 任务 12  运行手册、文档和退出评审

- [x] 更新阶段 9 Knife4j 运行时文档、ADR、运行手册、部署配置和证据索引基础内容。
- [x] 记录供应商 profile、凭证引用、配额、退订处理、重试/死信/人工重放操作和紧急关闭方式，详见 `docs/ops/phase9-notification.md`。
- [x] 完成受影响 Maven 测试和全仓验证。Gateway Knife4j 分组测试通过，真实通知服务聚合仍待环境启动。
- [x] 完成 `git diff --check`，未修改 `target/`、未提交凭据和未提交运行数据。
- [x] 检查事件到发送结果可追踪，限流策略通过，通知故障与资金主链路隔离。运行证据见本节及 provider 尝试/notification ID 关联记录。日志隐私全仓扫描仍需要 CI 门控。
- [x] 所有当前跳过或受外部环境限制的测试均记录原因、影响和后续条件。

**验证**  阶段退出评审记录、全仓测试、Knife4j 运行时文档、工作区检查和证据索引复核。
**依赖**  任务 0–11。 **预计规模**  中。

## 阶段 9 开发退出条件

- [x] 事件契约、版本兼容、幂等、乱序和冲突处理已冻结并有 ADR。
- [x] 事件到通知任务、供应商尝试、发送结果和人工状态可按业务 ID 追踪。
- [x] 模板版本、用户偏好、退订、敏感字段白名单和访问控制测试通过。
- [x] 供应商慢响应、限流、临时失败、重试、死信、人工重放和恢复通过 fake provider 故障测试。
- [ ] 通知消费与交易关键线程池、连接池和资金状态隔离，仍需并发压力下的容器资源隔离测量。
- [x] 通知失败不会回滚或反向改变已完成资金交易。
- [x] Knife4j 运行时文档、迁移、单元测试、契约测试、集成测试、故障测试和本地性能报告进入 CI 或有明确环境门控。
- [x] 监控采集、积压/死信/provider/delivery 失败告警、恢复及队列排空证据已落盘。
- [x] 阶段 9 运行手册、证据索引和未决风险已完成评审，见 [阶段 9 退出评审](phase9-exit-review.md)。评审结论为开发实现通过、阶段关闭暂缓。

## 验证命令占位

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl apis/onecard-notification-api,services/onecard-notification-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl apis/onecard-transaction-api,services/onecard-transaction-service,apis/onecard-payment-adapter-api,services/onecard-payment-adapter-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
git diff --check
```

## 本轮验证记录

- [x] `./mvnw.cmd --batch-mode --no-transfer-progress -pl apis/onecard-notification-api -am test` 通过，common 17 项测试通过、1 项条件跳过，notification-api 3 项测试通过。
- [x] `./mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-notification-service -am test` 通过，通知服务 21 项测试通过，notification-api 3 项通过。
- [x] 已确认接口文档切换为 Springdoc 运行时生成、Knife4j 开发环境聚合，不再新增或维护阶段 9 静态 OpenAPI YAML。
- [x] `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 通过，20 个模块全部成功。全仓 770 项测试通过、47 项环境门控跳过，通知服务 23 项测试全部通过。
- [x] 本轮最新 `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 通过，20 个模块全部成功。全仓 785 项测试，0 失败、0 错误、48 项环境门控跳过。
- [x] 通知服务模块 37 项测试，包括 36 项默认测试和 1 项 opt-in secure RocketMQ DLQ 集成测试。新增自定义指标白名单、backlog/dead-letter/oldest-age gauges、租约接管和并发 fake-provider 负载基线测试。
- [x] `common` 过滤器回归测试覆盖新增通知自定义指标。容器运行时 Categraf/GreptimeDB 已采到实际事件、发送 counters 和队列 gauges。
- [x] 启动开发 profile 核对 Gateway Knife4j 展示的通知分组、8 个运行时路径和 bearerAuth；接口启用开关由 dev 环境配置控制。
- [x] `git diff --check` 通过。
- [x] 已确认工作区中既有 OpenAPI YAML 和 apigen 工具删除属于全面切换到代码生成与 Knife4j 的预期变更。本轮未回退这些变更。

真实供应商凭证、手机号、设备 token、支付凭据、原始消息和订单敏感信息不得写入仓库、公开日志或本清单。真实渠道证据只保存脱敏摘要和受控索引。

## Docker 运行环境验证与补充（2026-12-15 至 16）

- `.\mvnw.cmd --batch-mode --no-transfer-progress clean verify` 通过，20 个模块全部成功。全仓 785 项测试，0 失败、0 错误、48 项环境门控跳过。`git diff --check` 通过。
- 通知服务 36 项默认测试通过，另有 1 项环境门控 secure RocketMQ DLQ 集成测试，限时重试消息进入 DLQ 后已读取并重放成功。
- Categraf 从运行服务 scrape 到通知事件/provider/delivery 指标和四类 backlog/dead-letter gauges，GreptimeDB 查询确认 `application=onecard-notification-service` 标签。
- fake provider 限流的最终交易通知经 5 次尝试进入失败/开放死信，经通知管理 API 幂等重放后发送成功并将死信标记 `REPLAYED`。同一有效 broker 事件重复发布后 inbox/delivery 记录数保持为 1。
- 使用通知 worker 关闭状态将一个有效事件送入 RocketMQ 并持久化为 `PENDING`，重建通知服务并恢复 worker 后任务发送 `SENT`，provider attempt 为 1。
- N9E 六条通知规则均已导入并恢复为禁用。provider 限流、临时失败、delivery 永久失败、队列积压和开放 dead-letter 规则分别临时启用演练，均生成当前告警并在 provider/worker/人工重放恢复后进入已恢复历史。

- RocketMQ 5.3.1 使用 ACL 与双向 TLS。`RocketMqSecureBrokerIntegrationTest` 通过，授权生产/消费成功，无效 ACL 凭据被拒绝。业务交易事件与支付事件均经容器内 broker 发布，交易 outbox 的四个阶段事件全部 PUBLISHED，支付 outbox 的 20 个阶段事件全部 PUBLISHED。
- OceanBase 原有持久卷与租户数据保留。notification schema Flyway V1/V2 均成功，应用账号 grants 仅覆盖 `onecard_notification.*`，访问 `onecard_transaction` 被拒绝。N9E MySQL 仅保存监控自身数据。
- 真实支付宝沙箱订单 `af29d6b7-220d-42f5-9260-ace5508e3638`，CNY 0.01，回调后平台/渠道状态均为 `SUCCEEDED`，账户入账 `POSTED`，journal `e63cdeed-b84f-43a1-8b1f-e4fdcff11657`。支付 outbox 状态已发布，最终支付事件在通知 inbox 为 `RECEIVED`、发送状态为 `SENT`。请求二维码文件位于本目录的 `phase9-alipay-sandbox-payment-af29d6b7-220d-42f5-9260-ace5508e3638.png`。
- 交易服务运行时 API 完成一笔 CNY 0.01 借记，风险通过，交易达到 `COMPLETED`。以相同 operationId 重提返回原 operation 和同一 journal，资金操作未重复。交易最终通知事件达到 `SENT`。
- Huawei Cloud DevBridge 公网健康检查为 `UP`，支付宝真实异步回调已到达本地 payment adapter。
- Gateway Knife4j HTTP 200，通知 API 文档含 8 个路径及 `bearerAuth` 安全方案。
- N9E 已按更新后的规则 JSON 导入 GreptimeDB 数据源及六条通知告警规则，全部保持禁用。临时启用 provider 限流规则并使用分渠道 fake provider 注入限流后，GreptimeDB 指标触发 N9E 当前告警 1 条；fake provider 恢复成功后活动告警归零，历史事件标记已恢复，规则原查询、30 秒评估周期、300 秒持续时间及禁用状态均已复原。
- Categraf/GreptimeDB 已采集通知事件接收、provider 结果、delivery 结果、各状态积压、开放死信和最老积压年龄指标。N9E 查询返回实际通知 series 和 `application=onecard-notification-service` 标签。
- 分渠道 `RATE_LIMITED` 场景重试 5 次后进入 `FAILED`，创建一个开放死信。使用管理 API 按独立幂等键人工重放后状态到达 `SENT`，dead letter 标记 `REPLAYED`，数据库 attempt 数为 6。
- 对有效已发布最终事件执行 RocketMQ 重复发布，outbox 发布尝试递增，通知 inbox 保持一行且 delivery 保持一行，事件指标的 `DUPLICATE` 分类递增。
- `notification_delivery` 过期 `SENDING` 租约接管已有 H2 回归测试。本轮在 OceanBase 为合成事件设置过期 `SENDING` 租约，通知服务重建并启用 worker 后状态变为 `SENT`，attempt 为 2。该合成通知由 outbox 投递，不关联账户业务写入。
- 生产方及通知容器本轮使用运行时 override 启用，通知服务曾单独重启并恢复健康。真实支付已在前一轮成功并确认最终通知，本轮未重复发起支付。
- 通知服务在 worker 关闭时经 transaction outbox/RocketMQ 消费一条持久 `PENDING` 通知，容器重启且 worker 恢复后同一通知达到 `SENT`，provider attempt 为 1；验证了重启后的持久任务接管与队列恢复。
- 性能基线使用 Windows 11、JDK 25、H2、16 个 worker/连接和 1,000 条实测任务，吞吐 1,971.29 条/秒，p50 <1 ms、p95 2 ms、p99 4 ms，0 失败/超时，结束积压 0。报告明确标注本地 H2 与 fake provider 边界。
- 本轮发现此前支付通知 outbox、通知 consumer/worker 在临时容器配置中关闭，已在运行覆盖中启用。RocketMQ host-only secure smoke profile 会向容器客户端发布回环地址，运行交易链路时改用 Docker 内部 broker 地址。该 smoke profile 保持供宿主机 ACL/mTLS 集成测试使用。
- RocketMQ 5.3.1 ACL/mTLS secure broker opt-in 集成测试已在本地验证消息有限失败后进入 `%DLQ%` 消息可读回，并重新发布后收到同一业务 key/body。自动化测试依赖测试环境提供临时 `%RETRY%secure-it-access-consumer` 和 `%DLQ%secure-it-access-consumer` topic 读取 ACL，默认 Maven 全量构建将此 broker 测试作为环境门控跳过。
- 通知服务关闭期间的交易事件由 RocketMQ 保留，容器恢复后 consumer/worker 将通知发送至 `SENT`。broker 停机期间交易 outbox 保持待发布，broker 恢复后 outbox relay 发布，通知到达 `SENT`，资金状态和 journal 保持成功终态。
- broker 停机时，交易 `phase9-broker-outage-a88f61c1835e4cdb8bb6918ec5876f94` 仍到达 `COMPLETED`，journal 为 `f982a52b-340e-4016-bc25-018f765a5617`，通知 outbox 暂留 `PENDING`；broker 恢复后 outbox 第 5 次尝试 `PUBLISHED`，通知 `SENT`。通知服务停止期间交易 `phase9-notification-down-d40c68cda87649e6868e67103620964f` 到达 `COMPLETED`，journal 为 `6a10fe57-aa9e-4103-bb67-81e84ccfdd15`，outbox `PUBLISHED` 且 inbox 暂无记录；服务重启后最终通知 `SENT`。
- N9E delivery failure 规则以 fake provider 永久失败两次触发并恢复，dead-letter 告警以开放死信指标触发并在人工作业后恢复。最终恢复所有六条规则的默认 PromQL、30 秒评估周期、300 秒持续时间和禁用状态，当前活动事件数为 0。
- 尚未验证真实供应商 HTTP 停机/限额/配额排空、正式环境规模的性能分位数报告和并发压力下交易/通知资源隔离。真实短信、Push 和模板供应商 profile 未登记，保持关闭。

