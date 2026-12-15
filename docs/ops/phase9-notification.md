# 阶段 9 通知服务运行手册

## 运行边界

通知服务只保存事件 inbox、模板、偏好、投递任务、供应商尝试、死信和重放记录。交易、支付、账户和风险服务保留各自业务状态。通知发送失败、重试、限流和死信不会回滚或写回资金状态。

通知事件使用 `onecard-notification-events`，通知消费组为 `onecard-notification-service`。交易和支付生产方分别使用 `onecard-transaction-notification-outbox` 与 `onecard-payment-notification-outbox`。生产方在本地业务事务提交后由 outbox relay 发布，消息 key 与事件 `eventId` 相同。

## 启停顺序

1. 确认 notification schema、应用账号和迁移账号已由环境配置提供，应用账号不得访问其他业务 schema。
2. 确认 RocketMQ ACL 文件、TLS 客户端配置和证书路径可读，先启动 broker，再启动通知服务。
3. 开发环境通过 `NOTIFICATION_DB_ENABLED=true` 启用迁移，通过 `NOTIFICATION_CONSUMER_ENABLED=true` 启用消费，通过 `NOTIFICATION_WORKER_ENABLED=true` 启用发送 worker。真实供应商 profile 默认关闭，开发环境使用 fake provider。
4. 交易和支付 outbox 仅在通知 topic、ACL、TLS 和通知服务健康后启用。
5. 生产环境关闭 Springdoc 文档端点，使用 `NOTIFICATION_API_ALLOWED_CLIENTS`、scope 和 `azp` allowlist 配置查询、管理和重放调用方。

## 关键配置

| 配置 | 用途 |
|---|---|
| `NOTIFICATION_DB_URL` | 通知应用数据库连接 |
| `NOTIFICATION_DB_MIGRATION_URL` | Flyway 迁移连接 |
| `NOTIFICATION_CONSUMER_MAX_RECONSUME_TIMES` | RocketMQ 消费最大重试次数 |
| `NOTIFICATION_WORKER_MAX_ATTEMPTS` | 单个通知供应商尝试上限 |
| `NOTIFICATION_FAKE_PROVIDER_ENABLED` | 开发 fake provider 开关 |
| `NOTIFICATION_FAKE_PROVIDER_OUTCOME` | 开发故障注入结果 |
| `TRANSACTION_NOTIFICATION_OUTBOX_ENABLED` | 交易通知 outbox relay 开关 |
| `PAYMENT_NOTIFICATION_OUTBOX_ENABLED` | 支付通知 outbox relay 开关 |

## 故障处理

- `MANUAL_REVIEW` 事件或投递记录先查询事件摘要、冲突原因和 provider outcome，不查看或复制原始通知正文。
- `FAILED`、`RETRY_WAITING` 和 `RATE_LIMITED` 记录保留稳定 `notificationId`，确认 provider profile、限流和下游状态后等待自动重试。
- 人工重放使用新的 `idempotencyKey` 和授权主体。重放会重新执行模板、偏好、payload 白名单和聚合版本检查。
- RocketMQ 消费失败时检查 broker 重试和 DLQ。无效 JSON、消息 key 不匹配和契约校验失败进入通知隔离表，正文只保存 SHA-256 摘要。
- 迁移失败时停止通知服务，恢复数据库备份或修复迁移依赖后重新执行 Flyway。禁止手动修改线上业务表。

## 观测与告警

通知服务暴露 `onecard_notification_events_received_total`、`onecard_notification_delivery_results_total` 和 `onecard_notification_provider_results_total`。标签仅使用事件类型、渠道、状态和 provider outcome。Categraf 使用 `application=onecard-notification-service` 抓取 `/actuator/prometheus`。

N9E 的通知 provider 失败和 delivery 失败规则默认停用。完成指标入库、人工队列路由和恢复演练后再启用 [onecard-notification-alerts.json](../../deploy/monitoring/n9e/onecard-notification-alerts.json)。

## 验证命令

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-notification-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-transaction-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-payment-adapter-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
git diff --check
```

真实 RocketMQ、OceanBase 权限、供应商配额、服务重启接管、DLQ 排空、告警触发恢复和性能报告需要在目标开发环境执行后才可作为阶段退出证据。
