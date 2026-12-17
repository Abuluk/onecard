# 阶段 10 任务清单

- **状态** 阶段 10 开发进行中。业务日、72 小时来源重读、差异审批角色、账户只读边界和开发负载目标已记录于 ADR-0025。OceanBase V10、schema 隔离、运行时 Knife4j 文档和 600 条报表并行读取已验证
- **日期** 2026-12-17
- **实施计划** [phase10-plan.md](phase10-plan.md)
- **阶段定义** [开发阶段规划](../docs/开发阶段规划.md)

本清单仅跟踪阶段 10 开发。清结算当前已有的支付宝账单导入/匹配能力作为实现基线，不表示阶段 10 已完成。用户已确认支付宝沙箱按默认设置仅提供空账单，真实非空官方账单不属于当前沙箱可取得的开发输入。本清单改用确定性合成数据验证逐笔和汇总场景，真实渠道逐笔匹配仅保留为生产验证证据。

业务日、来源重读、审批和账户权限规则见 [ADR-0025](../docs/adr/0025-phase10-business-day-review-and-account-posting.md)。

## 启动基线

- [x] 已阅读仓库规范、项目说明相关分层/DTO/数据库/测试/API 文档要求和阶段 10 定义。
- [x] 已核对阶段 8/9 任务文档、清结算服务现有迁移、API、实现与测试。
- [x] 已确认账户/交易现有契约以按业务 ID 查询为主，阶段 10 范围查询需要通过服务 API 增补。
- [x] 已检查 Git 工作区并保留已有变更。
- [x] 在当前开发 OceanBase 中验证清结算 V10 迁移成功，app/migrator 账号访问自有 schema 正常，访问账户 schema 被拒绝。当前开发实例按用户授权强制重部署。
- [x] 整理来源、稳定业务 ID、字段语义和数据所有权映射表，包括快照完成水位、支付 API 当前边界及迟到数据待决项。详见 [阶段 10 来源与业务身份映射](phase10-source-mapping.md)。

**首个实现切片验证（2026-12-16）**  `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 全仓 20 个模块通过，803 项测试，失败 0、错误 0、跳过 48。account/transaction 快照 H2 集成迁移、Feign query 参数 URL 序列化、权限与运行时文档测试通过，清结算服务 18 项测试全通过。`git diff --check` 通过。Compose YAML 使用临时环境占位值通过 `docker compose config --quiet`。

**水位契约增量验证（2026-12-16）**  固定水位分页后重新运行全仓 `clean verify`，20 个模块通过，803 项测试，失败 0、错误 0、跳过 48。账户和交易 H2 集成测试验证续页沿用 `snapshotAt` 且排除水位之后写入的记录，两个 API 的 Feign URL 测试验证水位参数序列化。stateless Docker Compose 运行中通过 Gateway 获取账户/交易 OpenAPI，确认参数和响应包含新水位字段；Gateway `/doc.html` 与 Knife4j 容器 `/doc.html` 返回 HTTP 200。本轮 Docker 应用使用 stateless 数据库配置。

**支付来源水位增量验证（2026-12-16）**  支付/退款无分页列表契约已统一替换为稳定 `paymentId` 游标及 `snapshotAt`、`completeThrough`、`complete` 分页契约，清结算续读固定水位各页。支付 API query URL、支付服务 H2 迁移/分页/水位/退款过滤、授权 scope/caller 和运行时 OpenAPI 测试通过。account、transaction、payment 三个 API 模块及其服务和 clearing 共 11 个 Reactor 模块定向测试通过。支付 V5 索引迁移尚未在 OceanBase 上验证，因本地 OceanBase 旧数据卷进程重启后仍在初始化。支付来源持久化当前状态而非历史版本，业务迟到和结案规则保持待决。

**清结算导入范围封存增量（2026-12-16）**  清结算 V4 将固定 `[from,to)` 纳入导入身份并增加来源水位/完成状态/条目数/内容 SHA-256 manifest。注册范围变更被拒绝，文件处理不再接收第二组时间参数；完整来源读取、匹配明细、manifest 和导入终态在同一事务提交。不完整 payment 水位验证未提交匹配或 manifest。H2 V3→V4 升级测试保留既有规则版本、导入记录和差异行，旧已完成记录仍按既有结果响应。清结算 Springdoc 核验封存范围和处理接口参数，`serviceBearer` 鉴权标注通过。清结算服务 24 项定向测试全通过。V4 和支付 V5 尚未在 OceanBase 验证。

**资金操作关联增量（2026-12-16）**  清结算差异行现在保存支付成功的账户入账 `operationId`，并通过 `refundId` 派生的冲正 `operationId` 关联退款；Alipay 匹配、V5 保留旧差异迁移测试覆盖该身份。清结算 V5 只增列并建索引，不回写旧差异。

**全仓验证（2026-12-16）**  `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 全部 20 个模块成功，817 项测试失败 0、错误 0、跳过 48 项。Compose YAML `config --quiet` 和 `git diff --check` 通过。

**资金操作关联与回归补测（2026-12-16）**  支付账单匹配记录保留 payment `operationId` 和退款冲正 `operationId`，清结算 V5 添加检索索引。V3→最新迁移测试确认旧差异证据保留且关联 ID 为空。全仓验证后补充的支付状态不符、退款迟到分类单测通过，4 项 matcher 用例通过。该新增单测未包含在上方 817 项全仓统计中。

