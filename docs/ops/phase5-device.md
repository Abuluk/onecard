# Phase 5 Device Operations

The development Compose project keeps the device service on `onecard-private`.
It does not publish ports for device, management, database, or RocketMQ traffic.
The device listener uses an internal 8090 connector only after a mounted key
store, trust store, and explicit `DEVICE_PROTOCOL_LISTENER_ENABLED=true` are
provided. Management remains on the private 8089 port.

## Deploy

Run Maven verification and build the service image on the development machine.
Upload the built image to the server Docker engine through its SSH Docker
context. This keeps Dockerfile package installation on the local builder. The
device development datasource initializes each Hikari connection with an
OceanBase UTC session so SQL `TIMESTAMP` values and Java `Instant` comparisons
use the same time basis.

Before replacing containers, tag the exact images used by the running
containers. The Compose `latest` tag may not match the image currently running.

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service -am verify
$local = 'desktop-linux'
$remote = 'onecard-oceanbase-smoke-context-9a620d96cbbc'
$releaseId = '<short-commit-sha>'
$previousDeviceImage = docker --context $remote inspect onecard-dev-onecard-device-service-1 --format '{{.Image}}'
docker --context $remote image tag $previousDeviceImage "onecard-dev-onecard-device-service:rollback-device-$releaseId"
docker --context $local build --platform linux/amd64 -t "onecard-dev-onecard-device-service:$releaseId" -f services/onecard-device-service/Dockerfile services/onecard-device-service
docker --context $local image save "onecard-dev-onecard-device-service:$releaseId" | docker --context $remote image load
docker --context $remote image tag "onecard-dev-onecard-device-service:$releaseId" onecard-dev-onecard-device-service:latest
Push-Location deploy/monitoring
docker --context $remote compose --project-name onecard-dev --env-file ..\..\.env up -d --no-deps --force-recreate onecard-device-service
docker --context $remote compose --project-name onecard-dev --env-file ..\..\.env ps onecard-device-service
Pop-Location
docker --context $remote inspect onecard-dev-onecard-device-service-1 --format '{{.Image}} {{.State.Health.Status}}'
docker --context $remote exec onecard-dev-onecard-device-service-1 wget -qO- http://127.0.0.1:8089/actuator/health
```

For rollback, tag `rollback-device-$releaseId` as `latest`, recreate the device
service with the same Compose command, and verify health, liveness, and
readiness. Record both image digests. Build and transfer transaction or access
images the same way when their code changes.

Enable `DEVICE_DB_ENABLED`, `DEVICE_OUTBOX_ENABLED`, and
`TRANSACTION_DEVICE_CONSUMER_ENABLED` only after the corresponding OceanBase
schemas and RocketMQ profile are healthy. Enable `ACCESS_DB_ENABLED` before
either `ACCESS_DEVICE_ACCESS_CONSUMER_ENABLED` or
`ACCESS_DEVICE_VERIFICATION_CONSUMER_ENABLED`. Keep listener certificates in an external Secret
mount and set their file paths through environment variables. Do not put key
material in Compose, Nacos, Git, or a Docker image.

### Flyway Recovery

If a migration fails, keep the affected service stopped and preserve the Flyway
logs and schema history. Inspect the actual schema before retrying. Do not edit
an applied migration or run `repair` blindly. When the failed migration left no
partial DDL and its cause is corrected, run Flyway `repair` with the migration
identity to clear the failed history entry, then rerun the corrected migration
and verify the recorded version. If the database contains partial DDL, reconcile
it with a forward corrective migration before repairing the history. Never
delete Flyway history or roll additive migrations back with an application
image. `DeviceRegistryMigrationTest` verifies failed-history repair and retry
in H2; it does not simulate an OceanBase migration failure.

The device outbox relay runs CONSUMPTION, ACCESS/VERIFICATION, DEVICE_STATE,
and DEVICE_COMMAND on four dedicated single-thread schedulers. Defaults are
100/100 ms for consumption, 25/250 ms for access and verification combined,
25/250 ms for state changes, and 25/100 ms for command notifications. Configure
topics with `DEVICE_CONSUMPTION_TOPIC`, `DEVICE_ACCESS_TOPIC`,
`DEVICE_VERIFICATION_TOPIC`, `DEVICE_STATE_TOPIC`, and `DEVICE_COMMAND_TOPIC`.
Configure batch and polling budgets with the matching `DEVICE_OUTBOX_*`
variables in Compose. These are queue isolation controls, not throughput
guarantees or substitutes for the Phase 3 capacity gate.

`onecard-device-state` messages announce desired/reported shadow version
changes and connection transitions. They contain the terminal identity,
version, and state digest. A terminal fetches current state through its
authenticated device API instead of receiving the full shadow on the broker.
`onecard-device-command` carries a command ID, version, expiry, expected shadow
version, and payload digest. The payload stays in the authenticated command
poll response. State and command notifications must not share the consumption,
access, or verification consumer groups.

The transaction consumption consumer defaults to 16 reconsume attempts before
RocketMQ routes a message to its consumer-group DLQ. Override this using
`TRANSACTION_DEVICE_CONSUMER_MAX_RECONSUME_TIMES` only within the supported
range of 1-100. Its intake is bounded to eight worker threads and a 64-message
per-queue pull cache. Monitor the transaction consumer DLQ and inspect the
original device message ID and transaction idempotency key before recovery. An
audited replay endpoint is available but disabled by default. Enable it only
after the transaction Flyway V11 migration, broker ACL/TLS identity, and
operator OAuth client have been provisioned. Set
`TRANSACTION_DEVICE_DLQ_REPLAY_ENABLED=true` and explicitly list the operator
client in `TRANSACTION_DEVICE_DLQ_REPLAY_ALLOWED_CLIENTS`. The client requires
the `onecard.transaction.device-consumption.dlq.replay` scope.

Give the separate `transaction-dlq-replay` RocketMQ ACL identity `SUB` only on
`%DLQ%<TRANSACTION_DEVICE_CONSUMER_GROUP>`. Do not grant it publish rights,
wildcards, default permissions, or admin rights. Store its access and secret
keys as `/run/secrets/rocketmq/dlq-replay-access-key` and
`/run/secrets/rocketmq/dlq-replay-secret-key` in the transaction service's
external Secret directory. The replay API queries the broker-held message by
the original event UUID. It does not accept an event body from the caller and
records only the broker ID, source topic, body digest, caller, trace, status,
attempt, and failure class in the audit table.
The replay producer uses a dedicated client certificate configured by
`/run/onecard/rocketmq/tls-dlq-replay-client.properties`. Store its
`dlq-replay-client.crt` and `dlq-replay-client.key` beside the replay ACL key
files in the transaction service's external Secret directory.

POST `/api/transactions/internal/v1/device-consumption-dlq/{messageId}/replays`
with an `Idempotency-Key` to replay. Reuse that key for request retries. A
terminal `FAILED` result requires a new key for a later attempt. Read its result
with GET `/api/transactions/internal/v1/device-consumption-dlq/{messageId}/replays/{idempotencyKey}`.
`REPLAYED` means the existing transaction consumer handler processed the event
inbox. It does not prove that the debit reached `COMPLETED`; check the durable
transaction state using its unchanged operation ID before declaring financial
completion. Do not increase the retry count to avoid DLQ handling.

### DLQ Replay

The transaction replay counter
`onecard_transaction_device_consumption_dlq_replays_total` has only a fixed
`result` label with values `REPLAYED`, `DUPLICATE`, or `FAILED`. It does not
contain message IDs or operator identities. Categraf already scrapes the
transaction Prometheus endpoint. The matching N9E failure alert is stored in
`deploy/monitoring/n9e/onecard-transaction-alerts.json` and is disabled by
default until the metric is visible and notification routing is confirmed.

For a `FAILED` result, inspect the durable operation through its GET endpoint,
check the transaction's stable operation ID before retrying, and keep the
failure audit. A later replay must use a new `Idempotency-Key`; never alter or
republish the broker-held payload. The dashboard groups aggregate counts by
result and service only.

`DEVICE_CONNECTION_MONITOR_ENABLED` defaults to `false`. Enable it only after
`DEVICE_DB_ENABLED=true` has applied the device V9 migration. The monitor checks
active connection snapshots every 5 seconds by default, using the configured
online timeout and batch size. Each timeout writes one `DEVICE_DISCONNECTED`
audit for that heartbeat snapshot and increments the low-cardinality
`onecard_device_connection_timeouts_total` counter. Reconnecting with a new
heartbeat clears the audit marker so a later timeout is recorded separately.
The device activation endpoint also depends on the database and V10 migration,
which persists proof identities and reserves their device-wide message sequence.
Command delivery leases depend on V11. The read-only `GET /commands` endpoint
does not claim commands. Devices receive executable commands through the signed
`POST /commands/poll` endpoint, which records a 60-second lease and retries
unacknowledged commands with bounded exponential backoff. Enable
`DEVICE_COMMAND_LIFECYCLE_ENABLED=true` after V11 is applied so expiry and
retry-exhaustion recovery continue while a device is offline. The worker is
disabled by default and can be enabled on multiple service instances because
state transitions use conditional database updates.

Manual outbox recovery requires `DEVICE_DB_ENABLED=true`,
`DEVICE_OUTBOX_ENABLED=true`, and `ONECARD_DEVICE_REGISTRY_ENABLED=true`, plus
the configured provisioning caller with `onecard.device.registry.manage` and a
matching tenant claim. `POST /api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/outbox/{eventId}/replays`
only requeues `MANUAL_REVIEW` events. It records one audit entry and requires a
stable `Idempotency-Key` for retries of the same operator action.

## Audit query

The management audit endpoint requires `ONECARD_DEVICE_REGISTRY_ENABLED=true`, an
allowlisted provisioning client, the `onecard.device.registry.manage` scope,
and a `tenant_id` claim matching the path. Query one device with
`GET /api/device/management/v1/tenants/{tenantId}/devices/{terminalId}/audit-events`.
The request uses flat query parameters such as `page`, `size`, `action`,
`outcome`, `traceId`, `referenceId`, `fromTime`, and `toTime`. Pages are
one-based, `size` is capped at 100, and results use stable descending
`createTime` and `auditEventId` order.

The response contains audit metadata and allowlisted correlation fields only.
The persisted `details` JSON, certificate fingerprints, payload digests, and
other request data are never returned. Use this endpoint for operator lookup
and incident correlation. Do not query the audit table directly or delete
audit, migration, inbox, or outbox history during recovery or rollback.

## RocketMQ ACL and Mutual TLS

The default local Compose stack includes an isolated development RocketMQ
broker without ACL or TLS. Message producers and consumers remain disabled by
default. Use `docker-compose.rocketmq-secure.yml` and the
`business-messaging-secure` profile when enabling any RocketMQ-backed service.
The secure profile requires external secret directories and fails Compose
configuration when their paths are missing.

Create separate server-side secret material and one client directory for each
of `account`, `transaction`, `payment`, `notification`, `access`, and `device`. Do not reuse client ACL
credentials or client certificates between services. Mount paths and filenames
are fixed by the Compose overlay and the committed TLS property templates.

The server directory contains `server.crt`, `server.key`, `client-ca.crt`,
`server-ca.crt`, and `plain_acl.yml`. The server certificate must have DNS SANs
for `onecard-rocketmq-namesrv` and `onecard-rocketmq-broker`. The broker
requires client certificates, while NameServer TLS uses server authentication
only. Use a dedicated server CA that issues only RocketMQ server certificates.
The ACL file must omit global IP allowlists, set every account to
`admin: false`, and default topic and group permissions to `DENY`.

Each client directory contains one-line `access-key` and `secret-key` files,
`client.crt`, `client.key`, and `server-ca.crt`. Issue a distinct ACL identity
and client certificate for each service. Use PEM certificates and unencrypted
PKCS#8 private keys protected by host file permissions.
Do not grant other host users read permission to private keys or the ACL file.

The secure profile sets
`io.netty.handler.ssl.defaultEndpointVerificationAlgorithm=NONE` in the four
RocketMQ client JVMs. RocketMQ 5.3.1 creates TLS engines without a peer hostname,
which conflicts with the HTTPS endpoint-verification default in the project's
Netty 4.2 runtime. RocketMQ still validates the server certificate chain
against `server-ca.crt`, and the broker validates each client certificate
against `client-ca.crt`. Keep those CAs dedicated to RocketMQ. The setting is
JVM-wide for Netty TLS in these four services, so review it before adding any
other Netty TLS client to them.

Set `ROCKETMQ_SERVER_SECRET_DIR`, `ROCKETMQ_ACCOUNT_SECRET_DIR`,
`ROCKETMQ_TRANSACTION_SECRET_DIR`, `ROCKETMQ_PAYMENT_SECRET_DIR`,
`ROCKETMQ_NOTIFICATION_SECRET_DIR`, `ROCKETMQ_ACCESS_SECRET_DIR`, and
`ROCKETMQ_DEVICE_SECRET_DIR` to absolute paths on the Docker host. Before
starting any producer or consumer, validate secure Compose configuration and
start the broker profile:

```powershell
docker compose --env-file .env --profile business-messaging-secure -f deploy/monitoring/docker-compose.yml -f deploy/monitoring/docker-compose.rocketmq-secure.yml config --quiet
docker compose --env-file .env --profile business-messaging-secure -f deploy/monitoring/docker-compose.yml -f deploy/monitoring/docker-compose.rocketmq-secure.yml up -d onecard-rocketmq-namesrv onecard-rocketmq-broker
```

The ACL account permission matrix is:

| Service identity | Publish topics | Subscribe topics | Publish groups | Subscribe groups |
|---|---|---|---|---|
| `device` | `onecard-device-consumption`, `onecard-device-access`, `onecard-device-verification`, `onecard-device-state`, `onecard-device-command` | none | `onecard-device-outbox` | none |
| `account` | `onecard-account-events` | none | `onecard-account-outbox` | none |
| `transaction` | none | `onecard-device-consumption`, `onecard-account-events` | none | `onecard-transaction-device-consumption`, `onecard-transaction-account-review` |
| `transaction-dlq-replay` | none | `%DLQ%onecard-transaction-device-consumption` | none | none |
| `access` | none | `onecard-device-access`, `onecard-device-verification` | none | `onecard-access-device-access`, `onecard-access-device-verification` |
| `terminal` | none | `onecard-device-state`, `onecard-device-command` | none | terminal-specific subscription groups |

Represent publish and subscribe rights with the broker's `PUB` and `SUB`
permissions. Do not grant `admin`, wildcards, or default permissions. Keep all
database and service consumer flags disabled until their migrations, ACL
resources, certificate identity, and broker handshake are verified.

For certificate rotation, deploy a server trust bundle containing both the old
and replacement server CA certificates to each client directory before rolling
the RocketMQ server certificate. For client certificate rotation, add the old
and replacement client CAs to `client-ca.crt` before rolling client certificates
and restarting the broker. Restart the four clients after replacing their
certificate files so RocketMQ reloads their TLS context. Retain old CAs only
until the approved overlap deadline, capped at 900 seconds to match the device
certificate policy, then remove them from their trust bundles. Rollback within
that window restores the previous bundle while its certificates remain valid.

The gated `RocketMqSecureBrokerIntegrationTest` sends and consumes a synthetic
message and checks that invalid ACL credentials are rejected. Run it only
against an isolated secure broker whose ACL includes the test-only topic
`onecard-phase5-security-smoke`, producer group `secure-it-authorized`, and
consumer group `secure-it-access-consumer`. Supply the `ROCKETMQ_SECURE_TEST_*`
paths for both identities and run with
`ROCKETMQ_SECURE_INTEGRATION_TEST_ENABLED=true`. Never point this test at a
broker carrying business traffic.

The transaction `DeviceConsumptionSecureDlqQueryIntegrationTest` exercises the
separate `transaction-dlq-replay` identity against a real secure broker. Enable
it with `TRANSACTION_SECURE_DLQ_QUERY_TEST_ENABLED=true`. Configure
`TRANSACTION_SECURE_DLQ_TEST_NAMESRV_ADDR`, `TRANSACTION_SECURE_DLQ_TEST_TOPIC`,
and `TRANSACTION_SECURE_DLQ_TEST_CONSUMER_GROUP`, plus
`TRANSACTION_SECURE_DLQ_TEST_DEVICE_GROUP`. Provide device publisher credentials
through `TRANSACTION_SECURE_DLQ_TEST_DEVICE_ACCESS_KEY_FILE`,
`TRANSACTION_SECURE_DLQ_TEST_DEVICE_SECRET_KEY_FILE`, and
`TRANSACTION_SECURE_DLQ_TEST_DEVICE_TLS_CONFIG_FILE`. Provide transaction
consumer credentials through `TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_ACCESS_KEY_FILE`,
`TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_SECRET_KEY_FILE`, and
`TRANSACTION_SECURE_DLQ_TEST_TRANSACTION_TLS_CONFIG_FILE`. Provide replay
credentials through `TRANSACTION_SECURE_DLQ_TEST_REPLAY_ACCESS_KEY_FILE`,
`TRANSACTION_SECURE_DLQ_TEST_REPLAY_SECRET_KEY_FILE`, and
`TRANSACTION_SECURE_DLQ_TEST_REPLAY_TLS_CONFIG_FILE`. The topic, device group,
and consumer group must match the isolated broker ACL. The query identity must
have `SUB` only on `%DLQ%<consumer-group>`. The test publishes a unique
synthetic message, forces it to that group's DLQ, verifies the replay identity
can query it, then verifies the same identity cannot query the source topic or
publish to it. The synthetic message remains in the DLQ, so never run this
test against a broker carrying business traffic.

Run the gated test after exporting the role-specific credential and TLS file
paths listed above:

```powershell
$env:TRANSACTION_SECURE_DLQ_QUERY_TEST_ENABLED = 'true'
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-transaction-service -am '-Dtest=DeviceConsumptionSecureDlqQueryIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

