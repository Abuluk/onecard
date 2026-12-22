# 独立门禁部署试验

该 Compose 只启动 openGauss、设备服务和门禁服务，不启动 OceanBase、Nacos、RocketMQ，也不连接一卡通其他业务服务。两个服务把数据写入同一个 openGauss 实例的独立 schema，使用 Flydb 0.3.12 Java API 执行各自的 openGauss 迁移目录。openGauss 镜像来自 openGauss 官方在 Quay 的镜像仓库，并按 digest 固定版本，国内访问 Docker Hub 失败时可使用该源。

## 启动

在仓库根目录执行：

```powershell
Copy-Item deploy/access-standalone/.env.example deploy/access-standalone/.env
```

编辑 `.env`，填写数据库密码、身份提供方 issuer/JWK/token 地址，以及 Keycloak 中 `onecard-access-to-device` 客户端的 secret。服务端容器必须能访问身份提供方配置的地址。管理员浏览器令牌需要包含 `onecard-access-admin` 或 `onecard-admin` realm role，且租户 ID 与 `ONECARD_TENANT_ID` 一致。

```powershell
.\mvnw.cmd -pl services/onecard-device-service,services/onecard-access-service -am -DskipTests package
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml up -d --build
docker compose --project-name onecard-access-standalone-flydb --env-file deploy/access-standalone/.env -f deploy/access-standalone/docker-compose.yml ps
```

服务地址为 `http://localhost:18088` 和 `http://localhost:18089`，openGauss 映射到 `localhost:15432`。端口可用 `.env` 中的 `ACCESS_HOST_PORT`、`DEVICE_HOST_PORT`、`OPENGAUSS_HOST_PORT` 修改。

## 启动完整模拟工作台

前端默认以模拟数据启动，包含个人服务、综合管理和门禁管理三个工作区，不需要登录。完整工作区和设备模拟器可先用于流程验证。将 `VITE_DEMO_MODE` 设为 `false` 后，门禁概况、门点、设备、门组、人员、门卡和通行审计页面调用真实接口。

在仓库根目录配置前端独立启动环境：

```powershell
Copy-Item frontend/.env.standalone.example frontend/.env.standalone.local
```

`VITE_DEMO_MODE=true` 保持模拟数据和免登录启动。Vite 代理已配置为将 `/api/*` 转发到门禁服务，将 `/api/device/*` 转发到设备服务，供后续页面逐步接入，浏览器请求保持同源。

模拟模式下门点、控制器、门组及用户—门卡数据在页面间共享，修改只保留在当前浏览器会话。真实模式已经接入门点分页、设备清单、门组门点关联、门组成员、独立人员和门卡目录，数据会写入对应服务 schema。设备模拟器仍保留本机联调能力。

```powershell
Set-Location frontend
npm ci
npm run dev:standalone
```

打开 `http://127.0.0.1:5173/`，默认进入个人服务总览。顶部可以切换个人服务、综合管理和门禁管理，所有工作区均使用完整模拟数据，无需 OIDC 登录。设备模拟器位于门禁管理的设备模拟器菜单中。

切换到真实 OIDC 与后端数据时，再将 `VITE_DEMO_MODE` 设为 `false` 并配置 OIDC issuer、realm 和 client ID。前端请求 `openid onecard-api`，令牌需要携带后端要求的 audience。后端服务客户端 `onecard-access-to-device` 需要启用 `onecard-api`、`onecard.device.registry.read` 和 `onecard.device.access-snapshot.manage` scope，并在令牌中包含 `tenant_id=default`。浏览器侧 `VITE_OIDC_URL` 与容器侧 JWK、token 地址可以分别使用可达地址，令牌中的 issuer 需与两个后端配置一致。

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
- 本机已用 openGauss 7.0.0-RC3 实例完成容器验证，设备服务 Flydb 迁移记录到 V19，门禁服务记录到 V21。重启服务后迁移记录未增加，两个服务健康检查均返回 HTTP 200。该结果覆盖当前试验镜像和迁移集，不代表其他 openGauss 版本的厂商认证。