**Docker 实际验证（2026-12-16）**  复用既有 OceanBase 数据卷启动集群，未执行清理、强制覆盖或删除卷。账户 V5、交易 V14 和清结算 V3 Flyway 记录成功，app 账号可读自有 schema，跨服务 schema 读取被拒绝。临时 OIDC mock 为 `onecard-clearing-to-account` 和 `onecard-clearing-to-transaction` 签发目标 audience，清结算容器实际分页读取账户和交易数据并完成两次游标续读。Gateway `/openapi/account/v3/api-docs`、`/openapi/transaction/v3/api-docs` 均包含新增路径和 bearer scheme，Knife4j 8 个服务分组配置正常。正式 Keycloak、正式凭据和生产环境高水位仍待验证。

**Docker 运行时文档核验（2026-12-16）**  在 stateless Compose 中启用 payment/clearing 开发 API 后，Gateway 聚合文档展示 payment `snapshotAt`、固定水位分页字段、导入注册 `from/to` 和两个接口的 serviceBearer；clearing 上传处理只有 `importId` 路径参数，时间范围不再重复传入。Gateway 与 Knife4j `/doc.html` 均 HTTP 200。清结算 V4/V5 和支付 V5 数据迁移未通过 OceanBase 复验，因为该容器仍报告 `Server is initializing`，本轮业务容器使用 stateless 数据库配置。

**交易与账户账本接入（2026-12-17）**  非空支付宝导入在处理事务中续读完整交易和账户分页快照，持久化 TRANSACTION/ACCOUNT 来源摘要及稳定身份差异；重试时从清结算自有表读取已保存结果，不再次调用来源服务。渠道账单差异数与交易/账本来源差异数分开返回，任一来源差异使状态进入 `MANUAL_REVIEW`。游标按数据库字符序校验，并拒绝 `completeThrough` 未覆盖范围终点的来源。清结算 `clean test` 33 项通过，失败/错误/跳过均为 0；V3→最新版本 H2 迁移测试验证保留历史证据并对新来源摘要/差异 mapper 执行写入和重读。全仓 `clean verify` 20 个模块通过，826 项测试失败/错误为 0、跳过 48。Docker 中临时启用 clearing dev API 后，Gateway 聚合文档包含 2 个清结算路径，`ReconciliationProcessVO` 展示 `sourceDifferenceCount` 和 `sourceDifferences`；Gateway 与 Knife4j 均 HTTP 200。随后恢复原有 dev 文档关闭配置，清结算容器健康。OceanBase 仍 unhealthy，本次没有声称 V6 已在 OceanBase 验证。

**账户单边流水分类（2026-12-17）**  matcher 按服务契约所有权检测无交易的扣款/预留结清流水，以及无支付/退款来源的支付入账/冲正流水。支付 operationId 和交易已记录的 journalId 优先消歧，未匹配 journal 也会校验借贷平衡，预留创建/释放不按消费缺失处理。4 个 matcher 测试和 35 项 clearing clean test 通过，失败/错误/跳过为 0。Docker 清结算镜像重建后服务健康，dev 文档开关仍为关闭。未覆盖退款 journal 缺失的反向检查、超时转离线完整状态矩阵、迟到和跨日重读规则。

**支付/退款与账户三方核对（2026-12-17）**  支付来源 DTO 增加账户 ID 和币种，matcher 按支付操作身份核对 payment credit、交易 credit 和账户 journal，并按退款冲正操作身份核对账户 reversal journal；缺 journal、缺交易、金额/币种/账户/journal 不符进入来源差异。V7 统一来源金额与 journal 列名，V3→V6→V7 H2 迁移测试验证旧证据保留。支付 adapter 运行时文档核验新 DTO 字段，清结算全量受影响模块测试通过。当前全仓验证和 Docker Gateway 重新聚合字段仍待执行。

**支付退款与账户 journal 增量验证（2026-12-17）**  全仓 `clean verify` 20 个模块通过，831 项测试失败/错误为 0、跳过 48。Gateway 聚合 payment `PaymentReconciliationSnapshotVO` 新增 `accountId`（uuid）和 `currency`（CNY）；clearing `ReconciliationSourceDifferenceVO` 使用统一的 `sourceJournalId/sourceAmount`，处理响应包含来源差异列表和计数。Gateway 与 Knife4j HTTP 200，payment/clearing 容器健康。payment API 恢复为开启，clearing dev API 恢复为关闭。V7 OceanBase 迁移未验证，因为本地 OceanBase unhealthy。

**支付/退款账户关联补测（2026-12-17）**  清结算再运行 `clean test`，39 项通过、0 失败/错误/跳过；8 项 matcher 覆盖未知充值状态、支付入账缺少账户 journal、退款冲正缺失/金额/原支付 operation 不符、范围外 payment 和旧 V6 差异升级。更新容器健康，payment API=true、clearing API=false，OceanBase 保持 unhealthy。

**终端预留释放关联（2026-12-17）**  交易来源 DTO 增加确定性预留释放 `operationId`。清结算按释放 operation 核对已出现的预留释放 journal 金额/币种/账户/平衡，并分类无交易关联的 `offline-reconcile:` journal。Matcher 覆盖拒绝重放后的正常释放、错金额和孤立释放。交易来源集成测试验证 `reservationReleaseOperationId` 与服务恢复流程生成规则一致。全仓 API 变更验证待执行。

**终端预留释放全仓验证（2026-12-17）**  全仓 `clean verify` 20 个模块、833 项测试通过，失败/错误为 0，跳过 48。交易快照集成测试 4 项全通过，清结算 matcher 9 项全通过。Gateway/Knife4j 运行时文档确认交易快照包含 `reservationReleaseOperationId`。transaction API=true、payment API=true、clearing API=false，三个服务健康。

