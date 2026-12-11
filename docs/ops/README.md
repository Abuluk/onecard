# Operations

Local monitoring and service startup instructions live in
`deploy/monitoring/README.md`. Add environment-specific runbooks here.

CI, manual image publishing, and the local platform smoke workflow are
documented in [`ci.md`](ci.md).

Phase 5 device deployment and rollback procedures are in
[`phase5-device.md`](phase5-device.md). The device database, RocketMQ outbox,
TLS listener, and transaction consumer are disabled by default in Compose.

Phase 8 payment channel operation and recovery procedures are in
[`phase8-payment-channels.md`](phase8-payment-channels.md). The redacted
development evidence index is in
[`phase8-payment-evidence.md`](phase8-payment-evidence.md).
