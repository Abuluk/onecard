# Phase 5 Device Operations

The development Compose project keeps the device service on `onecard-private`.
It does not publish ports for device, management, database, or RocketMQ traffic.
The device listener uses an internal 8090 connector only after a mounted key
store, trust store, and explicit `DEVICE_PROTOCOL_LISTENER_ENABLED=true` are
provided. Management remains on the private 8089 port.

## Deploy

Run the required Maven verification locally, then build the changed service
images through the remote Docker engine.

Before replacing containers, tag the exact images used by the running
containers. The Compose `latest` tag may not match the image currently running.

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress -pl services/onecard-device-service,services/onecard-transaction-service,services/onecard-access-service -am package
$env:DOCKER_HOST = 'ssh://admin1@192.168.0.41'
$env:COMPOSE_PROJECT_NAME = 'onecard-dev'
$releaseId = '<short-commit-sha>'
$previousDeviceImage = docker inspect onecard-dev-onecard-device-service-1 --format '{{.Image}}'
docker image tag $previousDeviceImage "onecard-dev-onecard-device-service:rollback-device-$releaseId"
$previousTransactionImage = docker inspect onecard-dev-onecard-transaction-service-1 --format '{{.Image}}'
docker image tag $previousTransactionImage "onecard-dev-onecard-transaction-service:rollback-transaction-$releaseId"
$previousAccessImage = docker inspect onecard-dev-onecard-access-service-1 --format '{{.Image}}'
docker image tag $previousAccessImage "onecard-dev-onecard-access-service:rollback-access-$releaseId"
docker compose --env-file .env --profile business-messaging -f deploy/monitoring/docker-compose.yml build onecard-device-service onecard-transaction-service onecard-access-service
docker compose --env-file .env --profile business-messaging -f deploy/monitoring/docker-compose.yml up -d --no-deps onecard-device-service onecard-transaction-service onecard-access-service
docker compose --env-file .env --profile business-messaging -f deploy/monitoring/docker-compose.yml ps onecard-device-service onecard-transaction-service onecard-access-service
```

Enable `DEVICE_DB_ENABLED`, `DEVICE_OUTBOX_ENABLED`, and
`TRANSACTION_DEVICE_CONSUMER_ENABLED` only after the corresponding OceanBase
schemas and RocketMQ profile are healthy. Enable `ACCESS_DB_ENABLED` before
either `ACCESS_DEVICE_ACCESS_CONSUMER_ENABLED` or
`ACCESS_DEVICE_VERIFICATION_CONSUMER_ENABLED`. Keep listener certificates in an external Secret
mount and set their file paths through environment variables. Do not put key
material in Compose, Nacos, Git, or a Docker image.

The transaction consumption consumer defaults to 16 reconsume attempts before
RocketMQ routes a message to its consumer-group DLQ. Override this using
`TRANSACTION_DEVICE_CONSUMER_MAX_RECONSUME_TIMES` only within the supported
range of 1-100. Its intake is bounded to eight worker threads and a 64-message
per-queue pull cache. Monitor the transaction consumer DLQ and inspect the
original device message ID and transaction idempotency key before recovery. The
repository does not yet provide an audited transaction DLQ replay endpoint. Keep
the consumer disabled in environments where operators cannot inspect and
recover DLQ messages. Do not increase the retry count to avoid DLQ handling.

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

## RocketMQ ACL and Mutual TLS

The regular `business-messaging` profile is an isolated development broker
without ACL or TLS. Message producers and consumers remain disabled by default.
Use `docker-compose.rocketmq-secure.yml` and the
`business-messaging-secure` profile when enabling any RocketMQ-backed service.
The secure profile requires external secret directories and fails Compose
configuration when their paths are missing.

Create separate server-side secret material and one client directory for each
of `account`, `transaction`, `access`, and `device`. Do not reuse client ACL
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
`ROCKETMQ_TRANSACTION_SECRET_DIR`, `ROCKETMQ_ACCESS_SECRET_DIR`, and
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
| `device` | `onecard-device-consumption`, `onecard-device-access`, `onecard-device-verification` | none | `onecard-device-outbox` | none |
| `account` | `onecard-account-events` | none | `onecard-account-outbox` | none |
| `transaction` | none | `onecard-device-consumption`, `onecard-account-events` | none | `onecard-transaction-device-consumption`, `onecard-transaction-account-review` |
| `access` | none | `onecard-device-access`, `onecard-device-verification` | none | `onecard-access-device-access`, `onecard-access-device-verification` |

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
for that message identity. It also sends a synthetic CONSUMPTION event to the
transaction consumer, injects one downstream failure, and verifies RocketMQ
retry plus inbox deduplication against the H2 test database. The transaction
service is mocked in this scenario, so it does not verify a real debit commit.

The script removes its temporary containers and Docker network on success or
failure. It retains the test logs, broker logs on failure, and a report under
`artifacts/device-phase5-broker-fault-*/`. The transaction test injects a
malformed synthetic consumption message and confirms finite retries route it to
the consumer-group DLQ with its original key and body.

## Verify

Check service health, migration version, private-network membership, and the
absence of published ports before sending simulator traffic.

With `DEVICE_DB_ENABLED=true`, wait for the 15-second device metrics refresh,
then inspect `/actuator/prometheus` for `onecard_device_connected_devices`,
`onecard_device_outbox_pending_events`, and
`onecard_device_outbox_oldest_pending_age_seconds`. The
`onecard_device_outbox_recovery_drain_seconds_count` series records observed
backlog-to-empty intervals. HTTP rejection counters are available independently
of the database-backed gauges.

```powershell
docker compose --env-file .env --profile business-data --profile business-messaging -f deploy/monitoring/docker-compose.yml ps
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

## Rollback

Record the previous image IDs before deployment. Roll back by restoring those
image tags and restarting only the changed services. Device V1-V13, Access V1,
and transaction V10 migrations are additive and remain in place during
application rollback.

```powershell
$env:DOCKER_HOST = 'ssh://admin1@192.168.0.41'
$env:COMPOSE_PROJECT_NAME = 'onecard-dev'
$releaseId = '<short-commit-sha>'
docker image tag "onecard-dev-onecard-device-service:rollback-device-$releaseId" onecard-dev-onecard-device-service:latest
docker image tag "onecard-dev-onecard-transaction-service:rollback-transaction-$releaseId" onecard-dev-onecard-transaction-service:latest
docker image tag "onecard-dev-onecard-access-service:rollback-access-$releaseId" onecard-dev-onecard-access-service:latest
docker compose --env-file .env --profile business-messaging -f deploy/monitoring/docker-compose.yml up -d --no-deps --force-recreate onecard-device-service onecard-transaction-service onecard-access-service
```

If event delivery is unsafe, set `DEVICE_OUTBOX_ENABLED=false`,
`TRANSACTION_DEVICE_CONSUMER_ENABLED=false`,
`ACCESS_DEVICE_ACCESS_CONSUMER_ENABLED=false`, and
`ACCESS_DEVICE_VERIFICATION_CONSUMER_ENABLED=false`, stop new device traffic,
and keep the outbox/inbox rows for replay after the failure is understood. Never delete
outbox, inbox, audit, or migration history as a rollback step.
