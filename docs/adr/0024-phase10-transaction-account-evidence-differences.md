# ADR-0024：阶段 10 交易、终端与账户账本证据差异

**状态**  采用为阶段 10 工作项 6 的只读证据差异基线
**日期**  2026-12-16

## 背景

交易服务和账户服务各自拥有来源数据库。清结算需要将在线扣款、充值、终端离线补传与账户 journal 证据关联，并识别缺失、金额/币种不符、journal 不一致、终端重复和账本不平。清结算不能跨库读取或写入来源表。

## 决策

1. `ReconciliationSourceSnapshotReader` 通过 account/transaction API 分页读取完整来源，固定每个来源的 `snapshotAt`、`completeThrough` 和完成状态。任一来源水位不完整或跨页变化时，读取失败，不进入匹配。
2. `TransactionAccountReconciliationMatcher` 只使用服务间 DTO，按 `operationId`、`journalId`、终端 `(tenantId, terminalId, localSequence)` 和 `messageId` 关联证据。在线交易和充值优先按 operation ID 关联，离线补传可按 journal ID 关联账户记录。
3. 差异分类包括 `ACCOUNT_JOURNAL_MISSING`、`OFFLINE_ACCOUNT_JOURNAL_MISSING`、`TRANSACTION_ACCOUNT_AMOUNT_MISMATCH`、`TRANSACTION_ACCOUNT_CURRENCY_MISMATCH`、`JOURNAL_ID_MISMATCH`、`ACCOUNT_JOURNAL_UNBALANCED`、`DUPLICATE_TERMINAL_SEQUENCE`、`DUPLICATE_DEVICE_MESSAGE` 和 `TRANSACTION_STATE_NOT_FINAL`。
4. 清结算 V6 将差异保存到自有 `reconciliation_source_difference` 表，并用 `(importId, differenceCode, operationId, recordType)` 唯一约束防止相同导入重复插入。差异只保存证据引用和比较值，不触发账户更正或资金提交。
5. 对已存在差异的导入，清结算返回空增量并不再次读取来源。没有差异的运行仍需后续批次运行模型保存完成标记，当前切片不把空差异作为可恢复批次状态。
6. 被拒绝、未完成或未知状态的交易在没有账户 journal 时保留状态差异，避免仅凭当前余额推断历史资金正确。账户 journal 的借贷行必须分别等于 journal 金额。
7. 非空支付宝账单导入会在同一处理事务中读取固定账单范围内的交易与账户快照，并保存来源摘要和证据差异。处理响应分别返回账单行 `differenceCount` 与交易/账本 `sourceDifferenceCount`，任一来源差异都会使导入进入 `MANUAL_REVIEW`。
8. 账户账本侧按明确的来源类型识别孤立证据。无匹配交易 operation/journal 的 `DEBIT` 和 `RESERVATION_SETTLEMENT` 记为 `ACCOUNT_JOURNAL_WITHOUT_TRANSACTION`；未与导入支付快照中操作身份关联的 `CREDIT/PAYMENT_CHANNEL` 和 `CREDIT_REVERSAL/PAYMENT_REFUND` 分别记为 `PAYMENT_ACCOUNT_JOURNAL_WITHOUT_PAYMENT` 和 `PAYMENT_REVERSAL_JOURNAL_WITHOUT_REFUND`。交易来源 journal ID 和支付快照操作身份优先关联后再分类。未匹配交易记录的账户 journal 同样校验借贷平衡。预留创建与释放不是消费扣款，不按孤立消费流水分类。
9. 支付来源快照包含账户 ID 和币种。`PAYMENT` 来源按 payment operation ID 与交易充值记录及账户 journal 交叉核对；`PAYMENT_REFUND` 来源按冲正 operation ID 核对账户 `CREDIT_REVERSAL` journal，检查原支付 operation、缺失、金额、币种、账户和 journal 身份。差异模型统一使用 `sourceJournalId/sourceAmount`，V7 将 V6 的交易专属列改名并保留已有证据。
10. 交易离线快照显式返回确定性 `reservationReleaseOperationId`。清结算按此身份检查存在的 `RESERVATION_RELEASE` journal 的账户、金额、币种和分录平衡；孤立 `offline-reconcile:` 释放流水分类为 `OFFLINE_RESERVATION_RELEASE_WITHOUT_TRANSACTION`。普通预留释放不纳入离线释放分类。

## 后果

- 清结算可以在自有 schema 内保存稳定、可审计的交易到账本证据差异，来源服务仍保持数据库所有权。
- 交易和账户来源的快照内容仍由来源服务当前状态组成，支付/交易状态历史和迟到重读窗口需要后续批次规则。
- 账户更正、冲正和审批不在本切片自动执行。所有资金写入继续必须通过账户服务契约。

## 复审条件

来源 DTO 字段、终端重复定义、账户 journal 借贷规则、差异分类或批次重跑语义发生变化时复审。
