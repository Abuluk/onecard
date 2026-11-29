# Operations

Local monitoring and service startup instructions live in
`deploy/monitoring/README.md`. Add environment-specific runbooks here.

CI, manual image publishing, and the local platform smoke workflow are
documented in [`ci.md`](ci.md).

Phase 5 device deployment and rollback procedures are in
[`phase5-device.md`](phase5-device.md). The device database, RocketMQ outbox,
TLS listener, and transaction consumer are disabled by default in Compose.
