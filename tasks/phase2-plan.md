# 阶段 2：账户、卡务与账本详细开发任务

**状态**：阶段 2 开发验收完成；生产启用和后续业务消费者仍遵循独立门槛，见[验收记录](../artifacts/phase2-closeout-20261118/report.md)。
**核对日期**：2026-11-18
**范围**：账户/卡介质生命周期、余额、账户账务操作、预留额度原语、不可变分录、幂等、审计与账户 outbox。  
**依据**：[`docs/开发阶段规划.md`](../docs/开发阶段规划.md)、[ADR-0003](../docs/adr/0003-offline-payment-reserve-and-review.md)、[ADR-0007](../docs/adr/0007-campus-stored-value-and-aggregator-boundary.md)、[ADR-0008](../docs/adr/0008-idempotent-account-operations-and-reliable-progression.md)、[ADR-0011](../docs/adr/0011-account-database-ownership-and-flyway.md)、[ADR-0012](../docs/adr/0012-account-v1-ledger-and-authorization-rules.md)。

本计划按当前仓库工作树和已落盘证据制定。阶段 2 的内部业务写 API 不得经 Gateway 暴露给用户或生产终端；OceanBase/Flyway smoke 只验证迁移与权限，不等于账务并发、故障恢复或业务容量已验收。

## 0.1 本轮开发验收口径（2026-11-18）

经用户确认，本阶段开发验收使用现有单机、四站点合计 3,200 笔/分钟连续 30 分钟：零调度丢弃，HTTP 失败率低于 1%，p95 不超过 1 秒；正常运行时 outbox 最老待投递不超过 10 秒且不连续增长；依赖恢复后自动排空，余额投影、借贷平衡和账务关联零差异。生产容量以及尚未开发的下游业务消费者不属于本阶段，分别由后续阶段验收。历史压测条目保留为诊断记录，不再以旧的未定义门槛阻断本阶段。

上述门槛已按[本轮验收记录](../artifacts/phase2-closeout-20261118/report.md)通过。下方任务 6、7 中此前未勾选的实验条目是历史诊断，不再表示本轮开发验收未完成；生产数据增长、热点和真实消费者的限制仍按记录保留。

## 1. 当前项目基线

- `apis/onecard-account-api` 已提供账户、卡、资金操作、预留和结果 DTO/Feign 契约；`docs/api/openapi/account-service.yaml` 是仓库内权威 HTTP 契约，`tools/apigen` 和 CI 已配置 OpenAPI lint 与兼容性检查。
- 账户服务已有内部版本化控制器、账户/卡生命周期、CNY 余额投影、幂等双重记账、退款/冲正、预留与持久审计/outbox。生产 V1 位于 `services/onecard-account-service/src/main/resources/db/migration/`；测试专用迁移探针仍独立放在测试资源。
- OceanBase smoke 已通过业务 V1 空 schema 安装、重复校验、运行账号 DDL 拒绝和账户/交易 schema 隔离；[32 项账本回归](../artifacts/oceanbase-smoke-a261547da0de/migration-2.log)覆盖并发、对账、提交前后进程崩溃和事务中连接中断后恢复及同键重试。[隔离节点重启](../artifacts/oceanbase-smoke-a261547da0de/restart-verification.txt)后账务记录保留，32 项回归再次通过；负载中恢复仍待验证。
- 账户资金 API 按操作 scope 与 JWT `azp` 调用方 allowlist 授权；Gateway 继续默认拒绝，内部资金路由不经 Gateway。Keycloak 开发模板按调用服务授予最小 scope，生产 IdP 与真实用户/管理员 API 暴露仍受独立门禁控制。
- 隔离 RocketMQ 5.3.1 和 OceanBase 联合 smoke 已验证 broker 停机时的失败退避、恢复期间并发写入和稳定事件 ID 投递，见[故障报告](../artifacts/phase2-rocketmq-fault-0a8c896e33fb/report.md)。远端服务与数据卷保留，两个 relay 容器和独立性能容器已更新，见[部署记录](../artifacts/phase2-account-deployment-ce8e726f4124.md)；实际业务消费者去重和目标速率下的故障收敛仍未验收。
- 阶段 0 已记录校园卡储值、消费、充值和聚合直付的资金边界，以及离线预留与 `NEED_REVIEW` 的处理方向。阶段 2 V1 金额表示、账户/卡状态机、复式记账事件方向、退款/冲正边界及按操作拆分的调用 scope 已由用户确认，记录于 [`docs/阶段2-账户规则与账务模型提案.md`](../docs/阶段2-账户规则与账务模型提案.md)；单笔/余额上限、正式人员主数据源和财务科目编码/异常款时点仍是生产启用门禁。
- 阶段 2 业务 k6 场景已落盘为 [`tests/performance/account-ledger.js`](../tests/performance/account-ledger.js)，每 100 个计划请求按消费 92、充值 7、退款 1 分配四个站点（每站点 800/min）；默认 3,200/min、30 分钟。[完整运行](../artifacts/phase2-account-performance-4f86244838874c46a9a4ec324d2d2bde/report.md)完成 96,000 笔、零失败和零丢弃，账务无差异；结束时积压随后清零。[四账户热点诊断](../artifacts/phase2-account-performance-c4b4e2afe8f34e939d6cd787eb0b6bfa/context.md)未通过目标速率下的请求门槛，仍需业务确认热点验收目标。
- 最新全仓 `clean verify` 已在 JDK 25.0.4.1 通过；OpenAPI 工具测试 4/4、lint 通过、npm audit 0 vulnerabilities，k6 2.3.0 场景解析通过。上述构建/契约/脚本检查不替代真实业务负载和故障验收。
- `tasks/phase1-todo.md` 记录任务 0-8、检查点 A/B/C 和阶段 1 退出评审均已完成，PR #15 已合并到受保护的 `main` 且合并后 required checks 成功。阶段 1 的性能报告是平台到 stub 的基线，不是账户业务容量结果；生产启用门禁仍独立有效。

