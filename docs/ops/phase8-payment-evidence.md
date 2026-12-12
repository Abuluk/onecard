# 阶段 8 联调证据索引

本文件只保存脱敏结果和证据位置。完整订单号、交易号、回调原文、商户标识和 Secret 保存在受控本地记录中，不提交仓库。

## 支付宝沙箱

- 产品：`ALIPAY_PRECREATE_DEV`，`alipay.trade.precreate`，沙箱端点，测试金额 `0.01 CNY`。
- 支付结果：用户扫码完成支付宝沙箱预创建支付，查单返回 `TRADE_SUCCESS`，平台状态为 `SUCCEEDED`，账户状态为 `POSTED`。
- 账户收敛：payment credit 和 transaction credit 均为 `COMPLETED`，账户 journal 已生成。全额退款及账户冲正完成后，余额恢复为 `0.00 CNY`。
- 全额退款：退款状态为 `REVERSED`，账户冲正状态为 `POSTED`，余额恢复为 `0.00 CNY`。
- 重复退款：使用相同退款身份再次提交返回原 `REVERSED` 记录，渠道退款调用和账户冲正各保持一次。
- 回调：公网 HTTPS 隧道和回调 Controller 可访问。经公网发送的伪造 RSA2 表单通知返回 `CALLBACK_SIGNATURE_INVALID`，未创建回调事件。本次验收窗口尚未收到该订单的厂商成功异步通知，因此真实通知验签证据仍未完成。支付宝支付请求从 profile 读取 `notify_url` 并调用 `setNotifyUrl`，日志记录实际值。
- 条码路径：`ALIPAY_DEV` 保留同步结果和查单验收，因为 `alipay.trade.pay` 条码支付不以异步通知作为验收路径。
- 确定拒绝：沙箱条码接口对无效付款码返回 `ACQ.PAYMENT_AUTH_CODE_INVALID`，订单状态为 `FAILED`，账户状态保持 `NOT_SUBMITTED`。
- 关闭：已实现仅允许 `PENDING`/`UNKNOWN` 支付意图调用 `alipay.trade.close`，并将关闭不确定结果交给查单恢复；SDK 请求映射、确定拒绝、成功和未知结果由自动化测试覆盖。
- 预创建查单：扫码前支付宝返回 `ACQ.TRADE_NOT_EXIST`，适配器将此结果保留为 `PENDING`；扫码后查单收敛为成功，没有重建支付订单。
- 账单：沙箱账单地址查询成功并下载 ZIP，文件包含交易明细和汇总 CSV 模板，没有本次交易数据。支付宝官方说明该接口只验证下载能力，CSV 账单为空模板，真实账单数据仅可在生产环境取得。本轮未进入生产环境，也未声称完成逐笔对账。[支付宝沙箱说明](https://developer.alibaba.com/docs/doc.htm?articleId=105170&docType=1&treeId=194)

## 微信支付和银联

- 两个 profile 继续关闭。
- 缺少官方测试商户、产品选择、证书或公钥、密钥、回调入口和批准配额，未执行真实支付，也未使用虚拟渠道冒充真实成功证据。

## 清分

- clearing 已验证受控账单引用注册、批次幂等和冲突拒绝。
- 厂商账单解析、逐笔匹配、差异分类和清分提交尚未实现。支付宝沙箱没有可用于真实逐笔对账的数据行，不能把 `REGISTERED` 当作对账或结算完成。
