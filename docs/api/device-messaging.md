# 设备消息契约

此文档约束 `onecard-device-api` 中设备消息类型及 RocketMQ topic。开发环境中的 HTTP 设备接口由 Knife4j 从设备服务 Controller 生成并展示。

## Topic 与消费者

| Topic | 生产者 | 消费者 | 用途 |
|---|---|---|---|
| `onecard-device-consumption` | 设备 outbox | `onecard-transaction-device-consumption` | 消费补传，最高优先级 |
| `onecard-device-access` | 设备 outbox | `onecard-access-device-access` | 通行事件 |
| `onecard-device-verification` | 设备 outbox | `onecard-access-device-verification` | 核验事件 |
| `onecard-device-state` | 设备 outbox | 终端状态订阅组 | 影子版本及连接状态变更通知 |
| `onecard-device-command` | 设备 outbox | 终端命令订阅组 | 命令可领取通知 |

终端状态和命令 topic 使用独立订阅组和 ACL 身份。订阅组按已授权的终端身份配置，不能将一个消费组共享给多台终端。消费、通行、核验、设备状态和命令分别使用独立 topic、outbox 查询、调度线程、批次预算和重试状态。消息采用至少一次投递，消费者必须按 `messageId` 幂等处理。JSON 对象键递归按字典序排序，数组顺序保留。消费事件摘要覆盖稳定扣款意图字段，顶层 `mode`、`reservationId` 和 `tokenVersion` 不参与摘要，因此在线请求超时切换为离线事件时可保留同一 `payloadDigest`。

设备 HTTP 请求体不包含租户和终端路径身份。设备服务通过 mTLS/JWS 校验请求路径后写入 outbox 时，会将已验证的 `tenantId`、`terminalId` 与事件身份、摘要、类型、时间和 payload 组成交易消费者使用的 `DeviceEventDTO` 消息体。broker 中的消费消息必须始终包含这两个身份字段，不能直接转发原始 HTTP 请求体。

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

在线扣款通过设备服务 `POST /api/device/v1/tenants/{tenantId}/devices/{terminalId}/debits` 进入，设备服务先验证 mTLS、设备证书、JWS、nonce 和设备消息序号，再调用交易服务同步取得持久化扣款状态。在线扣款由账户服务实时可用余额授权，不依赖离线预留。终端只有在携带服务端签发的 `reservationId` 和 `tokenVersion` 时，才允许响应超时后按该预留切换为离线补传；没有有效预留时，在线结果未知必须继续查询或重试原 operationId，不得在本地确认离线受理。响应丢失时，终端可用 `GET /transactions/{messageId}/status?localSeqNo={localSeqNo}` 查询服务端持久状态，查询使用原消息身份和设备签名。终端响应超时后通过 `/events` 上传相同 `messageId`、`localSeqNo`、`issuedAt`、`occurredAt`、`payloadDigest` 和预留身份，payload 仅将 `mode` 改为 `OFFLINE`。设备服务将这次模式升级关联到原消息序号并写入 outbox。

设备管理员通过 `PUT /api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/cards/{cardId}/offline-policy` 绑定一个已经由账户服务创建的 CNY 预留，并配置单笔上限、策略版本和冻结名单。终端通过 mTLS/JWS `GET /api/device/v1/tenants/{tenantId}/devices/{terminalId}/cards/{cardId}/offline-policy` 获取策略。账户预留当前余额及有效期由账户服务读取，终端只持久化服务端返回的数据。

交易服务 inbox 以租约串行处理同一身份，允许带有效离线预留的请求从 `ONLINE` 到 `OFFLINE` 单向升级。若在线扣款已存在，消费者恢复原 operationId 并幂等回收额度预留；若在线扣款不存在，消费者登记离线复核。设备服务返回 `ACCEPTED` 只代表事件已写入 outbox，扣款成功仍以交易状态和账户账务为准。

交易状态查询在同一 operationId 已存在离线预留对账记录时优先返回对账状态，确保终端等待预留释放或结清完成。在线拒绝并成功释放预留映射为 `COMPENSATED`，终端可结束该批次但不应把它显示为扣款成功。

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