## 2. 目标与边界

阶段完成时，账户服务能够安全维护账户、卡介质及其关联，查询余额和状态，并以可恢复、可审计、幂等的本地数据库事务执行已批准的资金变更。账户服务是余额与账本唯一写入方；其他服务只能经版本化 API/事件调用，不得共享表或直接写账户 schema。

本阶段包括校园卡账户余额入账、扣款、反向分录、账户/卡冻结与解冻，以及 ADR-0003 所需的额度预留/结清基础操作。额度策略、终端签发/同步、离线受理、实时风控和恢复屏障由阶段 3-6 完成；本阶段不启用生产离线额度。

本阶段不实现交易服务编排、真实聚合支付渠道、终端协议、人员主数据同步、清结算批次、门禁/核验、生物特征处理或生产 HA/容量承诺。聚合渠道直接消费不增加校园卡账户余额。

## 3. 开工门槛与设计约束

1. 阶段 1 开发基线与退出评审已完成。生产 API 路由和真实资金开放仍分别服从其自身启用门禁。
2. 契约冻结任务必须为金额精度/币种及范围、账户与卡状态迁移、卡号/账户标识、操作来源与反向操作、审计字段/留存、调用主体和每类接口 scope 形成有记录的结论。人员主数据源未确定时只接受外部稳定引用，不在本阶段同步或复制人员主档。
3. 账户、卡、余额、预留、分录、幂等结果、outbox 由账户服务拥有。不得在 Gateway、交易、支付或清结算模块增加账户数据库访问。
4. 金额不得使用二进制浮点。使用何种精确表示、币种及舍入/上限规则由任务 1 冻结；所有资金输入执行正数、精度和范围校验。
5. 账本分录不可更新或删除。更正、退款、撤销均新增引用原操作的反向/补偿分录；冻结、人工调整和卡片生命周期变更记录操作者、原因和结果。
6. `operation_id` 在首次提交前由调用方稳定生成；服务端计算规范化请求摘要。相同键、相同摘要返回首个已提交结果；相同键、不同摘要返回 HTTP 409。余额、分录、幂等结果和 outbox 必须在账户服务单一数据库事务内一起提交或回滚。
7. 所有业务路由保持默认拒绝，直连服务端口保持私网。接口实现和 OpenAPI 落盘不等于批准对外暴露。
8. OceanBase MySQL 模式是当前开发数据库基线。生产 V1 迁移按 ADR-0011 从空业务 schema 开始；已应用迁移不可修改。OceanBase DDL 失败可能部分提交，恢复按检查/修复流程执行，不假设自动回滚。

## 4. 有序任务

### 任务 0：阶段 2 准入与基线复核

**目标**：关闭阶段依赖，并确认本地分支上的约束与证据仍适用于账户实现。

**验收条件**：

- [x] 确认阶段 1 开发基线与退出评审证据对应当前合并版本，并记录尚未解除的生产启用门禁。
- [x] 账户 schema、运行/迁移身份、私网入口、资源服务器 scope、扫描结果和本地/目标开发环境证据均复核到当前代码版本。
- [x] 本计划所列未决业务规则、接口调用者、OpenAPI 落盘位置和开发性能目标有责任决议或显式保留为阻断项；不得用默认值悄然代替。

**验证**：对照阶段 1 退出评审、ADR-0008/0011、CI `clean verify`、OceanBase smoke 与账户服务安全配置逐项核验，记录结论和证据链接。

**依赖**：阶段 1 开发基线与退出评审；阶段 0 临时开发基线。
**涉及文件**：阶段 1 清单/评审、阶段 0/1 ADR 与验证证据。
**规模**：小。

### 任务 1：冻结账户/卡务领域规则与 API 契约

**目标**：先确定可验证的数据和调用契约，再创建业务迁移与实现。

