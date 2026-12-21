# 独立门禁部署试验

该 Compose 只启动 openGauss、设备服务和门禁服务，不启动 OceanBase、Nacos、RocketMQ，也不连接一卡通其他业务服务。两个服务把数据写入同一个 openGauss 实例的独立 schema，使用 Flydb 0.3.12 Java API 执行各自的 openGauss 迁移目录。openGauss 镜像来自 openGauss 官方在 Quay 的镜像仓库，并按 digest 固定版本，国内访问 Docker Hub 失败时可使用该源。

## 启动

在仓库根目录执行：

```powershell
Copy-Item deploy/access-standalone/.env.example deploy/access-standalone/.env
```

编辑 `.env`，填写数据库密码、身份提供方 issuer/JWK/token 地址，以及 Keycloak 中 `onecard-access-to-device` 客户端的 secret。服务端容器必须能访问身份提供方配置的地址。管理员浏览器令牌需要包含 `onecard-admin` realm role，且租户 ID 与 `ONECARD_TENANT_ID` 一致。

```powershell
.\mvnw.cmd -pl services/onecard-device-service,services/onecard-access-service -am -DskipTests package
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml up -d --build
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml ps
```

服务地址为 `http://localhost:18088` 和 `http://localhost:18089`，openGauss 映射到 `localhost:15432`。端口可用 `.env` 中的 `ACCESS_HOST_PORT`、`DEVICE_HOST_PORT`、`OPENGAUSS_HOST_PORT` 修改。

## 启动门禁管理前端

先按上面的步骤启动后端。后端 `.env` 中的 `OIDC_ISSUER_URI` 和 `ACCESS_OIDC_ISSUER_URI` 应设置为同一个身份提供方 issuer。JWK 和 token 地址要能从 Docker 容器访问，`onecard-web` 客户端需要允许前端回调地址 `http://127.0.0.1:5173/*`，并给管理员用户分配 `onecard-admin` realm role。

在仓库根目录配置前端独立模式：

```powershell
Copy-Item frontend/.env.standalone.example frontend/.env.standalone.local
```

编辑 `frontend/.env.standalone.local` 的 OIDC 地址、realm 和 client ID，使其指向同一个身份提供方。Keycloak 中 `onecard-api` 是 `onecard-web` 的可选 client scope，前端必须请求 `openid onecard-api`，使 API 令牌携带后端要求的 audience。服务客户端 `onecard-access-to-device` 也需要启用 `onecard-api`、`onecard.device.registry.read`、`onecard.device.access-snapshot.manage` scope，并在令牌中包含 `tenant_id=default`。前端 `VITE_OIDC_URL` 是浏览器可访问的地址，后端 `ACCESS_OIDC_*` 和 `OIDC_*` 可以用容器可访问的地址，只要 token 中的 issuer 与两个后端配置一致。使用本机 Keycloak 容器时，示例配置使用 `http://127.0.0.1:18080` 作为 issuer，并从容器经 `host.docker.internal:18080` 访问 JWK 和 token 端点。

```powershell
Set-Location frontend
npm ci
npm run dev:standalone
```

打开 `http://127.0.0.1:5173/access/doors` 并使用有 `onecard-admin` 角色的账号登录。独立模式关闭演示数据、默认打开门禁配置，并将其他路由导回门禁页。Vite 将 `/api/*` 转发到门禁服务，将 `/api/device/*` 转发到设备服务，因此浏览器请求保持同源。门禁资产和策略页接入真实后端。独立后端尚无门组管理、通行记录查询和设备 mTLS 模拟入口，这些页面在完整开发模式中保留。

## 停止和资源查看

```powershell
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml stop
docker stats --no-stream
```

命名数据卷会保留数据库和门禁快照签名密钥。确认数据不再需要后，再单独删除该项目的 `onecard-access-standalone-flydb_opengauss_data` 和 `onecard-access-standalone-flydb_access_snapshot_keys` 卷。

## 迁移与验证边界

- openGauss 初始管理员 `omm` 被禁止远程连接，该试验使用镜像初始化的 `gaussdb` 账号。正式环境应改用独立的迁移账号和应用账号，并限制 schema 权限。
- 认证仍由外部 OIDC 服务提供。Compose 不包含 Keycloak，身份提供方需为 `onecard-access-to-device` 配置 client credentials 和 `onecard.device.registry.read`、`onecard.device.access-snapshot.manage` scope。
- Compose 使用 openGauss 官方容器的 7.0.0-RC3 镜像。此配置用于部署验证，不能代替目标环境的生产版本认证和压力测试。
- Flydb 内置 openGauss 方言。服务沿用 Spring Boot 创建的 PostgreSQL JDBC DataSource，profile 内通过 Flydb API 在 Spring 数据初始化依赖链中迁移。
- 初始化脚本先创建两个服务 schema。迁移文件副本只将 MySQL 的 `LONGTEXT` 改成 PostgreSQL 兼容的 `TEXT`，原 MySQL/OceanBase 迁移保持不变。
- 本机已用 openGauss 7.0.0-RC3 实例完成容器验证，设备服务 Flydb 迁移记录到 V19，门禁服务记录到 V18。重启服务后迁移记录未增加，两个服务健康检查均返回 HTTP 200。该结果覆盖当前试验镜像和迁移集，不代表其他 openGauss 版本的厂商认证。