For a repeatable secure-broker test on Docker Desktop, add
`docker-compose.rocketmq-secure-smoke.yml` to the compose command. It publishes
NameServer and broker ports on loopback only and uses a broker config that
advertises `127.0.0.1`. Run it only with synthetic ACL credentials and an
isolated broker. This overlay is for workstation tests and must not be used for
the deployed development stack.

## Development Broker Outage Smoke

Run `scripts/device-phase5-broker-fault-smoke.ps1` from PowerShell with Docker
Desktop available. The script starts a pinned RocketMQ 5.3.1 broker and
nameserver on loopback-only ports, uses the device service test-profile H2
database and synthetic event data, stops the broker after the relay and
consumer are ready, then restarts it. The test verifies a failed attempt is
persisted while the broker is down and the same event is consumed after the
relay retries. This smoke uses the unsecured development broker profile. ACL
and mTLS are covered by the gated secure broker test above. It also starts the
Access ACCESS and VERIFICATION consumers with separate groups and topics,
publishes a duplicate ACCESS envelope, and verifies the inbox retains one row
for that message identity. It also sends synthetic CONSUMPTION events to the
transaction consumer, verifies finite retry and inbox deduplication, then
replays the original broker-held DLQ body through the audited service. A second
idempotency key must return `DUPLICATE` without another transaction submission.
The transaction service is mocked in this scenario, so it does not verify a
real debit commit.