**验收条件**：

- [x] 冻结账户/卡状态、允许迁移、多卡关联、冻结/关户条件和关户后退款暂挂规则；外部人员主数据及其稳定引用不在本阶段复制，同一 subject 可关联多个账户。
- [x] 冻结 CNY、两位小数、超精度拒绝、`DECIMAL(19,2)`、API 十进制字符串、余额组成和充值/消费/退款/预留的双重记账方向；业务金额上限和财务科目编码/异常款时点保留为生产启用门禁。
- [x] 冻结六类操作 scope 及调用服务最小授权映射，内部资金操作不经 Gateway；管理员 API 本阶段不对外开放。
- [x] 在 `apis/onecard-account-api` 定义版本化 DTO/服务契约，并在仓库 `docs/api/openapi/account-service.yaml` 落盘 OpenAPI 文档；契约含幂等冲突、余额不足、冻结拒绝、未知结果查询和字段校验语义。
- [x] CI 校验 OpenAPI 3.x 格式、必填描述及占位描述，并对 PR 中的破坏性契约变更执行 diff 检查。
- [x] 将已确认规则记录为 [ADR-0012](../docs/adr/0012-account-v1-ledger-and-authorization-rules.md)，并在 API 模块与 OpenAPI 冻结 operation、DTO、授权和响应契约。

**验证**：契约评审逐项核对 ADR-0003/0007/0008；OpenAPI YAML 解析成功；契约测试覆盖合法请求、字段边界、权限矩阵和错误响应。金额或状态规则未决时，不进入依赖该规则的实现。

**依赖**：任务 0。
**涉及文件**：`apis/onecard-account-api/`、`docs/api/`、必要的 `docs/adr/` 或账务矩阵。
**规模**：中。

### 任务 2：建立业务 V1 迁移与数据库约束

**目标**：以可追溯的 schema 和数据库约束承载账户业务不变量。

**验收条件**：

- [x] 首个生产迁移 V1 创建账户、卡介质/关联、幂等结果、不可变分录、余额/预留、审计与 outbox 表及索引；subject 引用不设唯一约束。
- [x] 约束覆盖主键、来源引用、`operation_id` 与 outbox 事件唯一性，并限制币种、金额、状态和账本归属。
- [x] OceanBase smoke 验证运行身份 DDL 被拒绝、迁移身份操作账户 schema，账户与交易 schema 相互隔离。
- [x] 业务 V1 已在隔离 OceanBase 空 schema 首次安装并通过重复迁移校验；失败恢复沿用 ADR-0011 受控流程，未声称 DDL 自动回滚。

**验证**：执行账户服务迁移集成测试及 `scripts/oceanbase-account-smoke.ps1`（将本阶段 V1 覆盖纳入 smoke）；检查生产包仅含正式迁移；从空 OceanBase schema 建库并核对表、索引、权限及迁移历史。不得用 N9E MySQL 替代。

**依赖**：任务 1。
**涉及文件**：账户服务 `src/main/resources/db/migration/`、迁移集成测试、`scripts/oceanbase-account-smoke.ps1`。
**规模**：中。

### 任务 3：交付账户/卡介质生命周期与余额查询

**目标**：实现不改变资金总额的基础业务切片。

**验收条件**：

- [x] 按已批准状态机实现账户/卡登记、关联、查询、冻结/解冻及终止；非法迁移与重复标识明确拒绝。
- [x] 余额响应区分账面、可用和预留金额；未知账户和无权查询明确拒绝，资金操作按账户/卡状态矩阵校验。
- [x] 状态变更审计持久化主体、操作、原因、时间、traceId 和结果；卡 token 只保存 issuer-scoped hash，subject 引用不会进入账户 outbox 事件载荷。
- [x] 控制器/服务只使用账户服务拥有的数据与本地事务；Gateway 默认拒绝内部资金路径。

**验证**：先写生命周期/查询的单元与 API 集成测试；验证状态迁移、重复登记、权限拒绝、traceId 和审计记录；`.\mvnw.cmd -pl services/onecard-account-service -am test` 通过。

**依赖**：任务 1、2。
**涉及文件**：账户服务领域/持久层/API 与对应测试，最多按生命周期和查询拆分 PR。
**规模**：大，拆成卡务状态与账户查询两个可独立验收切片。

### 任务 4：交付幂等账务分录与余额变更

**目标**：让每次已确认的资金操作在一个账户服务事务中完整、唯一、可查询。

**验收条件**：

