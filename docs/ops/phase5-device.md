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

## Verify

Check service health, migration version, private-network membership, and the
absence of published ports before sending simulator traffic.

```powershell
docker compose --env-file .env --profile business-data --profile business-messaging -f deploy/monitoring/docker-compose.yml ps
docker inspect onecard-dev-onecard-device-service-1 --format '{{json .NetworkSettings.Ports}}'
docker exec onecard-dev-onecard-device-service-1 wget -q -O - http://127.0.0.1:8089/actuator/health
docker exec onecard-dev-onecard-access-service-1 wget -q -O - http://127.0.0.1:8088/actuator/health
```

Run `node scripts/device-phase5-simulator.mjs` only with test certificates and
synthetic payloads. The simulator uses proof sequence 1 and starts business
messages at `SIMULATOR_FIRST_BUSINESS_SEQ_NO=2` by default. For an already used
test terminal, set that variable to its next expected device message sequence.
Confirm Prometheus metrics are visible before enabling the N9E templates in
`deploy/monitoring/n9e/`.

## Rollback

Record the previous image IDs before deployment. Roll back by restoring those
image tags and restarting only the changed services. Device V1-V12, Access V1,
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
