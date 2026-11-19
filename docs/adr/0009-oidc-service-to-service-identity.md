# ADR-0009：服务间调用采用 OIDC Client Credentials

**状态**：开发安全基线已实现；阶段 2 的 account operation scopes 和调用方 allowlist 已配置并通过本地资源服务器集成测试；真实 Keycloak 联测覆盖 balance-read scope；生产身份提供方及业务 Feign 联测仍待完成
**日期**：2026-11-09

## 背景

阶段 1 要求服务间请求具备可验证的调用方身份和最小权限。ADR-0004 只确定用户/管理员通过 OIDC 登录，不自动建立服务身份。当前服务仍是骨架，尚无实际 Feign 客户端或内部业务端点。

## 决策

1. 阶段 1 的同步服务间 HTTP 调用使用 OAuth 2.0 Client Credentials。服务身份与用户/管理员身份分开；用户 Access Token 不作为服务调用方凭据，OIDC ID Token 不用于 API 调用。
2. 每个调用服务使用专属 client registration。接收方验证签名、issuer、有效期、面向本服务的 audience，以及获准的服务调用 scope；不同服务或权限不得共用一个宽泛的 `onecard-internal` scope。
3. Scope 采用 `onecard.<target-service>.<operation>` 命名，并由目标服务所有者维护调用方到 scope 的授权矩阵。服务调用凭据通过 Secret/环境注入，不进入代码、镜像、Nacos 配置或日志。
4. Feign 客户端启用 Spring Cloud OpenFeign OAuth2 支持，并显式配置连接/读取超时。认证服务器不可用、令牌获取失败或下游拒绝时，请求失败可见；禁止无令牌重试或伪造成功的 fallback。
5. Gateway 继续校验外部用户 Access Token。Gateway 调用服务时使用独立的 Gateway client credential；用户上下文如被业务需要，必须另行定义受信传播契约，不能把客户端提供的身份头当作已验证身份。复核入口的专用用户访问令牌及账户服务独立验证规则见 ADR-0003；该令牌表达用户授权，不作为服务身份凭据。
6. `dev` 使用阶段 0 的 Keycloak `onecard-dev` realm 作为联合测试模板；生产身份提供方、客户端登记、密钥生命周期、audience/scope 映射仍须经目标环境评审。
7. 服务仍无业务 Feign 契约，因此阶段 1 的首个认证验证使用测试专用端点/上游，不增加生产业务 API。实现覆盖合法调用、缺失/伪造 token、错误 issuer/audience、scope 不足、token endpoint 不可用和下游超时。

阶段 1 的 Keycloak 联测使用了 `onecard.account.invoke` 骨架 scope；阶段 2 已以 [ADR-0012](0012-account-v1-ledger-and-authorization-rules.md) 的六类 operation scope 取代该宽泛 account scope。account 服务对每个 HTTP operation 同时校验所需 scope 和 JWT `azp` 调用 client allowlist；Keycloak 开发模板只向获批调用 client 附加对应的可选 scope。risk 服务仍使用 `onecard.risk.invoke`。开发资源服务器配置指向 `onecard-dev` realm，生产 profile 要求显式配置 issuer、JWKS URI、目标服务 audience 和调用 client allowlist。transaction-service 的真实 Keycloak test-only Feign probe 验证 client-credentials token、account audience、`onecard.account.balance.read` scope 和 `traceparent` 传播。`apis/` 的生产 Feign 契约和真实 account 业务端点仍在阶段 2 实现中；框架联测不代表资金业务调用已接通。

### 开发 Compose 网络边界（2026-11-11）

- 八个业务服务、Gateway、Nacos、Valkey 及可选 OceanBase/RocketMQ 均加入 `internal: true` 的 `onecard-private` 网络；业务服务默认不发布宿主端口。
- Gateway 另加入仅供其自身使用的 `onecard-ingress` bridge，并只将 `8081` 绑定到宿主机 `127.0.0.1`。目标 Docker Engine 29.6.2 实测表明，位于 Docker internal bridge 的容器不会获得请求的宿主端口映射；相同端口在普通 bridge 上可以发布。让 Gateway 双网接入保留私网业务连通，同时提供受限的开发入口。
- Categraf 加入监控 default 网络和 `onecard-private`，用于抓取私有管理端点并向 N9E 写入指标；N9E 的数据库和监控存储仍只在 default 网络。
- Compose YAML/JSON 断言覆盖所有 OneCard 服务的私网归属、Gateway ingress 独占和 loopback 绑定、默认无业务端口映射以及 debug profile 恰好九个 loopback 应用端口。目标机恢复 smoke 已验证九个应用健康、停止/恢复后 9/9 Nacos 注册、Gateway 匿名请求 401 和实际端口映射。
- 从运行 smoke 的工作站直连 `192.168.0.41:8081` 也无法建立 TCP 连接；Docker inspect 同时确认映射地址为 `127.0.0.1`，因此不是仅靠目标主机防火墙推断隔离。
- 这只定义开发 Compose 的容器网络边界，不代替生产网络策略、防火墙规则或工作负载安全审查。

## 备选方案

- 服务间 mTLS：可在传输层认证工作负载，但需要证书签发、轮换和信任根运维；当前阶段暂不选为开发基线。
- 仅依赖 Nacos 注册或内网可达：无法证明调用方身份，不满足最小权限要求。
- 转发外部用户 token 作为服务身份：无法区分用户与调用服务，不采用。

## 后果

- 所有实际 Feign 客户端必须有对应的 OAuth2 client registration、目标端资源服务器校验和权限测试；不能因为当前没有调用就将未来默认设为匿名。
- transaction-service 的 dev client secret 缺省为空，不能成功向 IdP 认证；在注入有效 secret 前，实际调用保持失败关闭。生产 profile 要求显式提供 token URI、client ID 和 secret。
- account/risk 服务只允许通过各自 audience、operation scope 和授权 client 身份的 JWT 访问业务路由；health/info/prometheus 端点保留给容器内探针和采集器。
- Gateway 与服务间身份凭据需要分开轮换；用户身份在下游的传递方式须在首个依赖用户主体的业务契约设计前确定。
- 该开发选择不构成生产身份提供方或服务授权矩阵批准。

## 来源

- [OAuth 2.0 Authorization Framework, RFC 6749](https://www.rfc-editor.org/rfc/rfc6749)：Client Credentials grant。
- [Spring Cloud OpenFeign Features](https://docs.spring.io/spring-cloud-openfeign/reference/spring-cloud-openfeign.html)：OAuth2 token interceptor 的依赖与 `spring.cloud.openfeign.oauth2.enabled` 配置。
- [ADR-0004：用户与管理员身份采用 OIDC](0004-oidc-user-and-admin-identity.md)：开发 Keycloak issuer 与用户/管理员 token 边界。