- [x] 实现充值入账、消费扣款和反向分录；冻结账户/卡、余额不足、金额非法和累计退款超原额均拒绝且不产生部分资金效果。
- [x] 单库事务原子提交幂等结果、余额变化、不可变分录、审计与对应 outbox 事件。
- [x] 同 `operation_id`/同规范化请求重放首个结果；异摘要返回 409；退款引用已过账原交易并追加反向分录。
- [x] 每个已过账 journal 至少两条借贷分录且借贷平衡；H2 集成测试按账户汇总核对余额投影。
- [x] 同账户并发扣款测试不允许透支；锁策略是账户行锁与本地事务。
- [x] OceanBase 上同账户并发扣款不透支、跨账户并行互不阻塞的集成验证通过，见 [`migration-2.log`](../artifacts/oceanbase-smoke-5fbacfd5b45f/migration-2.log)。
- [x] 同 operationId 在提交后丢弃首个服务结果并重试，会读取已提交结果且不重复记账；OceanBase 服务层验证通过，见 [`migration-2.log`](../artifacts/oceanbase-smoke-5fbacfd5b45f/migration-2.log)。
- [x] 实际 HTTP 响应在提交后断开：代理收到已提交扣款响应后重置客户端连接，使用同一 operationId 重试只产生一笔资金效果；已在远端 OceanBase 与 JDK 25 下验证。
- [x] 仅账户服务持有余额/账本写逻辑。
- [x] 账户服务内部只读对账核对由 journal 重算的 available/reserved、book = available + reserved，以及 journal 借贷平衡；异常账户和 journal ID 可查询并有差异注入测试。

**验证**：先写金额边界、重复/冲突、同账户并发竞争、不同账户并发、事务回滚和反向分录测试；通过属性/对账断言验证余额守恒、借贷平衡和无重复副作用。用 OceanBase 实测并发和提交后响应丢失；确认重试可查询原结果。

**依赖**：任务 2、3。
**涉及文件**：账户账务服务、事务/DAO、API 实现、数据库集成与并发测试。
**规模**：大，拆成幂等提交、并发余额控制、反向分录三个连续切片。

### 任务 5：交付预留额度基础操作

**目标**：落实 ADR-0003 的账户端资金保护原语，供后续终端阶段调用。

**验收条件**：

- [x] 实现预留、部分释放、结清和 `NEED_REVIEW`；每次操作原子更新预留、账本、幂等结果、审计与 outbox。
- [x] 过期时间本身不自动释放资金；待复核资金保持预留，拒绝后的释放必须显式操作并记录原因。
- [x] 预留绑定账户、卡、设备、有效期与 token 版本；限额策略和生产离线额度保持关闭。
- [x] H2 集成测试核对部分结清/释放、重复请求、终态拒绝和余额组成。
- [x] OceanBase 上两个卡/设备同时预留同一账户资金的竞争验证通过：仅一笔成功，另一笔因可用余额不足冲突；见 [`migration-2.log`](../artifacts/oceanbase-smoke-5fbacfd5b45f/migration-2.log)。
- [x] OceanBase 上对同一预留的并发部分结清验证通过：仅一笔成功，另一笔超过剩余额度并冲突；见 [`migration-2.log`](../artifacts/oceanbase-smoke-5fbacfd5b45f/migration-2.log)。
- [x] OceanBase 预留事务在写入 outbox 后、提交前强制终止 JVM，验证未提交的余额、预留、账本、审计与 outbox 均回滚，同一操作重试只提交一次；见 [账本集成测试日志](../artifacts/oceanbase-smoke-d28bd0ff6e6c/migration-2.log)。
- [x] OceanBase 释放预留时注入 outbox 写入失败，验证预留、余额、账本、审计及操作结果回滚；同一操作号重试仅提交一次，见 [账本集成测试日志](../artifacts/oceanbase-smoke-e0517eb88663/migration-2.log)。

**验证**：覆盖并发预留、超限/过期/撤销、重复结清、乱序输入、风控待复核、补偿失败恢复和账务守恒；真实终端断电/离线受理测试留给阶段 6，不以账户单测代替。

**依赖**：任务 1、2、4。
**涉及文件**：账户预留操作、迁移（仅必要的前向迁移）、契约及对应测试。
**规模**：中。

### 任务 6：outbox 投递、持久审计与故障恢复

**目标**：证明账户事务提交后事件可恢复推进，资金审计可追溯。

**验收条件**：

