# Scripts

Root PowerShell scripts (`ci-local.ps1`, `cd-local.ps1`, and `deploy.ps1`)
remain the Windows entry points. Add cross-platform build, migration, or
deployment automation here when the target environment is selected.

`oceanbase-account-smoke.ps1` starts a disposable OceanBase CE 4.4.2-lts
container pinned by digest and runs the account and transaction services'
Spring JDBC/Flyway integration tests against separate schemas and four
separately privileged users. It creates no persistent Docker volume and removes the container after
the run. Run it with JDK 25 and a Docker engine with at least 10 GiB available
memory; do not run it on a shared host under memory or disk pressure.
Invoke it from the repository root with `powershell -ExecutionPolicy Bypass
-File scripts/oceanbase-account-smoke.ps1`.

Add `-DeviceSchemaSmoke` to create a separately privileged `onecard_device`
schema and run the device service migration test through V16, including the
offline policy table. A compact local run can combine it with `-CiProfile`
when the Docker engine has the corresponding memory budget.

For the selected development server, use its Docker engine over SSH and forward
the database port back to the local JDK 25 test runner:

```powershell
$env:JAVA_HOME = "D:\Program Files\Java\jdk-25.0.4.1"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
pwsh -File scripts/oceanbase-account-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41" `
  -SshTarget "admin1@192.168.0.41"
```

Remote mode creates a temporary Docker context, publishes OceanBase on the
server loopback interface only, and removes the context, SSH tunnel, and
uniquely named database container when the run ends.

`business-profiles-smoke.ps1` can run the pinned RocketMQ health/restart smoke
on a local Docker context or the selected development server. Add
`-TestAccountOutboxPublisher` to run isolated account outbox relay and producer/
consumer tests inside the temporary Compose network. The runner image is
digest-pinned and uses JDK 25, matching the repository build.

```powershell
pwsh -File scripts/business-profiles-smoke.ps1 `
  -DockerHost '' `
  -LocalDockerContext desktop-linux `
  -Profiles business-messaging `
  -TestAccountOutboxPublisher
```

`valkey-rate-limit-smoke.ps1` starts a disposable Valkey 9.1.3 instance pinned
by digest and runs Gateway HTTP tests for the 60-read and 10-write rolling
minute limits, per-subject isolation, and standard `429` responses. Run it
with JDK 25 and Docker; the remote form uses the selected development server:

```powershell
pwsh -File scripts/valkey-rate-limit-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41" `
  -SshTarget "admin1@192.168.0.41"
```

The Valkey container has no persistent volume, binds only to the server loopback
address, and is removed with its temporary Docker context and SSH tunnel.

`nacos-config-refresh-smoke.ps1` builds the account service and verifies remote
Nacos import and live refresh by publishing two temporary values to
`onecard-account-service.yaml`. Its config probe is disabled by default and only
exists with the `dev` profile. The script removes its Nacos config, containers,
volume, image tag, and temporary Docker context.

```powershell
pwsh -File scripts/nacos-config-refresh-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41" `
  -SshTarget "admin1@192.168.0.41"
```

`phase1-oidc-performance-smoke.ps1` creates an isolated Keycloak 26.8.1 realm
with a one-hour access-token lifetime for the duration of the test, real
Gateway and account-service containers, and a loopback-only stub upstream on
the development server. It verifies user and service JWT claims, account scope
enforcement, transaction-service client credentials, trace propagation, and a
paced k6 load slightly above 3,200 requests per minute at 50/100/250/500 VUs,
with a request-count threshold that requires at least 3,200 requests per minute.
The 500-VU stage runs for 30 minutes by default. Each stage enforces HTTP errors below 1%,
p95 below 500 ms, and checks above 99%; these are development test thresholds,
not production SLOs. Remote mode runs the pinned k6 2.3.0 Linux binary on the
development server after verifying its SHA-256, so load traffic does not cross
the SSH tunnel. Reports and raw metrics, including load-generator resources,
are written to a unique directory under `artifacts/`. Remote mode reuses a
local cached archive only when its pinned SHA-256 matches and limits fallback
downloads to 90 seconds.

```powershell
pwsh -File scripts/phase1-oidc-performance-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41" `
  -SshTarget "admin1@192.168.0.41" `
  -Duration 30m
```