**统一差异分页查询实现与全仓验证（2026-12-17）**  清结算新增统一 GET 差异分页，涵盖账单行和交易/账户证据，稳定游标 `(differenceId, recordType)`，最多 500 行。V8 为两类差异加分页索引，H2 V3→V8 测试确认历史证据保留且跨两张差异表翻页无重复或遗漏。读取权限独立 read scope/client allowlist。服务内部展示模型归 clearing-service，清结算服务移除无用 clearing-api 模块依赖，Payment 调用清结算的 Feign 契约仍留在 API 模块。全仓 `clean verify` 20 模块，836 测试失败/错误 0、跳过 48。Docker Gateway/Knife4j 实际确认统一路径、三个游标/页大小参数、完整差异响应字段和 serviceBearer；容器启用 API 仅为文档核验，读客户端 allowlist 为空，随后恢复 clearing API false。transaction/payment API=true，三服务健康。

**只读批次报表增量（2026-12-17）**  清结算新增按登记时间、渠道、批次状态和差异代码筛选的只读分页报表，返回账单和来源差异类别计数。分页游标为 `(registeredAt, importId)`，响应中的 `registeredAtCutoff` 固定查询链路的 `create_time` 上界。V9 新增分页索引，Mapper 集成测试覆盖筛选、同时间戳续页及跨差异表类别汇总；Service 覆盖合计和游标/时间范围校验。全仓 `clean verify` 20 模块通过，840 项测试失败/错误 0、跳过 48。Docker Gateway 聚合文档展示报表路径、9 个查询参数、响应字段和 serviceBearer，Knife4j HTTP 200。核验后恢复 clearing API false，read client allowlist 为空。报表只访问清结算自有库。固定的登记时间上界不是数据库提交水位，晚提交的既有登记行可能在后续页出现；批次状态可能跨分页变化。项目尚未确认业务日，当前不把登记时间或来源范围称为业务日。OceanBase unhealthy，V9 未在 OceanBase 验证，且报表并发性能与在线影响未压测。

**交易终态及跨日身份补测（2026-12-17）**  matcher 测试确认在线扣款结果未知时只保留非终态差异，不误报缺账本，确定拒绝不要求扣款 journal。离线交易与后续日期的预留结清 journal 按 journalId 关联，拒绝重放释放按确定性 operationId 关联。来源 manifest 测试验证交易 1 条、账户 0 条的摘要计数以及完整输入 JSON 的 SHA-256。清结算及依赖的 49 项测试通过，失败/错误/跳过均为 0。该测试仅证明输入快照包含双方证据时的身份匹配，不证明迟到来源在封存批次后自动重读。完整在线超时/终端切换端到端场景及业务迟到重读策略仍待完成。

**支付宝沙箱账单范围确认（2026-12-17）**  用户确认当前支付宝沙箱按默认配置只返回空账单，非空官方账单不能作为本地开发输入。本阶段用确定性合成明细继续做逐笔和汇总测试，真实账单证据移入阶段生产验证，不再列为阶段10开发待办。

**来源续页和不完整输入回归（2026-12-17）**  Reader 测试捕获 account `(createdAt,journalId)` 和 transaction `(createdAt,operationId,recordType)` 的实际续页请求，确认续页复用第一页 snapshotAt、completeThrough 范围及稳定游标。另验证 payment 来源完整而交易来源不完整时，导入仍为 `REGISTERED`，账单匹配行和 payment manifest 均不落库。清结算及依赖 56 项测试通过，失败/错误/跳过均为 0。

**在线未知结果与离线重放关联补测（2026-12-17）**  清结算 matcher 现覆盖相同 operationId 同时出现在 `DEBIT_UNKNOWN` 在线扣款和 `ONLINE_PENDING` 离线对账记录中的情形，两类证据都保留非终态差异，不误报缺账本。在线结果最终为 `COMPLETED` 且 offline review 为 `RECONCILED` 时，通过同一 journalId 核对后无差异。清结算及依赖 57 项测试通过，失败/错误/跳过均为 0。此单测覆盖关联规则，不替代交易/设备/账户端到端故障切换和账务状态恢复验证。

**来源失败保持导入可重试（2026-12-17）**  支付来源返回不可用错误和交易来源返回 incomplete 两种情形下，集成测试均确认账单匹配、manifest 和导入终态不落库，批次保持 `REGISTERED`。同一封存文件可在来源恢复后重试。清结算及依赖 58 项测试通过，失败/错误/跳过均为 0。

**账户来源完整性与跨页水位回归（2026-12-17）**  额外覆盖 account 来源 `complete=false` 或 `completeThrough<to`，以及 transaction 后续页 snapshotAt 改变的拒绝路径；Reader 不返回部分快照。清结算及依赖 60 项测试通过，失败/错误/跳过均为 0。

**阶段10全仓当前基线（2026-12-17）**  Maven Wrapper `clean verify` 20 个模块全部成功，855 项测试失败/错误为 0、跳过 48。清结算服务 61 项测试全部通过。该基线包括来源不可用、分页游标/水位变化拒绝、不完整输入回滚、在线未知与离线重放关联、统一差异与只读报表、指标刷新及安全文档测试。未覆盖 OceanBase V9 实测、生产业务规则和获批规模验证。