The script removes its temporary containers and Docker network on success or
failure. It retains the test logs, broker logs on failure, and a report under
`artifacts/device-phase5-broker-fault-*/`. The transaction test injects a
synthetic event that fails downstream processing, confirms finite retries
route the original key and body to the consumer-group DLQ, then verifies the
audited replay writes durable status without storing the raw body. The script
waits for broker registration before creating topics and records the Maven
wrapper exit code in its retained report directory.

## Verify

Check service health, migration version, private-network membership, and the
absence of published ports before sending simulator traffic.

On the test server, the rollback Access image validated OceanBase V1 and started
Tomcat after 282.7 seconds. Allow at least five minutes for cold Spring service
starts before treating an initial health check as a deployment failure. The
Compose health check uses a five-minute startup period.

With `DEVICE_DB_ENABLED=true`, wait for the 15-second device metrics refresh,
then inspect `/actuator/prometheus` for `onecard_device_connected_devices`,
`onecard_device_outbox_pending_events`, and
`onecard_device_outbox_oldest_pending_age_seconds`. The
`onecard_device_outbox_recovery_drain_seconds_count` series records observed
backlog-to-empty intervals. HTTP rejection counters are available independently
of the database-backed gauges.

```powershell
docker compose --project-name onecard-local --env-file .env.docker -f deploy/monitoring/docker-compose.yml ps
docker inspect onecard-dev-onecard-device-service-1 --format '{{json .NetworkSettings.Ports}}'
docker exec onecard-dev-onecard-device-service-1 wget -q -O - http://127.0.0.1:8089/actuator/health
docker exec onecard-dev-onecard-access-service-1 wget -q -O - http://127.0.0.1:8088/actuator/health
```