The PR workflow also imports `tests/keycloak/onecard-dev-realm.json` into an
isolated Keycloak container, generates a one-run service client secret, and
runs `ServiceClientCredentialsKeycloakIntegrationTest`. It removes Keycloak at
the end of the step group and uploads its startup log only on failure.

`prod-config-fail-closed-smoke.ps1` builds all eight services and the Gateway,
then starts each with the `prod` profile pointed at an unused loopback Nacos
port. All nine processes must exit unsuccessfully within 60 seconds and identify
the missing Nacos configuration in their logs. It does not connect to or alter
the shared Nacos server.

`database-fail-closed-smoke.ps1` explicitly enables Flyway for account,
transaction, and clearing, disables optional Nacos imports, and points each
service at an unused loopback database port. All three applications must fail
startup with a database connectivity/migration error rather than run without
their configured database.

`platform-recovery-smoke.ps1` builds and starts all nine applications in an
isolated Compose project, verifies their Nacos registrations, stops and
restarts all nine applications, restarts Nacos and the account service, and
checks that the Gateway host port is published only on loopback and returns
`401` for an anonymous protected request. Remote mode also checks that the
smoke runner cannot connect to port `8081` through the target host's LAN
address. It removes the project volumes,
images, temporary Docker context, and SSH tunnel.
Run it against the selected development server with:

```powershell
pwsh -File scripts/platform-recovery-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41" `
  -SshTarget "admin1@192.168.0.41"
```

`business-profiles-smoke.ps1` starts OceanBase and/or RocketMQ in an isolated
project, waits for their health checks, verifies that
the RocketMQ broker returns to healthy after a stop/start within 180 seconds,
and runs `SELECT 1` against OceanBase with a bounded retry for tenant
initialization. RocketMQ recovery currently covers the broker process only;
there is no Phase 1 business producer or consumer to verify message delivery
or business degradation.
If a pinned image is missing on the target, it
exports the matching digest from the local Docker context and loads it on the
target before startup. It removes the temporary volumes and Docker context after
the run. Select one service group with `-Profiles business-data` or
`-Profiles business-messaging` when testing them separately. The regular
local stack starts both services by default.

```powershell
pwsh -File scripts/business-profiles-smoke.ps1 `
  -DockerHost "ssh://admin1@192.168.0.41"
```
# Phase 3 Risk Identity Smoke

Run `./scripts/phase3-risk-identity-smoke.ps1 -SshTarget <user@host>` from the repository root.
The script creates an isolated Keycloak realm and account schema, checks the real
`onecard-risk-to-account` client against the account service, and removes its
temporary containers, credentials, and schema afterwards. It requires the existing
development OceanBase, private Docker network, Keycloak image, and phase 2 account
image. The test creates only synthetic account and card records. The account image
version must be considered when interpreting the results; this smoke exercises
account and card status reads rather than the full transaction workflow.

# Phase 3 Review Message Smoke

Run `./scripts/phase3-review-mq-smoke.ps1 -SshTarget <user@host>` from the
repository root. The script starts an isolated RocketMQ nameserver and broker
on the existing development network, forwards their ports over SSH, and removes
the temporary resources afterward. An account test commits a review and sends
its outbox event through the broker to the transaction consumer. A second test
injects a transient consumer failure and sends a duplicate event, checking retry
and a single persisted result. Both databases use H2 by default; `-OceanBase`
creates and removes two isolated schemas on the development OceanBase using its
local development administrator. Transaction-side account and risk calls are
simulated. Broker authentication is not validated.
The script creates a one-run Ed25519 keypair and verifies the signed account
outbox event through the real broker; the temporary private key is not retained.