**沙箱输入范围与全仓最新验证（2026-12-17）**  用户确认支付宝沙箱按默认配置仅返回空账单，因此非空官方账单逐笔匹配从开发项移为生产验证证据。清结算补测 account/transaction 实际复合游标续页及水位固定，并验证支付来源完整、交易来源 incomplete 时不落账单匹配和 manifest；覆盖 online `DEBIT_UNKNOWN` 与 offline `ONLINE_PENDING` 同 operationId 及两者最终按 journalId 收敛。全仓 `clean verify` 20 个模块通过，851 项测试失败/错误 0、跳过 48。此验证不含 OceanBase V9 或生产业务规则/规模门槛。

**导入事务中断重试补测（2026-12-17）**  在账单匹配行和 payment manifest 写入后、导入终态更新时注入异常。H2 验证整笔事务回滚，导入仍为 `REGISTERED` 且无差异/manifest；用同一摘要和封存范围重试会重新读取来源并只提交一份结果。清结算及依赖 50 项测试通过，失败/错误/跳过均为 0。这证明从已封存输入重跑的原子收敛，不代表持久游标或跨服务完整 payload 已存储。

**清结算指标抓取与告警恢复（2026-12-17）**  首次实测发现旧 pending-import gauge 在 Prometheus scrape 时同步查询 clearing DB，OceanBase 不可用时抓取超 5 秒并在 GreptimeDB 显示 `up=0`。现已改为定时刷新内存缓存，scrape 不访问数据库；新增刷新开关和最近成功时间指标、告警规则、仪表盘面板及运行说明。公共指标白名单已放行这三个清结算指标。全仓 `clean verify` 20 模块通过，847 项测试失败/错误 0、跳过 48。stateless Docker 中验证抓取成功并查询到 3 个指标。通过 N9E service API 将仓库内 3 条相关告警规则写入本地规则库，均无通知渠道；临时启用 metric refresh 后，刷新失败规则实际触发并写入 `alert_cur_event`，恢复关闭 refresh 后历史状态变为 `is_recovered=1`、当前事件归零。之后恢复 clearing API false、read client allowlist 空、stateless DB false，并恢复 N9E 原配置。N9E 数据库的告警记录只存在本地运行环境，规则定义以仓库 JSON 为准。

**OceanBase V9 验证状态（2026-12-17）**  Docker 日志确认 OBD-1002/OBD-1027，已有 `/root/ob/observer` 非空且当前卷占用约 12 GB。启动脚本复用已配置的 obcluster 并尝试 `obd cluster start`，仍未恢复。`obclient` 返回 `Server is initializing`。OBD 给出的强制部署路径会清空该目录。本轮保留数据卷，没有执行强制部署或重置。Docker 检查显示清结算容器 `healthy` 但 `CLEARING_DB_ENABLED=false`，这是 stateless 运行态，不构成数据库验证。V9 仅通过 H2 迁移测试，OceanBase 迁移和权限验证未完成。

**阶段10当前全仓复验（2026-12-17）**  `./mvnw.cmd --batch-mode --no-transfer-progress clean verify` 全部 20 个模块成功，855 项测试失败/错误 0、跳过 48。清结算服务 61 项测试全通过。结果不包含 Docker/OceanBase V9 迁移、获批数据量下报表并发性能或业务规则待决项的验证。

## 工作项 0 | 阶段准入和工作区基线

- [x] 阅读阶段规划和项目说明中与清结算有关的规则。
- [x] 盘点现有支付宝导入、摘要校验、规则版本和匹配测试。
- [x] 确认清结算 schema 应用账号和迁移账号只访问自有 schema，跨 schema 查询被拒绝。当前开发环境已实测。
- [x] 重部署后的 OceanBase `onecard` tenant 正常，清结算 Flyway V10 成功且服务健康。
- [x] 确认清结算仍只通过服务契约读取来源，没有跨服务 schema 依赖。
- [x] 补齐来源/业务 ID/状态所有权/责任矩阵及未验证环境项，详见[阶段 10 来源与业务身份映射](phase10-source-mapping.md)。

**验证方式**

- `git status --short`、代码与文档盘点、清结算模块测试。
- Docker/OceanBase 账号权限、迁移、重启和失败恢复记录。

**开发环境复验（2026-12-17）**  用户明确允许开发环境强制部署后恢复单节点 OceanBase `obcluster` 和 `onecard` tenant。清结算 app/migrator 账号 grants 只包含 `onecard_clearing`，两账号读取 `onecard_account` 均被拒绝。V10 最初因唯一约束删除使用 `DROP CONSTRAINT` 未能应用，数据库无导入数据且没有发生其他 DDL 变更；调整为兼容 OceanBase/MySQL 的 `DROP INDEX` 后，清理该次失败的 Flyway 历史记录并重试。应用自动执行 V10，数据库版本为 10，service health 为 healthy，业务日/修订列、复核审计表和唯一约束已确认。部分 DDL 中断注入仍待执行。

**依赖**  无。**规模**  小。

## 工作项 1 | 业务日、账务含义和操作权限决策

- [x] 冻结上海自然日、00:00 切账、半开时间区间、来源时间口径和 72 小时重读窗口。
- [x] 冻结 CNY 精确匹配/零容差和手续费留证，不以业务日推导支付宝商户结算账期。
- [x] 定义新 import revision 和 supersedes 链，旧来源水位和差异保持不变。
- [x] 定义 reviewer/approver 角色、不同 JWT subject、角色/scope/client allowlist 和审批审计。
- [x] ADR-0025 确认支付宝商户结算由支付宝负责，清结算不创建客户资金写入。

**验证方式**

