# ADR-0015：设备协议、身份和登记边界

**状态**：已接受，适用于阶段 5 开发基线  
**日期**：2026-11-27

## 背景

阶段 5 需要建立独立设备接入边界，但尚无厂商协议、终端型号、生产 CA、现场网络段或安全芯片能力的验证证据。阶段 0 暂定每台设备独立身份、按 `terminal_id` 授权，生产优先使用设备证书/mTLS；真实硬件和设备入口维持未启用。

设备接入同时承载设备管理命令、消费补传、通行事件和核验事件。若这些入口复用用户 OIDC 路由或共享一套消息队列，会扩大身份混用和消费高峰下低优先级流量挤占风险。

## 决策

1. 阶段 5 的第一条设备协议适配器采用版本化 HTTPS/JSON，路径前缀为 `/api/device/v1`。设备服务维护协议适配边界，设备载荷使用外部 DTO，不能复用实体或其他服务的展示模型。
2. 阶段 5 开发基线只实现 HTTPS/JSON v1，不在 device-service 或厂商网关启用 MQTT listener/topic，也不为其开放端口。厂商 MQTT、二进制协议和厂商网关均作为后续独立适配器候选；真实设备接入前必须根据厂商协议、安全能力和现场网络补充 ADR，决定终止位置和信任方式。该信息未确认期间 MQTT 保持关闭。
3. 设备身份与用户/管理员 OIDC 角色分离。设备连接使用独立设备证书并进行双向 TLS；设备证书指纹绑定 `tenant_id + terminal_id`。管理调用和服务间调用使用 OIDC access token，并同时校验 audience、专用 scope、允许调用方 `azp` 和 token 中的 `tenant_id`。
4. 设备证书由受控 CA/证书管理流程签发和吊销。设备服务只持久化公钥证书的指纹、序列号、有效期和轮换状态，不接收或保存私钥。证书注册只创建 `REGISTERED` 记录，不能凭管理请求直接激活设备。首次设备证明和激活流程完成前，设备协议入口拒绝该设备。
5. `device_certificate` 保留设备证书指纹历史并全局唯一。轮换后新证书成为当前凭证，旧证书仅在有限重叠窗口内继续用于 ACTIVE 设备的 mTLS 认证；窗口上限 900 秒，开发默认 300 秒，并截断到旧证书自身有效期。窗口结束后旧指纹只保留历史且不得重新绑定；整机吊销立即撤销全部证书并覆盖重叠期。REGISTERED 和 SUSPENDED 设备不因重叠窗口获得协议访问权。
6. 开发环境使用隔离测试 CA 和模拟设备。生产 CA、证书轮换窗口、硬件密钥保护、吊销传播和现场 TLS 终止方式须在硬件联测与生产安全评审前批准。
7. 设备管理 API 默认关闭，使用独立 scope 和空默认调用方 allowlist。设备协议入口不加入普通用户 Gateway 路由。设备服务仅在所属 schema 写入设备登记、影子、命令、去重、outbox、dead-letter 和审计数据，不拥有账户、交易、风控或门禁决策数据。
8. 设备消息先验证设备身份、签名、时效、nonce、消息 ID、租户、序号和载荷摘要，再持久化去重并交给业务所有者。业务幂等键为 `tenant_id + terminal_id + local_seq_no`，消息 ID 和摘要用于传输级重放检测及冲突审计。
9. 内部事件采用 RocketMQ 至少一次投递。消费补传、通行、核验、设备命令和影子更新使用独立 topic、消费者组、线程池、速率预算和死信策略。事件消费者必须幂等，设备服务不声明端到端 exactly-once。
10. DLQ 回放沿用原事件 ID 和幂等键，记录操作者、原因、请求摘要和结果。超重试消息不得静默删除或无限快速重试。
11. HTTPS/JSON v1 使用单事件请求，UTF-8 JSON body 最大 256 KiB，应用层不支持分片和压缩。请求处理时限 5 秒；超时或限流只返回失败/可重试结果，不得确认业务受理。
12. 开发设备证书使用 P-256/ES256；设备请求同时通过 TLS 1.2 及以上 mTLS 和 JWS 消息签名。签名覆盖 HTTP 方法、版本化路径、tenant、terminal、messageId、localSeqNo、issuedAt、nonce 和原始 body 的 SHA-256。生产算法须在硬件/CA 联测后评审，国密设备不通过降级或忽略签名接入。
13. `issuedAt` 允许服务端时钟偏差 ±120 秒，nonce 使用至少 128 bit 随机数并保留 10 分钟；每次重试生成新 nonce 和签名，保持 messageId、localSeqNo 和 body digest 不变。事件发生时间 `occurredAt` 可早于上传时间，不使用其代替请求 freshness 校验。
14. 同一设备按 5 请求/秒、突发 20 请求作为开发限流起点，返回 HTTP 429 并带可重试语义。它不是容量承诺；生产全局限流需结合入口设备网络和阶段 3 容量结果单独评审。
15. 证书及设备状态按以下顺序管理：

