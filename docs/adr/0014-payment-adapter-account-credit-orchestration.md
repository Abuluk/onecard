# ADR-0014：支付适配器负责充值入账编排

**状态**：已接受，作为阶段 4 的充值职责边界
**日期**：2026-11-23

## 背景

阶段 4 需要把已确认的支付结果转换为校园卡充值。账户服务是余额和账本的唯一写入方，阶段 2 的授权规则已把 `onecard.account.funds.credit` 分配给 payment-adapter 和 clearing。交易服务已有交易状态和恢复能力，但不应因记录交易状态而取得账户账本写权限。

## 决策

1. 支付适配器接收受信的已确认支付事件，使用同一个稳定 `operationId` 先向交易服务登记充值意图。
2. 支付适配器直接调用账户服务 `funds.credit`，并使用已授权的账户操作查询读取提交后结果，负责未知结果恢复和重复请求的同键重试。
3. 支付适配器把账户的 `POSTED`、`UNKNOWN` 或确定拒绝结果回传交易服务。交易服务只校验交易意图并持久化结果，不调用账户服务，也不写账户数据库。
4. 只有交易服务已记录 `POSTED` 且返回 `COMPLETED` 后，支付适配器才把自身记录推进到 `COMPLETED`。未知结果保持可恢复状态。
5. 阶段 4 只提供默认关闭、受 client allowlist 和专用 scope 保护的开发确认入口。真实渠道协议、回调验签、渠道查询和退款仍属于阶段 8。

## 后果

- `onecard.account.funds.credit` 的生产调用方保持为 payment-adapter 和 clearing，交易服务不新增账户入账权限。
- 支付适配器需要持久化充值编排状态和恢复租约，并承担账户操作与交易状态的关联审计。
- 交易服务的充值契约拆分为“登记意图”和“记录账户结果”两个动作，`CREDIT_PENDING`、`CREDIT_UNKNOWN` 和确定拒绝不会被误报为完成。
- 阶段 4 的本地测试可以使用模拟依赖验证状态收敛，真实资金渠道启用仍需后续阶段的合同、验签和生产门禁。

## 依据

[ADR-0012](0012-account-v1-ledger-and-authorization-rules.md) 规定账户资金写入和调用方 scope，[ADR-0008](0008-idempotent-account-operations-and-reliable-progression.md) 规定同键幂等和未知结果恢复。
