# OneCard Platform

Spring Cloud monorepo for the eight backend services listed in
[`docs/微服务划分.md`](docs/微服务划分.md). Backend service modules live under
`services/`, POS-side applications and processes live under `terminals/`, and
shared Feign contracts live under `apis/`.
The current service responsibilities and Mermaid function map are in
[`docs/系统介绍.md`](docs/系统介绍.md).

Prerequisites are JDK 25, the checked-in Maven wrapper, Docker Compose v2, and
k6 for the full local smoke. Build and test all modules:

```powershell
./mvnw.cmd --batch-mode --no-transfer-progress verify
```

Start the local services and monitoring stack after building:

```powershell
docker compose -f deploy/monitoring/docker-compose.yml up --build
```

Before first startup, create an ignored local `.env` with a Nacos token as
described in [`deploy/monitoring/README.md`](deploy/monitoring/README.md).

Run the complete Windows local gate with `./ci-local.ps1`. It runs Maven
`clean verify`, starts an isolated Nacos/account Compose project, checks the
account's healthy registration in Nacos, runs the account health smoke, and
removes only that test project. The regular PR workflow runs the same Maven
Gateway proxy/security tests and builds/scans all application images. The
PR and manual platform workflows also check runtime Nacos registration.

The local Compose stack uses the `dev` profile and Nacos service discovery. It
is for development only; `test` disables Nacos for isolated test runs.
See [`docs/项目说明.md`](docs/项目说明.md) for module conventions and
[`deploy/monitoring/README.md`](deploy/monitoring/README.md) for service URLs.
The ordered implementation stages and their test/performance gates are in
[`docs/开发阶段规划.md`](docs/开发阶段规划.md).

The current Compose stack starts runnable service skeletons and monitoring.
Its MySQL and Redis instances are private to N9E. Nacos is private to the
Compose network; a business database, cache, and message broker are not part of
the local stack yet.

When adding a service, add its Maven module, application profiles, Dockerfile,
API contract module, gateway route, Compose health check, Categraf scrape entry,
and N9E alert/dashboard changes together.