`phase3-review-user-identity-smoke.ps1 -SshTarget <user@host>` starts an
isolated Keycloak realm with temporary users and runs the account service user
authorization and risk management user integration tests. With `-OceanBase`,
the risk test uses an isolated OceanBase schema with a DML-only runtime user
and a separate migration identity. It checks personal audit, idempotent rule
publication and rollback, conflicting reuse, and rejection of an ordinary user.
The account review identity test still uses H2. The realm enables direct grants only for this
test fixture; it does not establish the production user login flow.

`phase3-review-oceanbase-fault.ps1 -SshTarget <user@host>` stops and restarts
the shared development OceanBase container after an isolated review transaction
has written its journal and outbox but before commit. The test retries the same
operation after recovery and checks the balance, journal, outbox, and ledger
reconciliation. All other services using that development database experience
an outage during the test. The script removes its isolated schema afterward.

`phase3-three-service.py --directory <private-directory> --duration 1800
--accounts 8000 --concurrency 3000 --application-pool-size 64
--transaction-pool-size 64 --transaction-recovery-workers 24
--downstream-concurrency 32 --downstream-timeout-seconds 30 --post-timeout-seconds 90
--transaction-memory-limit 1536m` runs **on the development Docker host**. Put the current
account, risk and transaction executable jars in that private directory as
`account.jar`, `risk.jar` and `transaction.jar`. The runner starts isolated
identity and application containers, separate OceanBase schemas and DML users,
then sends real authenticated debit requests at 3,200/minute. Five percent hit
the configured single-transaction limit. It records POST latencies, driver queue
delays, risk HTTP buckets when enabled, container resources, host I/O pressure,
block-device counters and OceanBase wait-event summaries. The runner allows up
to 30 minutes for Keycloak and application cold starts. Startup failures preserve
a private `startup-failure.json` with the failed phase and the last 120 log lines
from started containers.
Use `--prepare-only --keep --accounts 8000` to create the fixture set once, then
`--resume --reuse-fixtures` for measured runs. The runner writes the random
`load_run` identifier and exact dispatched request start times to private
`report.json` and `load-request-starts.json` files. `--downstream-timeout-seconds`
sets both Feign read timeouts and Resilience4j TimeLimiter values for risk and
transaction service calls. Transaction heap is capped at 512 MiB, 768 MiB, or
1 GiB for 1 GiB, 1536 MiB, or 2 GiB containers, leaving memory for native JVM
and container overhead. Recovery worker choices include up to 128.
The bounded driver slot covers only the POST request. Terminal latency is measured
after recovery from the persisted transaction update time, so status polling does not
prevent new planned requests from being submitted. `--resume` reuses the directory's
runtime state. Pool sizes, recovery workers, downstream bulkhead and POST timeout are
recorded in the report and can be varied independently for bounded load steps. The
end-to-end 500ms p95 is reported as an effort target. Capacity
acceptance requires all planned requests to be sent without driver failures and all
financial invariants to reconcile. Failed runs still preserve their request failures,
latency, database counts and assertion error in `report.json`. Before final
reconciliation, the runner waits up to 120 minutes for persisted transactions to reach
a terminal state and records the recovery backlog while it drains.

`--keep` preserves temporary credentials and resources for diagnosis. Without it,
the runner removes its containers, schemas, users, realm and env files after the run.
Keep retained directories private. They must never be committed or copied into a report.

`phase3-three-service-local.ps1` runs a bounded Phase 3 baseline on a Windows
development computer using a private Docker bridge, loopback-only application
ports, temporary Keycloak, and an isolated OceanBase CE `sys`-tenant database.
The local Docker VM must have at least 7 GiB allocated. Defaults repeat the
current 1 TPS, 600-debit, 600-second profile with 600 synthetic funded accounts.
It packages the current account, risk, and transaction services with Maven
Wrapper, records a private report under the system temp directory, and removes
the containers, schemas, users, temporary credentials, and network when done.
The local `sys` tenant and Docker Desktop resource/storage path differ from the
development server's OceanBase business tenant, so keep this measurement separate
from the server baseline.

```powershell
.\scripts\phase3-three-service-local.ps1
```