- ADR 评审和覆盖基准交易、退款、晚到回调、补传、重复、错金额及跨日的规则示例。
- 账户安全测试拒绝 clearing client 的 credit 和 reversal scope。

**依赖**  工作项 0。**规模**  中。

## 工作项 2 | 来源快照与服务间查询契约

- [x] 在 `onecard-account-api` 为账户账本定义半开时间范围、稳定 `(created_at, journal_id)` 游标、响应快照和最多 31 天/500 条分页范围。
- [x] 账户服务通过只读重复读事务查询 journal 及分录行，按 `(created_at, journal_id)` 排序并添加 V5 联合索引迁移。
- [x] 账户快照接口使用专用 `onecard.account.reconciliation.read` scope 和 `onecard-clearing-to-account` caller allowlist。
- [x] 账户 Feign fallback 返回 `ACCOUNT_UNAVAILABLE`，不把不可用映射为空结果。
- [x] 在 `onecard-transaction-api` 定义扣款、充值、终端补传三类分页快照和 `(created_at, operation_id, record_type)` 游标。
- [x] 交易服务以 `create_time` 范围查询，额外返回业务 `occurredAt`、终端 local sequence、reservation 与 inbox message ID，添加 V14 索引迁移。
- [x] 交易快照接口使用专用 `onecard.transaction.reconciliation.read` scope/caller allowlist，fallback 返回 `TRANSACTION_UNAVAILABLE`。
- [x] account、transaction 两个 API 的 SpringQueryMap 实际 HTTP 序列化测试通过，运行时 Springdoc 参数/权限语义测试通过。
- [x] 清结算增加 account/transaction API 依赖、服务身份 registration 和来源读取 wrapper。来源不可用时抛统一业务异常，完整空页正常返回。
- [x] 确认支付/退款当前状态快照不提供历史版本或提交安全水位。使用 72 小时内重新读取完整业务日范围作为迟到闭环，晚于窗口的证据转人工跟进。规则见 ADR-0025。
- [x] 账户/交易分页增加固定 `snapshotAt` 创建时间上界、`completeThrough` 和独立 `complete` 标记；后续游标页沿用水位，集成测试验证晚于水位写入的数据不会混入当前分页。
- [x] 文档明确 `complete` 只描述来源查询水位覆盖区间终点，不能证明较早记录已经提交。迟到数据通过 ADR-0025 定义的新修订重读覆盖。
- [x] 支付/退款快照替换为与账户、交易一致的分页水位契约，清结算按固定水位读取所有页面。支付状态未保留历史版本，迟到读取使用 72 小时修订重读。
- [x] payment 快照返回 `accountId`/currency，服务运行时文档包含三方匹配需要的来源字段。
- [x] 在 Docker/OceanBase 验证账户 V5 和交易 V14 迁移、应用账号授权与重启行为。
- [x] 使用本机临时 OIDC mock 验证两个 read-only client scope/audience/caller，执行 clearing 到账户/交易的真实分页和游标续读。正式 Keycloak 仍待配置验证。
- [x] 通过 Gateway 聚合 OpenAPI 核验 account/transaction 新增路径和 bearer scheme，Knife4j 分组配置包含 8 个服务。

**验证方式**

- DTO/VO 单测、WireMock 或 MockWebServer 请求/超时/fallback 测试、调用方编译。
- 分页完整性、水位、空结果和部分结果契约测试。
- account/transaction API Feign query URL 测试、fallback 测试、分页/分录集成测试、scope/caller 权限和 Springdoc 运行时文档测试均已通过。
- 清结算服务完整 `clean test` 通过，18 项测试，0 失败/错误/跳过。
- Maven Wrapper 全仓 `clean verify`。

**依赖**  工作项 1。**规模**  大。

## 工作项 3 | 清结算批次和差异持久化模型

- [x] V4 保存账单导入固定 `[from,to)` 并新增来源水位/完整状态/条目数/摘要表。完整 payment 来源快照摘要与匹配明细、导入终态在同一事务提交。
- [x] 相同导入身份的范围参与幂等冲突校验。既有批次、摘要唯一约束和差异索引继续生效。
- [x] 迁移升级测试在 V3 已有导入和差异数据后执行 V4，旧行、ruleVersion、差异和摘要保持不变，旧导入范围保留 null。
- [x] 以现有 `reconciliation_import` 作为批次与规则版本记录，V10 增加业务日修订链唯一约束和差异复核/审批审计表。账户记账采用只读核对，不建立清结算账户提交状态。
- [ ] 验证清结算应用账号仅访问自有 schema，迁移账号与运行身份隔离。
- [x] 运行 database-fail-closed-smoke.ps1，确认账户、交易、清结算服务启用 Flyway 且数据库不可达时均以退出码 1 停止，日志识别到数据库/Flyway 连接故障。
- [ ] 在 OceanBase 中注入部分 DDL 迁移中断，按恢复步骤修复并验证服务保持未就绪直到迁移完成。

**验证方式**

- H2 空库、升级、重复迁移、约束与失败恢复测试。
- Docker/OceanBase 清结算 schema 迁移、权限隔离、重启和失败关闭集成验证。

**依赖**  工作项 1、2。**规模**  大。

## 工作项 4 | 可恢复批次编排和输入封存

