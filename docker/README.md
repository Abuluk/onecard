# Docker deployment

Business service Dockerfiles live beside their Maven modules. The complete
local development stack is defined in `deploy/monitoring/docker-compose.yml`.
From the repository root, run `scripts/start-docker.ps1` to generate ignored
local credentials, package the services, build their images, and start the
application, RocketMQ, and monitoring containers without OceanBase.

Add `-IncludeOceanBase` to start OceanBase and initialize the eight business
schemas. Compose applies per-container resource limits, and the startup script
does not impose a fixed Docker Engine memory threshold.

The Compose file also starts RocketMQ. Producers and consumers require the
per-service ACL and TLS setup documented in `docs/ops/phase5-device.md` before
their feature flags can be enabled.

See `deploy/monitoring/README.md` for ports, local debugging, API documentation,
and volume operations.
