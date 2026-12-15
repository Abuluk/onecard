# Local Docker stack

Run from the repository root in PowerShell:

```powershell
.\scripts\start-docker.ps1
```

The script creates `.env.docker` once with local Nacos and database credentials,
runs `mvnw clean package`, builds the application images, and starts all
application, RocketMQ, and monitoring containers. The default profile disables
business database connections so it can run without OceanBase. The ignored
environment file is separate from the root
`.env`, which may contain settings for another Docker host. Keep `.env.docker`
while preserving the Compose volumes.

To enable OceanBase, the eight business schemas, and Flyway migrations, run
`.\scripts\start-docker.ps1 -IncludeOceanBase` with at least 16 GiB allocated
to Docker. OceanBase startup is followed by an idempotent initializer that
creates an isolated schema and application/migration users for each business
service. Each service applies its bundled Flyway migrations before becoming
healthy. MySQL and Redis remain private dependencies for N9E only.

Use the same script to inspect or stop the stack:

```powershell
.\scripts\start-docker.ps1 status
.\scripts\start-docker.ps1 down
```

If the stack was started with `-IncludeOceanBase`, pass the same switch to
`status` and `down` so Compose uses the matching configuration.

`down` preserves named data volumes. `docker compose down --volumes` deletes
the local database, broker, registry, and monitoring data.

The OceanBase mode requires at least 16 GiB for the database, JVM services, and
monitoring. OceanBase itself has a 10 GiB container limit and requires 9 GiB
for its configured observer memory. The default database-disabled stack uses a
single development instance of each component. It publishes Gateway on
`127.0.0.1:8081`, N9E on `127.0.0.1:17000`, and GreptimeDB on
`127.0.0.1:4000`. Nacos, business databases, RocketMQ, and Valkey have no host
ports. Business service ports are reachable only from the Compose network.

To publish business service ports to loopback for local debugging, use:

```powershell
docker compose --project-name onecard-local --env-file .env.docker `
  -f deploy/monitoring/docker-compose.yml `
  -f deploy/monitoring/docker-compose.stateless.yml `
  -f deploy/monitoring/docker-compose.debug.yml up --build -d
```

## RocketMQ-backed features

The broker starts by default on the private Compose network. Application
producers and consumers remain disabled until their per-service ACL secrets,
client certificates, and broker ACL are configured. This follows the
RocketMQ security setup in [`docs/ops/phase5-device.md`](../../docs/ops/phase5-device.md).
Do not set the outbox or consumer flags to `true` against the default
development broker.

## API documentation

The optional Knife4j proxy listens on loopback port 8180:

```powershell
docker compose --project-name onecard-local --env-file .env.docker `
  -f deploy/monitoring/docker-compose.yml `
  -f deploy/monitoring/docker-compose.stateless.yml `
  --profile api-docs `
  up --build -d onecard-gateway onecard-api-docs
```

The API Gateway and services use the `dev` Spring profile. The Compose file
does not include an OIDC identity provider or frontend application. Configure
the identity provider and service credentials through the development Nacos
DataIds before exercising authenticated business requests. POS and access
terminal applications are built and deployed separately.

N9E's Prometheus-like query endpoint is `http://greptimedb:4000/v1/prometheus`.
Its write endpoint is `http://greptimedb:4000/v1/prometheus/write`. Keep
N9E data sources, dashboards, and alert templates under `n9e/`. Runtime data
for GreptimeDB and Categraf stays out of version control.