- [x] 使用上海自然日注册批次，状态与差异复核审计按 ADR-0025 执行。
- [x] 支付宝导入注册时封存来源范围。完整支付读取保存 `snapshotAt`、`completeThrough`、条目数和内容 SHA-256；提交不完整来源时不写匹配、manifest 或导入终态。
- [x] 同一批次/账单身份重试时要求文件引用、摘要、行数和时间范围一致，已完成批次处理重试返回既有结果。
- [x] H2 故障注入验证终态提交失败会回滚差异行和来源 manifest，同一封存输入重试后只提交一份结果。
- [x] 支付源不可用或交易来源不完整时保持 `REGISTERED`，不提交已读 payment 匹配行、manifest 或终态，来源恢复后可用同一封存文件重试。
- [ ] 当前完整来源读取及匹配在单次事务中提交。中断后使用同一封存输入从第一页重试，尚未持久化逐页游标以支持断点续读。
- [x] 业务日内 72 小时允许通过新 import revision 重读 payment/account/transaction 完整来源，保存新的 source manifest 并关联前序批次。规则版本仍由导入记录单独持久化。
- [x] 不完整支付水位拒绝匹配结案并保留 REGISTERED 状态；扩展到所有来源和中断恢复仍待完成。

**验证方式**

- 分页、重复执行、输入冲突、来源失败、完整零行、部分结果和服务中断恢复测试。
- 并发建批、事务回滚及批次唯一约束集成测试。

**依赖**  工作项 2、3。**规模**  大。

## 工作项 5 | 渠道支付与退款对账

- [x] 支付分页快照按封存范围和固定水位纳入支付宝账单导入匹配，并持久化来源摘要。
- [x] 用合成测试覆盖交易/退款匹配、重复、缺失、错金额、支付状态不符、退款迟到、未知业务类型和无法匹配。
- [x] 保留源文件对象引用、SHA-256、解析行数、匹配规则版本和 payment 来源快照摘要。
- [x] 空模板维持 `EMPTY_TEMPLATE`，空账单不被认定为匹配成功。
- [x] 微信支付、银联和其他未确认渠道仍不能注册导入。
- [x] 确认支付宝沙箱默认仅返回空账单，逐笔和汇总开发验证使用合成数据；真实官方非空账单匹配留作生产验证。

**验证方式**

- 清结算 parser/matcher/import 测试及批次重跑测试。
- 对每笔交易/退款和批次总额做独立断言。
- 真实账单证据单独登记，不以合成数据替代。

**依赖**  工作项 3、4。**规模**  中。

## 工作项 6 | 交易、账户账本与终端补传对账

- [x] 支付账单匹配结果保存支付入账 `operationId` 和退款冲正 `operationId`，为关联账户 journal 保留稳定身份。
- [x] 通过 account/transaction API 分页读取完整来源，固定水位并拒绝跨页水位变化或 incomplete 来源。
- [x] 按 operationId、journalId、终端 `(tenantId,terminalId,localSequence)`、messageId 关联交易、终端补传与账户 journal，离线证据支持 journalId 关联。
- [x] V6 保存稳定差异身份，分类缺失 journal、离线缺失、金额/币种不符、journal ID 不符、终端/消息重复、账本不平和非终态。
- [x] 差异重跑使用导入和差异唯一约束，已有差异不重复读取来源或插入。
- [x] 将交易/账户来源摘要与差异纳入非空账单导入事务，重试返回已持久化差异；来源差异独立计数并触发人工复核。
- [x] 识别交易缺失的账户扣款/预留结清，以及支付快照缺失的支付入账/退款冲正；通过支付操作 ID 和交易 journal ID 关联已有证据。
- [x] 支付成功入账与退款冲正按 payment/refund operationId 核对账户 journal，覆盖缺少来源、缺少交易、缺少冲正 journal 及金额/币种/账户/journal ID 不符。
- [x] 通过交易来源契约公开离线预留释放 operationId，清结算校验释放流水及孤立释放。
- [x] matcher 区分在线扣款结果未知和确定拒绝，验证只有结果未知保留非终态差异，拒绝不要求扣款 journal。
- [x] matcher 按 journalId 关联跨记录日期的离线预留结清，并按确定性 operationId 关联拒绝重放释放。
- [x] 清结算来源 Reader 续页透传 account/transaction 稳定复合游标并复用首屏水位。
- [x] 交易来源 incomplete 时不提交 payment 匹配、manifest 和批次终态。
- [x] account 来源 incomplete 和 transaction 跨页水位变化均拒绝返回部分快照。
- [x] 覆盖在线超时后复用同一 operationId/messageId 转离线并以同一 journalId 收敛。引用阶段 6 跨设备服务/RocketMQ/账户联测，并新增 H2 真实 mapper/service 集成测试。测试验证 DEBIT_UNKNOWN 下保持 ONLINE_PENDING，不重复建交易或释放预留，账户确认后完成原扣款、幂等释放原预留并转为 RECONCILED。
- [x] 对完整 payment/account/transaction 来源快照保存条数和 SHA-256；分别核对账单行总数、匹配/账单差异计数和来源差异计数，报表按来源类别汇总。
- [x] 定义业务日终点后 72 小时来源重读窗口。新修订重读完整来源并保留原版差异、水位及审计，不更新封存批次。
- [x] 来源不完整时不生成交易到账本差异。

**验证方式**

- 合成端到端场景和契约测试。
- 对账明细、稳定身份、账本分录与汇总金额交叉核对。
- 确认清结算测试没有访问账户、交易或设备 schema。

**依赖**  工作项 2、4。**规模**  大。

## 工作项 7 | 差异查询、人工复核与双人审批