- [x] outbox 事件具备稳定 ID、schema version、operation/aggregate ID、类型、发生时间和最小化载荷；账户事件不含 subject 引用。
- [x] 定时 relay 在提交后至少一次发送；失败按退避重试，超过配置次数标记 `MANUAL_REVIEW`；日志仅记录事件 ID、次数和异常类型。
- [x] 单测验证发布失败、错误脱敏、稳定事件 ID 和人工复核；真实 RocketMQ 测试验证同事件 ID 的重复消息可送达，broker stop/start smoke 通过。
- [x] Compose dev 配置提供显式 outbox 开关、RocketMQ 地址、topic 与人工复核阈值；人工复核 SQL 查询不读取载荷。
- [ ] OceanBase 提交前后进程崩溃、事务中连接中断后同键重试以及隔离节点重启后的数据恢复已验证，见 [重启报告](../artifacts/oceanbase-smoke-a261547da0de/report.md)。隔离 RocketMQ 停机和恢复期间继续写入，101 个资金事件均收到，账务对账零差异；测试专用消费者验证提交前回滚、提交后重试和重复投递，见[联合故障报告](../artifacts/phase2-rocketmq-fault-0a8c896e33fb/report.md)。目标速率故障恢复和实际业务消费者去重仍待验收。
- [ ] [目标速率短时 broker 故障观察](../artifacts/phase2-account-performance-8894e1a9d2f94cc8afe43395346a8a2e/fault-recovery.md)：两分钟 6,400 笔请求成功，broker 中断期间持续写入，全部对应 outbox 最终发布，账务快照零差异。积压在负载停止后排空；真实业务消费者幂等和持续故障下的端到端效果仍未验收。
- [ ] [目标速率三分钟 broker 停机观察](../artifacts/phase2-account-performance-82106190c43344c7b894fe5d9facf51e/fault-recovery.md)：五分钟 16,001 次请求成功、零丢弃和中断，账务快照及本轮事件/分录完整性无差异；结束快照 13,154 条待投递，之后全部发布，恢复期间切换数据库配置。真实消费者及超过人工复核阈值的故障仍未验收。
- [x] 账户审计当前开发留存和恢复边界已记录于 [审计留存说明](../docs/阶段2-账户审计留存与恢复.md)；管理审计正式期限、归档、完整性保护和恢复演练仍是上线前事项。
- [x] outbox 使用数据库时钟判断到期并计算退避，避免数据库 `+08:00`、应用 UTC 时延迟投递；远端 20 条新事件均一次发布，H2/OceanBase 回归通过。
- [x] 多实例 relay 通过短期占用和递增尝试次数避免同一有效尝试并发发送及过期任务覆盖新状态；占用到期恢复与并发保护通过 OceanBase 测试，远端已部署。消息仍可能在发送成功后、状态更新前崩溃时重复，消费者须幂等处理。
- [x] 认领事务和成功确认按最多 10 条分组，发送在事务外进行；同快照争抢、认领回滚、未知批处理结果回退及中断恢复通过 [OceanBase 回归](../artifacts/oceanbase-smoke-97f8f0996a3e/migration-2.log)。两次短测结束快照无积压，但业务负载仍丢弃调度，不代表持续吞吐达标。
- [ ] 积压时按 `next_attempt_at, event_id` 选择待投递事件，使用现有到期索引避免对全部待投递记录按发生时间排序；事件投递不保证发生顺序。OceanBase 执行计划及查询采样见 [积压诊断](../artifacts/phase2-account-performance-ecd30d2b235f4402aa610521990ce051/report.md)，到期顺序及账务回归见 [OceanBase smoke](../artifacts/oceanbase-smoke-6847730c4805/report.md)；仍需验证真实 relay 持续吞吐与故障恢复。

**验证**：使用隔离 RocketMQ/OceanBase 环境做事务提交/响应丢失、broker 停止恢复、重复投递、重启和积压排空测试；核对发布次数可以大于一次但业务效果仅一次。记录适用的审计留存决定，不把项目留存输入表述为法定结论。

**依赖**：任务 2-4；事件契约依赖任务 1。
**涉及文件**：账户 outbox 发布器、审计存储、消息集成测试、运行配置/告警文档。
**规模**：大，拆成审计留痕和 outbox 发布/恢复两个切片。

### 任务 7：业务性能、权限和恢复验收

**目标**：对账户真实业务路径建立可复测开发基线。

**验收条件**：

