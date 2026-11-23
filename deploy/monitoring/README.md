# Monitoring

Start the local application and monitoring stack with:

```powershell
cd ../..
./mvnw.cmd clean package
if (Test-Path .env) { throw 'Keep the existing .env and update its Nacos token manually.' }
$token = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
@(
  "NACOS_AUTH_TOKEN=$token"
  "NACOS_AUTH_IDENTITY_KEY=serverIdentity"
  "NACOS_AUTH_IDENTITY_VALUE=onecard-local"
) | Set-Content .env -Encoding ascii
docker compose --env-file .env -f deploy/monitoring/docker-compose.yml up --build
```

The default stack publishes only the API Gateway and monitoring endpoints to
the host, all bound to loopback. To connect to business services directly for
local debugging, explicitly add the debug override:

```powershell
docker compose --env-file .env -f deploy/monitoring/docker-compose.yml -f deploy/monitoring/docker-compose.debug.yml up --build
```

The Compose file includes Nacos 3.1.1, all eight business services, the API
Gateway, private Valkey rate-limit storage, and monitoring. Applications,
discovery, cache, database, and message containers use an `internal: true`
`onecard-private` network. The Gateway also joins a separate bridge network so
its host port can be published on loopback; no other application joins that
network. Monitoring databases remain on the default network; Categraf joins
both the default and private networks to scrape private management endpoints
and send metrics to N9E. Nacos client and Console ports are not published to
the host. Nacos authentication is disabled only for this isolated development
network; do not attach untrusted containers or expose the Nacos service.
Applications use the `dev` profile, register in Nacos, and
Gateway routes use Nacos service discovery. The `test` profile remains isolated
from Nacos for unit and integration tests that do not need service discovery.
No remote DataId is required for the service skeletons. Optional development
overrides use `<spring.application.name>.yaml` in `DEFAULT_GROUP`; do not store
credentials, OIDC client secrets, or other secrets in Nacos development config.
The generated `.env` is local-only and ignored by Git; `.env.example` contains
placeholders and must not be used as a real token.
MySQL and Redis remain private to N9E. Valkey is separate, volatile counter
storage with no persistent volume and does not represent a production HA setup.
The Gateway, N9E UI, and GreptimeDB HTTP
API bind to localhost; business service ports are not published by default.

OceanBase and RocketMQ are available as optional, digest-pinned business
profiles. They are excluded from the default smoke because OceanBase requires
up to 10 GiB of container memory and the services are only needed for database
or messaging development. The OceanBase service name matches the JDBC URLs in
`.env.example`; the RocketMQ broker and nameserver stay on the private Compose
network and publish no host ports. Their named data volumes are preserved by
the stop command.

The RocketMQ broker sets `HEAP_OPTS` below its container memory limit. A
one-shot profile service initializes the named store volume for the image's
non-root UID before the broker starts. `docker compose stop` preserves these
volumes; `docker compose down --volumes` removes them.

```powershell
docker compose --env-file .env --profile business-data --profile business-messaging `
  -f deploy/monitoring/docker-compose.yml up -d onecard-oceanbase onecard-rocketmq-broker

docker compose --env-file .env --profile business-data --profile business-messaging `
  -f deploy/monitoring/docker-compose.yml stop onecard-oceanbase onecard-rocketmq-broker
```

The shared development host uses Docker over SSH and the persistent Compose
project name `onecard-dev`. OceanBase and RocketMQ remain running with the
`onecard-dev_oceanbase-data` and `onecard-dev_rocketmq-data` volumes. Re-run
`up` to check or recover these services; `stop` preserves their data. Do not
run `down --volumes` against this project during routine tests.

```powershell
$env:DOCKER_HOST = 'ssh://admin1@192.168.0.41'
$env:COMPOSE_PROJECT_NAME = 'onecard-dev'
docker compose --env-file .env --profile business-data --profile business-messaging `
  -f deploy/monitoring/docker-compose.yml up -d --wait onecard-oceanbase onecard-rocketmq-broker
```

The Nacos token from the ignored root `.env` only satisfies Compose
interpolation when the unselected Nacos service is present in the file; it is
not passed to the selected business services. SSH uses the workstation's
configured key authentication. These services have no published host ports and
remain on the private Docker network.

Local application ports:

| Module | Port |
| --- | ---: |
| API Gateway | 8081 |
| Account | 8082 |
| Transaction | 8083 |
| Payment adapter | 8084 |
| Clearing | 8085 |
| Notification | 8086 |
| Risk | 8087 |
| Access | 8088 |
| Device | 8089 |

These container ports are reachable from the Compose network. Direct host
access requires the explicit debug override above. The modules currently expose
their Actuator health and metrics endpoints. The account service's internal
routes are documented in [the account OpenAPI contract](../../docs/api/openapi/account-service.yaml)
and remain private to the Compose network.

## API 文档站点

Generate the read-only Redoc pages and start the application stack plus the
documentation site on the shared development server:

```powershell
npm ci --prefix tools/apigen
.\deploy\api-docs\build.ps1
$env:DOCKER_HOST = 'ssh://admin1@192.168.0.41'
$env:COMPOSE_PROJECT_NAME = 'onecard-dev'
$env:API_DOCS_BIND_IP = '192.168.0.41'
docker compose --env-file .env --profile api-docs -f deploy/monitoring/docker-compose.yml up -d --build --wait onecard-gateway onecard-api-docs
```

The docs site is available at `http://192.168.0.41:8180/`. Only the docs
container binds to the server LAN address. The API Gateway remains loopback
only, business services remain private, and the generated documentation UI
does not send requests to APIs. Initialize the ignored root `.env` once using
the setup command above and reuse its Nacos token for later Compose commands.
Do not regenerate the token for each deployment because Compose would restart
Nacos. The API bind address is supplied for each deployment command and is not
stored in `.env`.

The account outbox publisher is disabled by default in the development Compose
profile. To exercise it, enable `business-data` and `business-messaging`, set
`ACCOUNT_DB_ENABLED=true` and `ACCOUNT_OUTBOX_ENABLED=true`, and configure the
account database credentials. The service publishes to
`onecard-account-events` by default. Delivery is at least once; consumers must
deduplicate by `eventId`. Monitor `MANUAL_REVIEW` entries and alert on
`AccountOutboxRelay` error logs. These queries report state without selecting
event payloads:

```sql
SELECT delivery_status, COUNT(*) FROM account_outbox GROUP BY delivery_status;

SELECT event_id, operation_id, event_type, attempts, last_error, next_attempt_at
FROM account_outbox
WHERE delivery_status = 'MANUAL_REVIEW';
```

For standalone application tests without Nacos, set
`SPRING_PROFILES_ACTIVE=test`.

Run `./ci-local.ps1` for Maven verification, isolated Nacos/account startup,
registration and Nacos restart recovery checks, and the k6 health smoke. Stop the regular local
stack while preserving its data with:

```powershell
docker compose --env-file .env -f deploy/monitoring/docker-compose.yml down
```

Use `down --volumes` only when intentionally deleting local Nacos, MySQL, and
GreptimeDB data. The local CI script uses its own Compose project and removes
only that project's temporary containers and volume.

GreptimeDB write endpoint: `http://greptimedb:4000/v1/prometheus/write`.
N9E's Prometheus-like query endpoint: `http://greptimedb:4000/v1/prometheus`.

N9E data source, service dashboard, and disabled alert templates are stored as
JSON under `n9e/`; keep UI-only changes out of the source of truth.
GreptimeDB and Categraf runtime data must stay out of version control. This
local stack uses an empty MySQL root password on a private Compose network; do
not expose it outside a development machine.