- [x] 账单行与交易/账户来源证据合成统一 `ReconciliationDifferenceVO`，包括稳定 `differenceId`、来源类型和证据字段。
- [x] 按导入查询统一差异，用 `(differenceId, recordType)` 稳定续页，页大小限制为 1..500。
- [x] 独立 read scope 和 allowlist 保护差异查询。未配置 read client 时没有客户端可访问该读路由。
- [x] 通过 Controller 权限测试及 Springdoc 测试确认路径、分页游标、响应和 bearer；V3→V8 H2 迁移/分页测试覆盖账单及来源差异。
- [x] 实现差异接受/跟进建议、批准/拒绝及审计记录。
- [x] 配置 `onecard-auditor` reviewer、`onecard-admin` approver、独立 client/scope 和 JWT subject 分离。
- [x] 覆盖同一请求幂等、双人分离、拒绝后新轮次、批准后终结、批次状态和差异身份检查。
- [x] 为统一差异查询新增 clearing-service DTO/VO 与 Controller，不暴露实体或其他服务契约。
- [x] 更新 Springdoc/Knife4j 运行时差异分页接口和只读权限文档。

**验证方式**

- Service 正常/边界/异常测试，Controller 参数/统一错误/鉴权测试。
- 越权、重复审批、同一操作者审批、自身复核、并发和审计测试。
- Knife4j 开发环境核验，生产配置关闭文档端点。

**依赖**  工作项 1、3、5、6。**规模**  大。

## 工作项 8 | 已有账户记账流程与清结算审批边界

- [x] 清结算只读账户快照。客户消费由交易流程提交，充值/退款冲正由支付适配流程提交，商户结算留在支付宝侧。
- [x] reviewer/approver 只接受差异或转入跟进，不获得账户资金写入 scope。
- [x] 没有清结算账户写入 Feign 或绕过服务 API 的数据库代码。

**验证方式**

- 账户 Feign 降级/超时 WireMock 测试。
- 隔离账户/清结算集成测试验证重试无重复余额或分录副作用。
- 检查事务、并发、锁顺序及 outbox/事件行为。

**依赖**  工作项 2、3、7。**规模**  大。

## 工作项 9 | 清分结果与外部结算状态

- [x] 支付宝商户结算由支付宝负责，不转记 OneCard 客户账户。
- [x] 交易扣款、支付充值和退款冲正分别沿用各自既有账户 operationId 和 journal。
- [x] 清结算审批结果不创建新的资金 operation，批次仍通过现有账户 journal 快照逐笔核对。

**验证方式**

- 覆盖合法、重复、金额冲突、超时未知、账户拒绝和恢复场景。
- 端到端核对批次、账户 operation、journal 与汇总。
- Knife4j 核验相关运行时接口。

**依赖**  工作项 1、2、3、7、8。**规模**  大。

## 工作项 10 | 只读报表与运行支持

- [x] 提供按业务日、登记时间范围、渠道、差异类别和批次状态查询的稳定分页。
- [x] 记录当前报表读取清结算自有业务库，不使用副本、仓库或投影。固定登记时间上界不是数据库提交水位，批次状态可以在分页请求之间变化。
- [x] 报表代码只访问清结算自有表，使用 `(registeredAt, importId)` keyset 分页和 1..100 页大小。
- [x] 在 600 条合成批次上执行 8 个并行报表读取者，每个读取者完整遍历 6 页并重复 5 次。共 40 次完整遍历、240 个页面请求、24,000 条读取，p95=196.48 ms，HTTP 错误率 0%。本次没有与批次写入并行。
- [ ] 在批次写入并行时复跑报表，确认数据库、批次和在线交易影响。
- [x] 通过 Gateway 聚合 Springdoc/Knife4j 核验路径、参数、响应及 serviceBearer。读取路由使用独立 read scope/client allowlist，dev 默认 API 关闭，prod Springdoc 关闭。
- [x] 核对现有 Categraf 清结算 Prometheus 抓取项及 N9E pending-reconciliation 告警配置。当前没有新增报表专属指标，也没有未获批阈值的性能告警。
- [x] 将 pending-import 指标改为 15 秒后台缓存刷新，scrape 不直接访问数据库，并暴露 refresh-enabled/last-success 指标。
- [x] 新增清结算指标刷新陈旧告警和运行看板，已导入本地 N9E 验证且通知渠道为空；模拟刷新失败时实际触发，恢复后关闭当前事件。
- [x] Docker/GreptimeDB 核验 stateless 配置下清结算 scrape 为 up=1 且三个指标已摄取。正常 DB 数据刷新仍需在 OceanBase 恢复后验证。

**验证方式**

- 报表汇总与批次明细交叉核对、分页与权限测试。
- 报表并行负载下的数据库、批次和在线服务影响测试。
- Knife4j 开发配置核验和生产端点关闭核验。

**依赖**  工作项 3、4、5、6、7。**规模**  中。

## 工作项 11 | 故障恢复、性能门禁和退出评审

- [ ] 覆盖阶段规划要求的基准交易、退款、离线补传、晚到回调、重复/缺失/错金额、跨日、人工处理和批次中断重跑。
- [ ] 在批准的最大日量与补传积压下运行完整批次，并并行运行报表。
- [ ] 记录完成窗口、读取量、索引/分区表现、差异率、峰值内存、资源隔离和在线影响。
- [ ] 完成批次/规则版本/输入可追溯和无重复资金副作用的退出证据。
- [ ] 逐项列出尚未获得的真实账单、合同、审批或生产规模证据。
- [x] 运行受影响模块与全仓 Maven Wrapper 测试、Knife4j 冒烟和 `git diff --check`。本轮 `clean verify` 为 20 模块、863 项测试，失败/错误 0、跳过 48。