- [x] 账户业务 k6 场景已加入 `tests/performance/account-ledger.js`；原有 `tests/performance/smoke.js` 仍只访问 Actuator，不作为业务容量证据。已冻结每 100 笔消费/充值/退款为 92/7/1；脚本将四站点各分配 800 笔/分钟，并通过 `k6 inspect` 解析检查。
- [x] 在记录的开发配置下完成四站点并发 3,200 笔/分钟、30 分钟 96,000 笔写请求；[报告](../artifacts/phase2-account-performance-4f86244838874c46a9a4ec324d2d2bde/report.md)记录零失败、零丢弃、账务无差异。测试使用每站点均匀账户分布且无读请求；热点和读比例未获批准为生产工作负载，结果只代表本次开发基线。结束快照有 6,224 条待投递，约 14 分钟后观察到清零；配置恢复及并行测试的影响见[补充记录](../artifacts/phase2-account-performance-4f86244838874c46a9a4ec324d2d2bde/context.md)。
- [ ] 2026-11-15 的 3,200 笔/分钟运行在约 3 分 23 秒达到 1,000 VU 上限并丢弃 4,112 次调度后提前中断；5,719 笔请求 p95 为 49.3 秒，中断时余额和 journal 对账为零差异，后续 outbox 积压全部排空。见 [失败报告](../artifacts/phase2-account-performance-ce10d4cb49f340d19d6986d379c2a827/report.md)。新容器的 30 秒目标速率诊断观测到 10/10 连接活跃、最多 189 个等待请求和 413 次调度丢弃，见 [诊断报告](../artifacts/phase2-account-performance-ef9ac4ab9dab48bd9fc2175247db4fb8/report.md)；连接占用时间长的根因待定位，不能视为完成 30 分钟验收。
- [ ] 临时降低 OceanBase 缓存淘汰阈值后，30 秒诊断 1,601 笔无丢弃，但更长运行因积压在 2 分 34 秒中断且已出现 313 次丢弃；记录见 [对照报告](../artifacts/phase2-account-performance-23d790372bad40d494850a02db1a2b97/report.md)和 [中断报告](../artifacts/phase2-account-performance-ecd30d2b235f4402aa610521990ce051/report.md)。测试后阈值恢复 4G；不得据此声称长期吞吐已达标。
- [ ] 批量认领/确认部署后，[默认 VU 短测](../artifacts/phase2-account-performance-0cefe806530741faa702cc4e88c9bf07/report.md)丢弃 51 次、[500 预分配 VU 短测](../artifacts/phase2-account-performance-e69f2bedce5f4d69a4e5cd38a7e071e7/report.md)丢弃 81 次；两次结束时 outbox 无积压且账务无差异。业务连接池饱和和事务延迟仍需定位，再运行完整验收。
- [ ] 50 条批次 relay 的远端 Java 25 长测 [30 分钟报告](../artifacts/phase2-account-performance-944aa7e7115b4f16a0b7bcdf4b216375/report.md)完成 96,000 笔且账务不变量成立，但 p95 19.58 秒、连接池等待峰值 180、结束积压 3,992 条，停止写入后约 3 分钟清零；持续吞吐和已批准的延迟/积压目标仍未通过。
- [ ] 50 条批次实验的正确性通过 OceanBase 和 broker 故障测试，但与 10 条批次相比没有可归因的性能收益，已回退；详见 [relay 调查记录](../artifacts/phase2-relay-investigation-20261117.md)。
- [ ] [共享数据库资源对照](../artifacts/phase2-storage-relay-isolation-20261117.md)发现 relay 开启时的顺序样本 p95 为 14.32 秒、停止时为 0.77 秒，提交等待和存储 I/O 压力值得继续定位；两次均完成 6,401 笔，不能将差异全部归因于 relay。事务日志 I/O 隔离参数未证明收益，已恢复默认；单盘环境下缺少独立持久存储对照。
- [ ] 用户确认暂不增加磁盘；[现有单盘 30 分钟复测](../artifacts/phase2-account-performance-86afeb69e4594dc08beeab558a49706e/context.md)未达到目标到达率，结束积压 52,810 条，后续确认全部发布，未连续记录准确清零时间；账务快照及操作到事件、资金操作到分录关联无差异。业务与管理端口共用导致指标采样不完整；新的同 JAR 诊断容器已使用独立管理端口，持续吞吐仍需验证。
- [ ] [连接池独立管理端口对照](../artifacts/phase2-pool-connection-comparison-20261117.md)显示 20 到 40 连接将两分钟完成数从 5,719 提高至 6,401、消除调度丢弃，但 40 连接 p95 仍为 18.19 秒且结束积压 5,180 条；需在数据库提交/I/O 约束下继续验证，不能直接视为最终配置。
- [ ] 60 连接池短测将 p95 降至 7.26 秒但滚动提交平均约 770 ms、结束积压 5,071 条；需用长时运行确认是否持续增长，不能把短测结果作为最终连接池或阶段退出依据。
- [ ] 60 连接池十分钟持续运行达到 3,198.1/分钟且请求全成功，但 outbox 从零增长至 28,069 条，OceanBase CPU 接近满载而 relay CPU 很低；需排空和 relay 事务/发布吞吐优化，不能据此退出阶段。
- [ ] 单盘调度器 `none` 与恢复后的 `mq-deadline` 邻近对照分别 p95 12.46 秒/6.37 秒，均约 3,200 次/分钟且零丢弃；保留 `mq-deadline`/64。顺序短测不足以解释底层 I/O 根因。
- [ ] [60 连接池下的 relay 批次实验](../artifacts/phase2-relay-pool60-batching-20261117.md)：50 条十分钟完成 32,001 次但结束积压 19,083 条；100 条三十分钟仅完成 85,291 次、丢弃 10,566 次、中断 143 次，p95 41.74 秒，账务及关联完整性无差异。扩大批次未证明持续收益，已恢复原串行 10 条源码与远端 relay。随后仅将租户内存从 3G 调到 4G，真实 OceanBase 回归及单变量负载验证仍在进行。
- [ ] 租户 4G 下原串行版本 [32 项 OceanBase 回归](../artifacts/phase2-relay-pool60-final-oceanbase-test.log)全部通过、无跳过；[两分钟负载](../artifacts/phase2-account-performance-d89a442e2e0948beb20339cd971cfa56/report.md)6,400 笔零失败/丢弃/中断，p95 2.13 秒，连接等待峰值 54，结束积压 5,044 条随后排空，账务无差异。持续 relay 能力仍待验证。
- [ ] 账户 SQL 优化和发送状态修复部署后，[两分钟复测](../artifacts/phase2-account-performance-bc2654c2242c4991a46f2c8458a9f575/report.md)完成 5,981 笔、丢弃 419 次，p95 16.94 秒；结束时 2,529 条待投递随后排空，账务无差异，仍未达到持续负载目标。
- [ ] 报告至少包括吞吐、p50/p95/p99、失败/超时、账户账务不变量、锁等待、CPU/内存/GC、连接池/慢查询、outbox 积压与恢复时间；另测热点账户、连接池饱和、数据库断连/恢复和并发重复请求。
- [ ] 四站点各单账户的极端热点[诊断](../artifacts/phase2-account-performance-c4b4e2afe8f34e939d6cd787eb0b6bfa/context.md)在 3,200 笔/分钟到达率下未通过请求门槛，p95 为 38.5 秒，连接池饱和；未批准热点比例和专用目标，不能将其当作生产容量结论。
- [ ] 补足合成账户余额后的[四账户短测](../artifacts/phase2-account-performance-b32ea4167b294a56bb6b36111fa7cafa/report.md)在临时 7G/3G/1G 配置下 1,600 次均成功、零中断，但 p95 20.07 秒、含宽限期吞吐约 2,092/min，不能证明持续目标速率；账务快照无差异，积压随后排空。
- [ ] 相同配置下[四账户两分钟热点测试](../artifacts/phase2-account-performance-22ec7144e2da491fbb5bf3680f491bde/report.md)6,400 笔均成功、零中断，p95 26.70 秒，含宽限期吞吐约 3,086/min；账务快照零差异，全部对应事件最终发布。恢复时间只知落在采样区间内；长期热点、延迟目标与生产工作负载仍未验收。
- [ ] [四账户五分钟热点预检](../artifacts/phase2-account-performance-42fe314fcb2b412688c5be2259f19524/report.md)16,000 笔均成功、零中断，p95 19.11 秒；结束账务零差异、9,022 条待投递，之后均已发布并再次核对账务零差异。更长时间、批准的热点延迟目标与生产工作负载未验收。
- [ ] [四账户 30 分钟热点测试](../artifacts/phase2-account-performance-d8de4eaf462f45d6afb0008778a3224a/report.md)95,760 笔响应成功，但 1,500 VU 用尽导致 240 次调度丢弃，p95 20.35 秒；结束快照 44,961 条待投递，余额与借贷平衡无差异，本轮无缺失事件或分录。恢复情况见[配置和热点记录](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)。
- [ ] [四账户 30 分钟热点复测](../artifacts/phase2-account-performance-150ca97bc20441aab292e9eeea921da7/report.md)96,001 次成功、零丢弃或中断，p95 4.84 秒；实际活跃 VU 峰值 699，顺序环境不同，不能归因于 VU 上限调整。结束快照 43,641 条待投递，账务和本轮分录/事件完整性无差异；恢复见[记录](../artifacts/phase2-account-performance-150ca97bc20441aab292e9eeea921da7/context.md)。
- [ ] [双 relay 两分钟观察](../artifacts/phase2-account-performance-f30e43b2a2ef4bc2b6cf6249fe560e0a/context.md)6,401 次成功、零丢弃或中断，结束快照 3,215 条待投递，后续全部发布；账务及本轮事件/分录完整性无差异。顺序样本不能证明相对单 relay 的吞吐效果。
- [ ] 同样四账户在原数据库配置下以 400 笔/分钟运行 30 秒，200 笔均完成但 p95 仍为 23.2 秒，见[对照记录](../artifacts/phase2-account-performance-e7a044ef6d544390abdb8a38260ec0c5/context.md)；该单次结果不代表持续容量。
- [ ] 已记录约 23.5 万和 25.5 万条操作时的[表与索引大小快照](../artifacts/phase2-index-size-baseline-20261116.md)；首次未记录合并状态，受控同配置对照、查询延迟及增长曲线仍待完成。
- [ ] [热点和数据库配置对照](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)显示临时调整可改善短测，但 3,200 笔/分钟的极端热点仍有 389 次中断；共享 I/O 与账户锁竞争均需进一步定位，不能仅靠调大配置认定达标。
- [ ] 停止其他容器后，在默认数据库配置下复测 3,200 笔/分钟：四账户与十六账户分别完成 491 和 712 笔，仍有 1,109 和 888 次中断，账务快照零差异；停止负载后 relay 排空积压。详细条件与限制见[对照记录](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)。该结果说明共享资源压力不是唯一因素，锁等待、事务成本与连接池等待仍需采样区分。
- [ ] 启用 relay 后 1,796 个账户的短测仍有 947 次中断；不同账户会话同时执行分录插入，主机 I/O pressure 偏高，数据卷位于系统报告为 `ROTA=1` 的设备。该轮与关闭 relay 的短测条件不同，不能直接比较；详情和限制见[存储观察](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)。需补齐不受业务请求排队影响的连接池采样、存储等待及隔离对照。
- [ ] 独立管理端口复测采到连接池 20/20 活跃、约 180 个等待者，超时累计 107；停止负载后连接池和 outbox 均排空，账务快照零差异。见[采样记录](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)；数据库及存储的因果拆分和目标速率故障恢复尚未完成。
- [ ] 相同诊断容器临时使用 7G/3G/1G 数据库组合后，30 秒短测 1,601 笔全部成功、无中断，p95 6.23 秒；仍观察到连接池满载和等待，短测结束后配置已恢复。见[配置对照](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)，不能据此认定长期容量或某一参数的独立作用。
- [ ] 顺序短测中仅调缓存阈值至 1G 或仅提高实例/租户内存至 7G/3G 均未达到目标；后者 1,122 次中断、连接池超时增加，停止负载后队列和 outbox 排空。环境和缓存状态随时间变化，见[对照记录](../artifacts/phase2-hotspot-configuration-comparison-20261116.md)，仍不能确定单项参数的因果贡献。
- [x] 每类 API 的身份/权限负向路由测试通过；未批准路由与管理端点拒绝访问，基础 Compose 不发布业务服务端口。
- [x] 测试使用合成 subject/card token 与临时凭据；OceanBase smoke 扫描测试输出并清理临时数据库容器。

