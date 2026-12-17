# 阶段 10 来源与业务身份映射

**状态**  代码现状盘点完成，待业务规则和支付完整性口径确认
**日期**  2026-12-16

本表依据当前 API 契约、服务实现和迁移脚本整理。服务持有其各自的事实记录，清结算只通过契约读取并保存本地导入证据和匹配结果。

## 来源映射

| 来源服务 | 事实记录 | 稳定身份和关联字段 | 时间字段和范围 | 当前完整性语义 |
| --- | --- | --- | --- | --- |
| 账户服务 | `account_journal`、`account_operation`、`account_journal_line` | `operationId`、`journalId`、`accountId`；分录以 `journalId` 和 `lineNo` 归属 | `createdAt` 来自 `account_journal.created_at`；查询使用 `[from, to)`，上界受 `snapshotAt` 限制 | 每页游标为 `(createdAt, journalId)`；`completeThrough` 表示水位覆盖到的位置，`complete` 表示水位达到 `to`。它不表明较早创建时间的未提交事务已经可见 |
| 交易服务 | `transaction_debit`、`transaction_credit`、`offline_transaction`、`device_consumption_inbox` | `operationId`、`journalId`、`accountId`、`cardId`、`tenantId`、`terminalId`、`localSequence`、`reservationId`、`messageId`；记录类型区分扣款、充值和离线消费 | `occurredAt` 表示业务发生时间；`createdAt` 来自服务记录时间。在线扣款和充值的 `create_time` 由应用时间写入，离线消费使用数据库默认时间 | 每页游标为 `(createdAt, operationId, recordType)`；固定 `snapshotAt` 过滤创建时间。`complete` 只表示时间上界达到 `to`，迟到提交仍需重读策略。清结算以这些身份分类终端重复、消息重复、缺失 journal 和金额/币种差异 |
| 交易服务持有的终端补传证据 | `offline_transaction`、`device_consumption_inbox`、审核和补偿结果 | `tenantId`、`terminalId`、`localSequence`、`reservationId`、`messageId`、`operationId`；补传可与交易记录通过 `operationId` 关联 | `occurredAt` 是终端上报的业务时间；`createdAt` 是交易服务接收记录时间 | 记录随交易快照分页返回。账户预留结清、释放和补偿的完成条件及迟到窗口仍待批次规则确定 |
| 支付适配服务 | `payment_intent`、`payment_channel_attempt`、`payment_refund` | `paymentId`、支付 `operationId`、`accountId`、currency、`merchantOrderNo`、`channelOrderNo`、`refundId`、`refundRequestNo`、确定性的 `accountReversalOperationId`；成功入账直接返回 `accountJournalId` | 支付范围由成功渠道尝试的 `response_time` 决定；退款由 `update_time` 决定；最大查询区间为 2 天 | 分页游标为 `paymentId`，`snapshotAt` 限制尝试/退款时间字段，`complete` 与其他来源统一表示时间范围覆盖。分页间支付意图/退款状态仍是当前值，表无状态历史，迟到提交和批次关账仍须重读策略。退款冲正 journal ID 由账户来源查询 |
| 支付渠道账单 | 清结算解析的支付宝明细文件 | `providerTradeNo`、`merchantOrderNo`、`refundRequestNo`；`lineNumber` 只标识文件内行 | `completedAt` 当前解析为无时区的 `LocalDateTime`；渠道账期和时区尚未确定 | 清结算保存 `objectRef`、`objectSha256`、解析行数和规则版本。空文件会拒绝导入。当前匹配使用订单号、渠道单号、金额、支付/退款状态；服务费与账单完成时间尚未参与规则判定 |
| 清结算服务 | `reconciliation_import`、`reconciliation_match`、`reconciliation_source_snapshot`、`reconciliation_source_difference` | `importId`、`batchId`、渠道、对象摘要、固定 `[from,to)`、源文件行号、支付/退款 ID、支付入账/退款冲正 `accountOperationId`、稳定差异 ID | 导入身份按渠道/批次或渠道/摘要；登记时间是 `create_time`，不等同业务日；来源摘要保留 `snapshotAt` 和 `completeThrough` | V4 固定范围和来源 manifest；V5 保存账户操作身份；V6 保存交易/账户来源差异；V7 统一来源证据列；V8 为统一差异 keyset 分页加索引；V9 为登记时间报表分页加索引。支付、交易和账户匹配行、来源差异、manifest 与导入终态在同一清结算事务提交。当前没有跨来源持久游标、完整 payload 快照或独立业务日批次流程 |

## 已确定的关联

