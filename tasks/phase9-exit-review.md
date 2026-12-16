# 阶段 9 开发退出评审

**评审日期** 2026-12-16  
**结论** 开发实现和当前 Docker 功能验收通过，阶段 9 退出条件仍有容量与真实供应商验证项未完成，本评审不批准阶段关闭。

## 已验证

- 全仓 `.\mvnw.cmd --batch-mode --no-transfer-progress clean verify` 通过，20 个 Maven 模块成功，785 项测试，0 失败、0 错误、48 项环境门控跳过。Notification DLQ secure-broker 测试为 opt-in，默认全量构建跳过，曾在单独 secure broker 会话运行通过。
- RocketMQ ACL/mTLS 消费、通知事件重复投递幂等、过期 OceanBase `SENDING` 租约恢复、broker DLQ 读取和恢复发布通过运行或集成验证。
- 支付宝沙箱 CNY 0.01 订单真实扫码支付成功，异步回调到账户 `POSTED`。交易借记也完成真实服务端调用并保持 operationId 幂等。
- broker 停机期间交易资金操作仍提交，通知 outbox 暂存并在 broker 恢复后到达 `PUBLISHED`，通知最终 `SENT`。通知服务容器停机期间交易与 outbox 正常提交，服务恢复后通知到达 `SENT`。OceanBase 过期租约恢复到 `SENT`。
- Fake provider 的超时、临时失败、限流、永久失败、未知结果、profile 隔离、并发和速率测试通过。限流/永久失败通知进入 dead letter，授权人工重放后发送成功。
- Categraf/GreptimeDB 已采集事件、provider、delivery、积压、最老积压年龄及开放 dead letter 指标。N9E 六条通知规则已导入。限流、临时失败、delivery 失败、积压与 dead-letter 告警均完成临时启用、触发、恢复及配置还原。
- 本地 H2 fake-provider 并发基线为 1,000 个计量任务 1,971.29 deliveries/s，p50 <1 ms、p95 2 ms、p99 4 ms，0 失败/超时，排空积压 0。测量边界见 [通知队列本地基线](../docs/ops/phase9-notification-performance.md)。

## 阶段关闭前仍需验证

- 真实短信、Push 和模板供应商 profile 尚未登记，供应商配额、HTTP 停机/限额、真实 provider p95/p99 和配额恢复排空未验证。对应 profile 默认关闭。
- 没有在 Docker/OceanBase 进行生产规模长时间稳态和慢 provider 压力测试，也没有在交易与通知同时高负载时采集 CPU、内存、GC、线程池和连接池隔离数据。
- N9E 规则使用开发 GreptimeDB 和 fake provider 触发，通知规则已恢复禁用。部署环境的接收人、值班路由和正式阈值仍待运维评审。
- 隐私检查已静态复核通知日志路径，尚未接入持续自动化敏感字段扫描门禁。

## 运行恢复状态

通知 worker 与 consumer 已启用。RocketMQ secure broker、OceanBase、通知服务、Gateway、N9E、GreptimeDB 和 Categraf 均健康。N9E 六条通知告警规则已恢复禁用，当前无通知活动告警。通知应用使用开发 fake provider 的成功结果。

最终构建后 `git diff --check` 通过。工作区原有 OpenAPI YAML/apigen 清理、支付文档与 RocketMQ secure 配置改动均保留，未回退用户已有工作。