**验证**：执行账户 API 契约与集成测试、目标 OceanBase 故障测试、阶段 2 k6 场景和安全扫描；执行 `.\mvnw.cmd --batch-mode --no-transfer-progress clean verify`。报告含环境规格、提交版本和复现命令。

**依赖**：任务 3-6；阶段 0 的负载输入。
**涉及文件**：`tests/performance/`、账户服务测试、`artifacts/` 阶段报告及必要运行文档。
**规模**：中。

### 任务 8：阶段 2 退出评审

**目标**：基于证据判断账户/卡务/账本切片是否可交给阶段 3/4 依赖。

原[退出评审草稿](../artifacts/phase2-exit-review-draft-20261116.md)保留历史状态；本轮[开发验收记录](../artifacts/phase2-closeout-20261118/report.md)记录通过结论与后续门槛。

**验收条件**：

- [x] 按本轮开发验收口径，OpenAPI、Java 契约、Flyway 迁移、数据责任和 ADR 已核对；历史诊断与后续限制见验收记录。
- [x] journal 借贷平衡、余额投影与不可变分录一致；非法状态、幂等和账户 DB 权限有回归证据。
- [x] OceanBase 空库升级、失败恢复、账户提交后响应丢失、数据库/消息依赖恢复和并发用例有可复核结果。
- [x] 账户性能/故障报告达到已批准的开发目标；生产容量和 SLO 仍由后续阶段确认。
- [x] 用户查询、管理员操作、服务间资金 API 的路由与授权限制有明确记录；真实支付、生产资金写入及终端离线仍由对应独立门禁控制。