| 对象/状态 | 允许操作 | 安全效果 |
|---|---|---|
| 未登记 | CA/provisioning authority 验证链、用途、租户和设备归属后登记 | 创建 `REGISTERED` 设备和 `CURRENT` 证书记录；设备不能上报业务事件 |
| `REGISTERED` | 设备完成 mTLS、JWS proof-of-possession 和 tenant/terminal 绑定后激活 | `/activation` 使用当前未过期证书验证 ES256 JWS、请求路径、租户/终端、messageId、localSeqNo、issuedAt、nonce 和原始 body 摘要；proof identity 与 body digest 持久化并占用统一设备序号，设备状态转为 `ACTIVE`、游标推进和激活审计同事务提交，管理 API 不能直接激活 |
| `ACTIVE` | 管理员停用、吊销或证书轮换 | 停用立即拒绝设备请求；吊销不可逆；轮换立即替换证书并回到 `REGISTERED` |
| `SUSPENDED` | 管理员恢复到 `REGISTERED`，设备重新完成 proof-of-possession；或吊销/轮换 | 不允许直接接收业务事件；恢复不复用此前的激活证明 |
| `REVOKED` | 无恢复或原 terminalId 复用操作 | 所有关联证书历史标为 `REVOKED`；替换硬件使用新 terminalId 和新凭证 |
| 证书 `CURRENT` | 轮换后转为 `REPLACED` 并记录 `overlap_until`，设备吊销后转为 `REVOKED` | 旧指纹最多 900 秒只对 ACTIVE 设备有效，之后永久保留但不可重新绑定 |

16. 设备请求的幂等身份为 `(tenantId, terminalId, localSeqNo)`，消息传输身份为 `(tenantId, terminalId, messageId)`。同 key、同 digest 返回原确认；同 key 异 digest、或同 messageId 配不同序号/摘要返回 409 并写安全审计，不覆盖原数据。序号缺口保留为可查询状态，不据此确认消费或权限业务结果。

### 入口矩阵

| 入口 | 当前/目标地址 | 身份与授权 | 网络/路由 | 默认 |
|---|---|---|---|---|
| 设备协议 v1 | 专用 TLS listener `8090`，`/api/device/v1/**`；由 `onecard.device.protocol.listener.enabled` 显式开启 | TLS 1.2 最低版本并优先 TLS 1.3；mTLS 设备证书指纹绑定 + JWS；租户和 terminal 从登记记录确认 | 不经过普通 Gateway；Compose 不发布 host port。正式站点 VPN/VLAN 和防火墙路径尚未验收 | 默认关闭；启用时必须提供独立 PKCS12 key/trust store 和密码 |
| 管理 API | 当前服务端口 `8089`，`/api/device/management/v1/**` | OIDC issuer/audience、`onecard.device.registry.manage`、allowlisted `azp`、匹配 `tenant_id` | `onecard-private`；普通 Gateway 无路由；debug override 仅可绑定 `127.0.0.1` | `onecard.device.registry.enabled=false` |
| 服务间登记查询 | 当前服务端口 `8089`，`/api/device/internal/v1/**` | OIDC issuer/audience、`onecard.device.registry.read`、allowlisted `azp`、匹配 `tenant_id` | `onecard-private`，不得经过用户 Gateway | `onecard.device.internal.registry-read.enabled=false` |
| Actuator | 当前服务端口 `8089/actuator/{health,info,prometheus}` | 返回最少健康/指标信息，不返回配置、线程转储或用户数据 | 仅 `onecard-private`，不由 Gateway 转发或 host 发布；Categraf 在此私有网络抓取 | 应用默认暴露清单固定为 `health,info,prometheus` |
| 厂商网关/MQTT | 尚无已接受的路径或端口 | 未定义的 header、来源 IP 和 MQTT 用户名不能证明设备身份 | 未完成供应商协议及终止位置评审前不得创建路由/监听 | 关闭 |