- 支付成功快照中的 `operationId`、`accountJournalId` 可直接关联账户账本及交易来源。账户和交易快照的 `operationId`、`journalId`、金额及币种可用于核对同一笔入账或扣款。
- 退款请求通过 `paymentId`、`refundRequestNo` 和 `refundId` 识别。账户冲正操作使用 `payment-refund-{refundId}` 作为幂等 `operationId`，其来源引用为 `refundRequestNo`，原操作引用为支付操作 ID。
- 终端补传快照和线上交易可能有相同 `operationId`。它们是交易服务与设备接入流程的不同证据记录，清结算应按记录类型保留来源并单独核对。
- 交易到账本证据差异写入清结算自有 `reconciliation_source_difference`，不写入交易或账户 schema。差异规则和引用字段见 [ADR-0024](../docs/adr/0024-phase10-transaction-account-evidence-differences.md)。
- 支付平台账单通过商户订单号和渠道交易号与本地支付关联，退款通过退款请求号关联。清结算当前不自动修正账户账本。
- 非空支付宝导入使用封存范围读取支付、交易和账户快照。支付明细匹配写入 `reconciliation_match`，交易到账本差异写入 `reconciliation_source_difference`，各来源水位/数量/内容摘要写入 `reconciliation_source_snapshot`。重放读取已保存差异，避免来源快照变化覆盖原结果。
- 交易到账本 matcher 同时检查账户单边记录。扣款/预留结清按交易 operationId 或交易持有的 journalId 关联；支付入账/退款冲正按 payment/refund account operationId 关联。仅对账户契约明确的 `DEBIT`、`RESERVATION_SETTLEMENT`、`CREDIT/PAYMENT_CHANNEL` 和 `CREDIT_REVERSAL/PAYMENT_REFUND` 类型生成孤立来源差异，并校验未匹配 journal 借贷平衡。预留创建/释放不被误作消费扣款。
- 支付分页 DTO 现在提供 `accountId` 和 `PaymentCreditCurrency`，便于核对 payment credit 与账户 journal。清结算读取已发布时间范围内的成功 payment 与已冲正 refund，核对账户 operation ID、refund 的原支付 operation ID、journal ID、金额、币种、账户和分录平衡；V7 将来源差异列统一为 `source_journal_id/source_amount`，升级保留 V6 已写入差异。
- 离线交易快照提供 `reservationReleaseOperationId`，与交易服务确定性 `offline-reconcile:<UUID.nameUUIDFromBytes(operationId)>` 身份统一。清结算可将被拒绝在线重放释放和离线交易证据相连，并识别无对应离线交易的同命名空间释放流水。
- 清结算统一差异查询和只读批次报表仅读清结算自有表。差异页游标为 `(differenceId, recordType)`；批次报表游标为 `(registeredAt, importId)`，`registeredAtCutoff` 是登记 `create_time` 上界，不构成数据库提交水位。批次状态可能在分页请求之间变化。
- 清结算指标读取最近一次 15 秒后台刷新的待处理导入计数。刷新失败保留最近成功值，由 `onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds` 表达陈旧状态；指标 scrape 不查询数据库。
- 清结算 Reader 逐页传递 account `(createdAt,journalId)` 和 transaction `(createdAt,operationId,recordType)` 稳定游标，后续页复用首屏 `snapshotAt`/`completeThrough` 水位。支付来源完成而交易来源 incomplete 时，处理事务不落账单匹配、payment manifest 或导入终态。
- 在线结果未知而进入终端补传对账时，在线扣款和离线对账快照可共享 `operationId`。清结算按各自 `recordType` 保留两类非终态证据；在线交易完成且 review reconciliation 终态后，同一 journal ID 可关联核对。

## 待决规则

- 业务日的时区、切账时点、渠道账期和节假日规则仍需确认。
- 支付/退款快照需要固定水位、跨表一致性和迟到重读窗口，或来源侧提供可证明提交完成的水位。
- 支付宝账单的无时区 `completedAt` 如何映射到业务日、服务费及退款手续费如何核算，仍需依据渠道协议确定。
- 支付宝沙箱按用户确认的默认设置只提供空账单。清结算逐笔开发验证使用合成数据，非空官方账单的真实逐笔证据作为生产验证项待取得。
- 在上述规则确认前，交易和支付来源只用于只读核对，不能据此发起未批准的账户记账或更正。
- 本地 OceanBase 的现有 observer 数据目录阻止 OBD 重部署，`obcluster` 仍报告 configured，数据库连接返回 `Server is initializing`；V9 OceanBase 迁移、schema 账号与迁移恢复验证待环境恢复。

## 对应代码

- 账户来源见 `onecard-account-api` 的 `AccountJournalSnapshotVO` 和账户服务 `AccountReconciliationMapper`。
- 交易及终端来源见 `onecard-transaction-api` 的 `TransactionReconciliationSnapshotVO` 和交易服务 `TransactionReconciliationMapper`。
- 支付分页和时间水位见 [ADR-0022](../docs/adr/0022-phase10-payment-reconciliation-snapshots.md)、`onecard-payment-adapter-api` 的 `PaymentReconciliationSnapshotQuery`、`PaymentReconciliationSnapshotPageVO` 和支付服务 `PaymentIntentMapper.findForReconciliation`。
- 支付来源内容摘要由清结算在同一事务写入 `reconciliation_source_snapshot`，与匹配记录及导入终态一起提交。
- 渠道文件解析和匹配见清结算服务 `AlipayTradeBillParser`、`AlipayReconciliationMatcher` 和 `ReconciliationImportMapper`。