`phase3-three-service-fault.py --directory <private-directory>` runs on the same
host after a retained load has fully converged. It kills and restarts the shared
development OceanBase while account calls are in flight, retries registrations
lost before commit with their original keys, waits for registered transactions
to recover automatically, and verifies one journal and outbox per operation,
balanced entries, risk reservations, preserved success results and exact balances.
It does not prove multi-node failover or physical disk loss recovery.

`phase3-retry-pending.py --directory <private-directory>` is a diagnostic cleanup
for a retained run. It reads unresolved operation fields and retries each original
operation through the authenticated transaction POST endpoint with a bounded client
pool. It never updates business tables directly. Its results are client-assisted
recovery evidence and cannot be used as automatic recovery or capacity acceptance.
# Phase 5 Device Simulator

`terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs` contains
the repeatable HTTPS/JSON terminal simulator. The
`scripts/device-phase5-simulator.mjs` path remains a compatibility launcher. The
simulator uses `BASE_URL`, one or more certificate/key pairs, and an optional CA
file. It sends signed heartbeats and events, exercises duplicate and stale
sequence handling, polls commands, and acknowledges them. Set
`SIMULATOR_INVALID_SIGNATURE=true` or `SIMULATOR_CLOCK_OFFSET_SECONDS=121` to
verify fail-closed signature and clock-skew handling.

```powershell
$env:BASE_URL = 'https://device-listener.example:8090'
$env:TENANT_ID = 'school-main'
$env:TERMINAL_IDS = 'terminal-sim-01,terminal-sim-02'
$env:DEVICE_CERT_FILES = 'C:\secrets\sim-01.crt,C:\secrets\sim-02.crt'
$env:DEVICE_KEY_FILES = 'C:\secrets\sim-01.key,C:\secrets\sim-02.key'
$env:DEVICE_CA_FILE = 'C:\secrets\test-ca.crt'
node terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs
```

The simulator does not create registry records or persist credentials. Register
and activate each terminal through the management workflow before running it.

For the development-only four-site load baseline, the gated TLS integration test
generates 150 independent test certificates, submits 3,300 synthetic consumption
events, and reports event latency, JVM CPU/heap/GC/thread data, Hikari activity,
and pending outbox age. It also adds 2,000 ten-minute-old ACCESS/VERIFICATION
events, drains consumption first while background events remain pending, then
drains the background batch through the production relay and mapper state
transitions using a successful publisher stub. It runs against embedded HTTPS
and H2, so it does not represent OceanBase or RocketMQ capacity.

```powershell
$env:DEVICE_LOAD_BASELINE_ENABLED = 'true'
$env:DEVICE_SIMULATOR_CERTIFICATE_COUNT = '150'
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am '-Dtest=DeviceProtocolTlsHandshakeTest#recordsFourSiteOneHundredFiftyDeviceConsumptionLoadBaseline' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

`device-phase5-simulator-smoke.ps1` runs the simulator against the device service's
embedded HTTPS listener with generated test-only certificates and the H2 test
database. It repeats the full test by default and writes a redacted count-only
report under `artifacts/`.

```powershell
pwsh -File scripts/device-phase5-simulator-smoke.ps1 -RepeatCount 2
```

`phase6-e2e-local.ps1` starts an isolated loopback-only RocketMQ 5.3.1 broker and
nameserver, then runs the environment-gated Phase 6 integration test. The test
uses generated mTLS/JWS certificates, the real device HTTPS app and outbox,
queries the persisted broker message, invokes the transaction consumption
listener, and checks the account ledger and reservation reconciliation using
isolated H2 databases. Device-to-transaction online HTTP and device reservation
lookup are test bridges. A separate test runs the production outbox relay,
RocketMQ consumer and transaction listener against H2 for a 60-second 50-event/s
steady phase followed by a 6,000-event burst. It records queue buildup, drain
time, handler latency, pool/thread peaks and verifies every transaction journal
and account balance. This is a local component baseline and does not measure
OceanBase, separate service processes or production capacity. The script
restores caller environment variables and removes only its temporary broker
containers, network, and configuration.

```powershell
.\scripts\phase6-e2e-local.ps1
```