开发和运维 profile 当前采用以下关闭值。

```yaml
onecard:
  device:
    registry:
      enabled: false
    internal:
      registry-read:
        enabled: false
```

设备协议 v1 的 body、时限、freshness、nonce 和速率上限是本 ADR 的实现约束，应用配置项已落入 `application.yml` 的环境变量映射。listener 和设备级令牌桶限流默认关闭，启用 listener 时必须同时配置 key/trust store，不能使用管理端口承载设备 TLS。

### 威胁模型与残余风险

| 威胁 | 开发基线控制 | 未关闭事项 |
|---|---|---|
| 伪造或克隆 terminalId | mTLS peer fingerprint 必须匹配登记证书；租户和 terminal 从证书登记记录取得 | 真实 CA、设备安全芯片和密钥不可导出能力待硬件联测 |
| 证书泄露或设备丢失 | 单设备停用/吊销、指纹历史不可复用、吊销审计 | 生产吊销传播时延和现场处置 SLA 待确定 |
| 请求重放或序号回退 | JWS + freshness + nonce 去重；messageId/localSeqNo 唯一及 digest 冲突拒绝 | 设备可信时钟和持久单调计数器待联测 |
| 跨租户调用或管理越权 | OIDC `aud`/scope/allowlist/tenant claim；设备身份使用 registry 绑定 | 生产 IdP client/claim 映射待审批 |
| 大报文或请求洪泛 | 256 KiB 限制、5 秒 deadline、每设备 rate limit、超限失败 | 全局边缘限流及阶段 3 压力容量仍待验证 |
| 伪造厂商身份 header | 不信任任意设备身份 header 或转发来源 IP | 厂商网关断言必须另行定义证书、签名、有效期和设备绑定 |
| 测试凭证进入生产 | 测试 CA 与生产 CA 分离，私钥仅由模拟器/硬件持有 | Secret 注入、轮换和审计由部署任务验收 |

### 替代方案

- 普通 Gateway 用户路由不承载设备协议，避免复用师生 OIDC 会话并隔离设备突发流量。
- 暂不接入 MQTT、厂商私有二进制协议或信任未经签名的网关 Header，因为协议终止位置、客户端认证能力和报文语义尚无真实设备证据。
- v1 采用短期、可配置的新旧证书重叠认证，兼顾设备证书切换和吊销风险；旧证书窗口不会延长证书本身有效期，停用/吊销会立即阻断新旧证书。

## 后果

- 设备管理和设备连接形成不同安全边界。设备注册成功不等于设备已通过密码学证明，也不代表设备可接收业务命令。
- 开发切片可以用 HTTPS/JSON、测试证书、H2 和 RocketMQ 模拟完成，但不能据此宣称真实厂商协议或生产设备认证通过。
- 测试和生产的 CA、网络入口、消息 ACL/TLS、租户授权配置必须分离。设备端口不对普通用户 Gateway 暴露。
- `REGISTERED` 设备在有效激活证明完成前保持关闭。管理员恢复 `SUSPENDED` 设备时只返回 `REGISTERED`，必须以当前设备序号游标重新完成 proof-of-possession。阶段 6 离线支付和阶段 7 门禁/核验决策继续由其各自服务所有。
- RocketMQ 的 at-least-once 语义要求消费者和 DLQ 回放处理重复、乱序、延迟、进程重启和未知结果。

## 重新评审条件

- 厂商确认设备协议、协议终止位置、消息格式和设备型号后，增加协议适配 ADR 和真实兼容测试。
- 厂商或学校确认生产 CA、PSAM/安全芯片、密钥轮换、丢失设备吊销和 TLS 网络路径后，评审设备激活及证书轮换策略。
- 生产网络分段、RocketMQ ACL/TLS 和真实消费者压测完成后，评审设备入口与队列的生产启用条件。