**验证方式**

- 可复现批次与故障注入记录，包含数据量、配置、耗时、资源、差异和恢复结果。
- 全仓 `./mvnw.cmd --batch-mode --no-transfer-progress clean verify`。
- 最终检查 Git 变更范围、迁移脚本、API 文档、安全和未验证项。

**依赖**  工作项 4 至 10。**规模**  大。

## 阶段待定输入

- [ ] 支付宝非空官方账单和生产渠道结算合同证据。开发中使用合成数据，金额容差为零，CNY 精确匹配。
- [ ] 生产日交易量、离线积压量及生产性能 SLO。当前开发门槛为 600 条/10 分钟，不能替代生产容量验收。
- [ ] 生产 OceanBase 部分 DDL 中断恢复验证。开发 schema V10 和账号权限已通过。
- [ ] 非空官方账单真实逐笔匹配证据。

**在线超时转离线恢复集成回归（2026-12-17）**  DeviceConsumptionEventHandlerTest 使用完整 H2 V14 schema、真实 inbox/debit/offline mapper 和服务，先模拟在线账户命令超时进入 DEBIT_UNKNOWN，再以同 messageId 和请求摘要将 inbox 升级为 OFFLINE。离线对账保持 ONLINE_PENDING 且未释放预留。账户随后返回原操作的 POSTED journal，交易状态机确认完成，离线复核只用确定性释放 operationId 释放剩余预留并转为 RECONCILED。交易服务定向测试 13 项通过，失败/错误/跳过均为 0。远程账户和风险调用使用 mock。真实跨服务链路证据仍引用阶段 6 联测，迟到来源重读仍未解决。

**账单和来源差异汇总交叉校验（2026-12-17）**  新增清结算服务集成测试，在同一批次同时产生 provider trade number 差异和离线账户 journal 差异。校验账单行数等于匹配数与账单差异数之和，账单差异和来源差异分别与响应明细数量一致，批次状态为 MANUAL_REVIEW，数据库保留账单差异计数。AlipayTradeBillReconciliationServiceTest 11 项通过，失败/错误/跳过均为 0。该结果不定义迟到来源重读窗口。

**阶段10本轮最终全仓验证（2026-12-17）**  Maven Wrapper `clean verify` 的 20 个模块全部通过，855 项测试失败/错误为 0、跳过 48。清结算服务 61 项测试全通过。跳过项含环境门控测试。当前 OceanBase 容器不健康，故不构成 OceanBase 迁移/权限验证证据。stateless Docker 服务和先前 Knife4j/N9E 运行验收记录保持不变。

**三服务数据库故障关闭冒烟（2026-12-17）**  database-fail-closed-smoke.ps1 扩展到 account、transaction、clearing。脚本为每个服务启用 Flyway，并分配没有监听者的临时 loopback 端口。三个进程全部以退出码 1 结束，脚本核验每份日志都含数据库/Flyway/Hikari 连接错误标记。没有访问共享数据库。该结果验证连接失败关闭，不代替 OceanBase 部分 DDL 中断与迁移账号权限验证。

**600 条只读报表并行基线（2026-12-17）**  OceanBase 临时导入 600 条带 `phase10-load` 标识的合成批次和差异，运行报表接口 8 并发、40 次完整分页链路。总计 240 个页面请求和 24,000 条批次读取，p95 196.48 ms，错误率 0%，约 87 个页面请求/秒。合成行已从 OceanBase 删除并核对剩余数为 0。此测试只度量报告分页读取，没有同时运行批次写入或测量在线交易影响。测试使用临时本地 JWT/JWKS 测试发行方，读取 scope/client 单独允许且未写入仓库配置。之后清结算 API 开关恢复为 false，开发 Compose 基础配置恢复。

**业务日、重读、审批与运行时文档（2026-12-17）**  ADR-0025 冻结 Shanghai 自然日 00:00、三类来源日归属、CNY 零容差、72 小时全来源重读、`onecard-auditor` reviewer / `onecard-admin` approver、JWT subject 分离和清结算账户只读边界。V10 新增业务日、修订链和复核审批审计。新增测试覆盖业务日午夜、供应商完成时间缺失/跨日、晚到来源生成新修订、保留前版证据和拒绝后重新审批。Keycloak 26.8.1 开发 realm 导入验证通过。OceanBase `onecard_clearing` 成功迁移至 V10，app/migrator 访问自有 schema 成功且账户 schema 查询被拒绝。Gateway/Knife4j 运行时清结算文档 HTTP 200，包含 report businessDay、导入修订号、review 和 approval 路径。API 开关已恢复 false，清结算、账户、交易、支付、通知、风控、门禁和网关服务健康。全仓 `clean verify` 20 个模块、863 项测试失败/错误 0、跳过 48。600 条/10 分钟和报表 p95<500ms 并行性能场景尚未运行。

## 检查点

- [ ] **A 规则与契约**  工作项 0 至 2 完成，来源完整性、业务日、审批与账户读写范围已确认。
- [ ] **B 批次和核对**  工作项 3 至 6 完成，清结算隔离、批次重跑及合成逐笔/汇总核对通过。
- [ ] **C 差异闭环**  工作项 7 至 9 完成，双人审批与账户契约幂等操作通过，未确认场景不写账。
- [ ] **D 报表与退出**  工作项 10 至 11 完成，性能/恢复证据齐全，真实数据缺口如实保留。
