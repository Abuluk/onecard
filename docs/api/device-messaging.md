# 设备消息契约

此文档约束 `onecard-device-api` 中设备消息类型及 RocketMQ topic。HTTP 设备请求仍以 `docs/api/openapi/device-service.yaml` 为准。

## Topic 与消费者

| Topic | 生产者 | 消费者 | 用途 |
|---|---|---|---|
| `onecard-device-consumption` | 设备 outbox | `onecard-transaction-device-consumption` | 消费补传，最高优先级 |
| `onecard-device-access` | 设备 outbox | `onecard-access-device-access` | 通行事件 |
| `onecard-device-verification` | 设备 outbox | `onecard-access-device-verification` | 核验事件 |
| `onecard-device-state` | 设备 outbox | 终端状态订阅组 | 影子版本及连接状态变更通知 |
| `onecard-device-command` | 设备 outbox | 终端命令订阅组 | 命令可领取通知 |

终端状态和命令 topic 使用独立订阅组和 ACL 身份。订阅组按已授权的终端身份配置，不能将一个消费组共享给多台终端。消费、通行、核验、设备状态和命令分别使用独立 topic、outbox 查询、调度线程、批次预算和重试状态。消息采用至少一次投递，消费者必须按 `messageId` 幂等处理。

## 命令通知

命令 topic 只通知终端有一条版本化命令可领取，不包含命令正文。终端收到通知后通过 mTLS 和设备签名调用 `POST /api/device/v1/tenants/{tenantId}/devices/{terminalId}/commands/poll`，服务端按设备身份创建投递租约并返回命令正文。

```json
{
  "eventId": "9f8f8343-60a7-4860-a02c-90b804c24428",
  "messageId": "ae8772ae-ce60-490f-b1db-26c90220bcfd",
  "tenantId": "school-a",
  "terminalId": "terminal-01",
  "commandId": "ae8772ae-ce60-490f-b1db-26c90220bcfd",
  "commandVersion": 3,
  "expectedShadowVersion": 12,
  "expiresAt": "2026-11-27T03:00:00Z",
  "payloadDigest": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
  "occurredAt": "2026-11-27T02:00:00Z",
  "schemaVersion": 1
}
```

`messageId` 等于 `commandId`，用于识别重复通知。command poll 的数据库租约和 ACK 状态是投递权威，收到 RocketMQ 通知本身不等于命令已送达或已执行。

## 状态变更通知

状态 topic 只通知已持久化状态发生变化，不传递完整影子内容。终端按通知中的 `stateVersion` 读取当前状态，旧通知不得覆盖较新版本。

```json
{
  "eventId": "9f8f8343-60a7-4860-a02c-90b804c24428",
  "messageId": "3fcbb965-0582-4895-9abe-f99d2ebef1d8",
  "tenantId": "school-a",
  "terminalId": "terminal-01",
  "signalType": "DESIRED_SHADOW_UPDATED",
  "stateVersion": 4,
  "stateDigest": "dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd",
  "occurredAt": "2026-11-27T02:00:00Z",
  "schemaVersion": 1
}
```

`signalType` 仅允许 `DESIRED_SHADOW_UPDATED`、`REPORTED_SHADOW_UPDATED`、`CONNECTION_ONLINE` 和 `CONNECTION_OFFLINE`。连接通知的 `stateDigest` 为空，`stateVersion` 为最近接受的设备消息序号。

## 重试与安全

发布记录在业务事务内写入 outbox。发送成功但数据库确认失败时允许重复投递。重试耗尽后进入人工复核状态，不能静默删除。生产启用前需要完成 RocketMQ TLS、ACL、topic 和终端订阅组权限验证。topic 消息不得包含设备命令正文、原始影子内容、凭据或个人数据。