**验证**：完成阶段 2 出口评审记录，链接测试报告、扫描、OpenAPI、迁移及故障证据；未通过项保留为未完成任务，不通过降低门槛处理。

**依赖**：任务 0-7。
**涉及文件**：`tasks/phase2-todo.md`、阶段报告、必要 ADR/契约和阶段规划。
**规模**：小。

## 5. 阶段退出条件

- 账户、卡务、幂等、资金操作、预留、账本、审计和 outbox 有版本化契约及实现，关键账务状态可查询、可恢复。
- OceanBase 并发、失败和迁移验证通过；余额与不可变分录的账务不变量在正常、重复、超时、回滚、重启与依赖故障下成立。
- 单账户热点争用、混合资金操作、数据库连接池和索引增长等场景有阶段 0/本阶段批准目标下的性能报告。
- 无账户服务外写入口；生产或终端资金写入未越过身份、数据库 HA、真实渠道、设备和容量等独立启用门禁。

## 6. 后续阶段接口

- 阶段 3 风控消费本阶段的账户/卡状态和资金 API；风控规则不写账户数据库。
- 阶段 4 交易服务以稳定 `operation_id` 调用账户契约，保存自身交易状态，不跨库更新余额。
- 阶段 6 使用本阶段的预留、结清、复核和补偿契约；真实离线额度在设备及资金故障验收前保持关闭。
- 阶段 8/10 的支付回调和清算结果只通过账户契约幂等入账，不直接操作账户表。