Run `node terminals/onecard-terminal-common/tools/device-phase5-simulator.mjs`
only with test certificates and synthetic payloads. The simulator uses proof
sequence 1 and starts business
messages at `SIMULATOR_FIRST_BUSINESS_SEQ_NO=2` by default. For an already used
test terminal, set that variable to its next expected device message sequence.
Confirm Prometheus metrics are visible before enabling the N9E templates in
`deploy/monitoring/n9e/`.

The 150-terminal development load baseline is documented in `scripts/README.md`.
It runs with an embedded HTTPS listener and H2, records 3,300 consumption and
2,000 older background events, then verifies consumption drains first and both
categories drain through the relay using a successful publisher stub. It samples
JVM and Hikari metrics. It does not measure OceanBase locks, RocketMQ backlog,
concurrent low-priority competition, or broker recovery drain under load.

## Rollback

Record the previous image IDs before deployment. Roll back by restoring those
image tags and restarting only the changed services. Device V1-V14, Access V1,
and transaction V1-V11 migrations are additive and remain in place during
application rollback.

```powershell
$env:DOCKER_HOST = 'ssh://admin1@192.168.0.41'
$env:COMPOSE_PROJECT_NAME = 'onecard-dev'
$releaseId = '<short-commit-sha>'
docker image tag "onecard-dev-onecard-device-service:rollback-device-$releaseId" onecard-dev-onecard-device-service:latest
docker image tag "onecard-dev-onecard-transaction-service:rollback-transaction-$releaseId" onecard-dev-onecard-transaction-service:latest
docker image tag "onecard-dev-onecard-access-service:rollback-access-$releaseId" onecard-dev-onecard-access-service:latest
docker compose --env-file .env.docker -f deploy/monitoring/docker-compose.yml up -d --no-deps --force-recreate onecard-device-service onecard-transaction-service onecard-access-service
```

If event delivery is unsafe, set `DEVICE_OUTBOX_ENABLED=false`,
`TRANSACTION_DEVICE_CONSUMER_ENABLED=false`,
`ACCESS_DEVICE_ACCESS_CONSUMER_ENABLED=false`, and
`ACCESS_DEVICE_VERIFICATION_CONSUMER_ENABLED=false`, stop new device traffic,
and keep the outbox/inbox rows for replay after the failure is understood. Never delete
outbox, inbox, audit, or migration history as a rollback step.
