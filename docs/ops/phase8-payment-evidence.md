# 阶段 8 联调证据索引

本文件只保存脱敏结果和证据位置。完整订单号、交易号、回调原文、商户标识和 Secret 保存在受控本地记录中，不提交仓库。

## 支付宝沙箱

- 产品：`ALIPAY_PRECREATE_DEV`，`alipay.trade.precreate`，沙箱端点，测试金额 `0.01 CNY`。
- 支付结果：支付宝查询返回 `TRADE_SUCCESS`，平台 payment 状态为 `SUCCEEDED`，账户状态为 `POSTED`。
- 账户收敛：payment credit 状态为 `COMPLETED`，transaction credit 状态为 `COMPLETED`，账户 journal 已生成，余额核对为 `0.01 CNY`。
- 全额退款：退款状态为 `REVERSED`，账户冲正状态为 `POSTED`，余额恢复为 `0.00 CNY`。
- 重复退款：使用相同退款身份再次提交返回原 `REVERSED` 记录，渠道退款调用和账户冲正各保持一次。
- 回调：公网 HTTPS 隧道和回调 Controller 可访问，伪造 RSA2 表单通知被拒绝。本次验收窗口没有收到该订单的厂商异步通知，回调验签证据保持未完成。
- 条码路径：`ALIPAY_DEV` 保留同步结果和查单验收，因为 `alipay.trade.pay` 条码支付不以异步通知作为验收路径。

## 微信支付和银联

- 两个 profile 继续关闭。
- 缺少官方测试商户、产品选择、证书或公钥、密钥、回调入口和批准配额，未执行真实支付，也未使用虚拟渠道冒充真实成功证据。

## 清分

- clearing 已验证受控账单引用注册、批次幂等和冲突拒绝。
- 厂商账单下载、解析、逐笔匹配、差异分类和清分提交尚未实现，不能把 `REGISTERED` 当作对账或结算完成。
