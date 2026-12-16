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
| `NOTIFICATION_SMS_PROVIDER_PROFILE` / `NOTIFICATION_PUSH_PROVIDER_PROFILE` / `NOTIFICATION_TEMPLATE_PROVIDER_PROFILE` | 分渠道 provider profile |
| `NOTIFICATION_SMS_CONNECT_TIMEOUT_MS` / `NOTIFICATION_SMS_READ_TIMEOUT_MS` | 短信供应商连接和读取超时，Push 与模板渠道有对应配置 |
| `NOTIFICATION_SMS_MAX_CONCURRENT` / `NOTIFICATION_SMS_MAX_REQUESTS_PER_SECOND` | 短信供应商并发和速率上限，Push 与模板渠道有对应配置 |
| `NOTIFICATION_SMS_FAKE_PROVIDER_OUTCOME` | 短信开发故障注入结果，Push 与模板渠道有对应配置 |
| `TRANSACTION_NOTIFICATION_OUTBOX_ENABLED` | 交易通知 outbox relay 开关 |
| `PAYMENT_NOTIFICATION_OUTBOX_ENABLED` | 支付通知 outbox relay 开关 |

## 故障处理

- `MANUAL_REVIEW` 事件或投递记录先查询事件摘要、冲突原因和 provider outcome，不查看或复制原始通知正文。
- `FAILED`、`RETRY_WAITING` 和 `RATE_LIMITED` 记录保留稳定 `notificationId`，确认 provider profile、限流和下游状态后等待自动重试。
- 人工重放使用新的 `idempotencyKey` 和授权主体。重放会重新执行模板、偏好、payload 白名单和聚合版本检查。
- RocketMQ 消费失败时检查 broker 重试和 DLQ。无效 JSON、消息 key 不匹配和契约校验失败进入通知隔离表，正文只保存 SHA-256 摘要。
- 迁移失败时停止通知服务，恢复数据库备份或修复迁移依赖后重新执行 Flyway。禁止手动修改线上业务表。

## 观测与告警

通知服务暴露事件接收、provider 结果、delivery 结果、分状态队列积压、开放死信和最老积压年龄指标。标签仅使用事件类型、渠道、状态和 provider profile。Categraf 使用 `application=onecard-notification-service` 抓取 `/actuator/prometheus`。

N9E 的 provider 失败、delivery 失败、队列积压、最老积压年龄、开放死信和供应商限流规则默认停用。核定阈值、人工队列路由和恢复演练后再逐项启用 [onecard-notification-alerts.json](../../deploy/monitoring/n9e/onecard-notification-alerts.json)。

2026-12-16 Docker 验证已导入六条通知规则，规则初始状态均为禁用。临时启用供应商限流规则并注入分渠道 `RATE_LIMITED` 后，Categraf/GreptimeDB 已采集 provider counter，N9E 生成一条活动告警。恢复 fake provider 成功后，活动告警归零并进入已恢复历史，规则原查询、30 秒评估周期、300 秒持续时间及禁用状态均已恢复。指标低基数白名单、队列 gauges 和真实运行 scrape 已核对。

2026-12-16 将短信 fake profile 临时设置为 `RATE_LIMITED`，最终通知在 5 次尝试后进入 `FAILED` 并生成一个开放死信。使用授权通知重放 API 后，通知到达 `SENT`，尝试数为 6，死信标记为 `REPLAYED`。限流 profile 后来重建为默认成功值。

N9E 的 provider rate-limit、provider temporary failure、delivery failure、backlog 和 open dead-letter 规则均在本地 fake provider 故障演练中触发并恢复。所有规则随后还原为默认 PromQL、30 秒评估、300 秒持续时间和禁用状态。RocketMQ broker 与 notification container 停机恢复、OceanBase 租约接管均已单独验证，证据见 [阶段 9 退出评审](../../tasks/phase9-exit-review.md)。

通知 worker 关闭时通过交易 outbox、RocketMQ 写入一条持久 `PENDING` 通知。重新创建通知容器并恢复 worker 后，该任务达到 `SENT`，provider attempt 为 1。另在 OceanBase 设置一个合成通知的 `SENDING` 租约过期时间，重建 worker 后通知达到 `SENT`、attempt 为 2。H2 并发 fake-provider 队列基线见 [阶段 9 通知队列本地基线](phase9-notification-performance.md)。

Secure broker 的 opt-in 集成测试将消费失败消息重试至 `%DLQ%secure-it-access-consumer`，使用独立授权组读取死信正文，再将原消息 key/body 发布到恢复 topic 并确认接收。运行测试需要为测试 consumer ACL 临时授予 `%RETRY%secure-it-access-consumer` 和 `%DLQ%secure-it-access-consumer` 订阅权限，测试结束后恢复开发 ACL。默认 `clean verify` 将此场景作为 RocketMQ 环境门控跳过。

2026-12-16 运行故障演练中停止 RocketMQ broker 时，交易 API 仍确认资金交易并保留 outbox `PENDING`；broker 恢复后 outbox 重试发布、通知服务发送成功。另停止通知服务容器期间，交易通知事件保存在 broker；容器重建后 consumer 和 worker 恢复并完成发送。两项演练均未对真实支付执行重复写入。

2026-12-15 真实支付与交易各自的 outbox 事件均已在 RocketMQ 发布，通知服务收到最终事件并由 fake provider 标记为 `SENT`。支付宝沙箱异步回调经 Huawei Cloud DevBridge 到达 payment adapter，平台/渠道支付成功且账户入账为 `POSTED`。运行验收与剩余环境门禁见 [阶段 9 任务清单](../../tasks/phase9-todo.md)。

## 验证命令

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-notification-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-transaction-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-payment-adapter-service -am test
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
git diff --check
```

真实 RocketMQ、OceanBase 权限、供应商配额、服务重启接管、DLQ 排空、告警触发恢复和性能报告需要在目标开发环境执行后才可作为阶段退出证据。
