# 独立门禁部署试验

该 Compose 只启动 openGauss、设备服务和门禁服务，不启动 OceanBase、Nacos、RocketMQ，也不连接一卡通其他业务服务。两个服务把数据写入同一个 openGauss 实例的独立 schema，使用 Flydb 0.3.12 Java API 执行各自的 openGauss 迁移目录。openGauss 镜像来自 openGauss 官方在 Quay 的镜像仓库，并按 digest 固定版本，国内访问 Docker Hub 失败时可使用该源。

## 启动

在仓库根目录执行：

```powershell
Copy-Item deploy/access-standalone/.env.example deploy/access-standalone/.env
```

编辑 `.env`，填写数据库密码、身份提供方 issuer/JWK/token 地址，以及 Keycloak 中 `onecard-access-to-device` 客户端的 secret。为 `ACCESS_DEVICE_EVENT_SHARED_SECRET` 配置独立随机 32 字节密钥，用于设备 outbox 向门禁服务传送门禁事件的 HMAC 签名。服务端容器必须能访问身份提供方配置的地址。管理员浏览器令牌需要包含 `onecard-access-admin` 或 `onecard-admin` realm role，且租户 ID 与 `ONECARD_TENANT_ID` 一致。

```powershell
.\mvnw.cmd -pl services/onecard-device-service,services/onecard-access-service -am -DskipTests package
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml up -d --build
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml ps
```

服务地址为 `http://localhost:18088` 和 `http://localhost:18089`，openGauss 映射到 `localhost:15432`。端口可用 `.env` 中的 `ACCESS_HOST_PORT`、`DEVICE_HOST_PORT`、`OPENGAUSS_HOST_PORT` 修改。

## 启动前端和门禁管理端

独立前端只包含门禁管理工作区。它始终要求 Keycloak 登录并调用独立部署的门禁服务与设备服务，不加载个人服务、综合管理或门禁演示数据。

在仓库根目录配置前端独立启动环境：

```powershell
Copy-Item frontend/.env.standalone.example frontend/.env.standalone.local
```

示例配置将 `VITE_PORTAL_MODE=access` 和 `VITE_DEMO_MODE=false` 固定为独立门禁模式。Vite 代理将 `/api/*` 转发到门禁服务，将 `/api/device/*` 转发到设备服务，浏览器请求保持同源。

门禁页面不再读写浏览器内的模拟门点、人员、门组、门卡或通行记录。页面通过接口查询和修改独立门禁服务数据，设备模拟器使用本机 mTLS 通道执行设备协议联调。

设备注册表位于“设备管理”页面，开发模拟器位于单独的“开发模拟器”页面。启用本机 mTLS 联调时，先运行 `scripts/prepare-device-simulator.ps1` 生成被忽略的证书目录，在 `.env` 中配置 `DEVICE_PROTOCOL_LISTENER_ENABLED=true`、证书密码和证书目录，然后使用 simulator profile 启动协议桥：

```powershell
docker compose --project-name onecard-access-standalone-flydb --profile simulator --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml up -d onecard-device-service onecard-device-protocol-bridge
```

该 profile 只为开发联调启动 18090 mTLS TCP 桥，设备管理页面和门禁业务接口不依赖该页面。

```powershell
Set-Location frontend
npm ci
npm run dev:standalone
```

打开 `http://127.0.0.1:5173/`，会直接进入门禁管理并要求 Keycloak 登录。浏览器令牌需持有 `onecard-access-admin` 或 `onecard-admin` realm role。设备模拟器位于门禁管理菜单中，使用本机 mTLS 测试通道。

独立部署前端静态资源时运行 `npm run build:standalone`，生成的文件位于 `frontend/dist-standalone/`。Web 服务器需将单页应用路径回退到 `index.html`，并将 `/api` 与 `/api/device` 分别代理到上述门禁和设备服务。

配置 `VITE_OIDC_URL`、realm 和 client ID。前端请求 `openid onecard-api`，令牌需要携带后端要求的 audience。后端服务客户端 `onecard-access-to-device` 需要启用 `onecard-api`、`onecard.device.registry.read`、`onecard.device.access-snapshot.manage` 和 `onecard.device.access-capability.manage` scope，并在令牌中包含 `tenant_id=default`。浏览器侧 `VITE_OIDC_URL` 与容器侧 JWK、token 地址可以分别使用可达地址，令牌中的 issuer 需与两个后端配置一致。

## 停止和资源查看

```powershell
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml stop
docker stats --no-stream
```

命名数据卷会保留数据库和门禁快照签名密钥。确认数据不再需要后，再单独删除该项目的 `onecard-access-standalone-flydb_opengauss_data` 和 `onecard-access-standalone-flydb_access_snapshot_keys` 卷。

## 迁移与验证边界

- openGauss 初始管理员 `omm` 被禁止远程连接，该试验使用镜像初始化的 `gaussdb` 账号。正式环境应改用独立的迁移账号和应用账号，并限制 schema 权限。
- 认证仍由外部 OIDC 服务提供。Compose 不包含 Keycloak，身份提供方需为 `onecard-access-to-device` 配置 client credentials 和 `onecard.device.registry.read`、`onecard.device.access-snapshot.manage`、`onecard.device.access-capability.manage` scope。设备通行事件通过独立 HMAC 密钥签名投递，不依赖消息队列。
- Compose 使用 openGauss 官方容器的 7.0.0-RC3 镜像。此配置用于部署验证，不能代替目标环境的生产版本认证和压力测试。
- Flydb 内置 openGauss 方言。服务沿用 Spring Boot 创建的 PostgreSQL JDBC DataSource，profile 内通过 Flydb API 在 Spring 数据初始化依赖链中迁移。
- 初始化脚本先创建两个服务 schema。迁移文件副本只将 MySQL 的 `LONGTEXT` 改成 PostgreSQL 兼容的 `TEXT`，原 MySQL/OceanBase 迁移保持不变。
- 本机已用 openGauss 7.0.0-RC3 实例完成容器验证，设备服务 Flydb 迁移记录到 V19，门禁服务记录到 V21。重启服务后迁移记录未增加，两个服务健康检查均返回 HTTP 200。该结果覆盖当前试验镜像和迁移集，不代表其他 openGauss 版本的厂商认证。
