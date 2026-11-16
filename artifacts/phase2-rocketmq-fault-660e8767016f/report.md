# Stage 2 Real Broker Outage Test

- Isolated nameserver: onecard-phase2-fault-namesrv-c6efe15fb8b9; broker: onecard-phase2-fault-broker-c6efe15fb8b9; Docker network: onecard-phase2-fault-c6efe15fb8b9.
- Broker stopped after producer warmup; relay persisted a failed attempt with a retry time.
- After broker restart, the same outbox event was published and received with its stable event ID.
- Existing services and data were not stopped or removed; isolated containers remain available.
- The test uses H2 for the outbox; separate OceanBase tests cover database transaction behavior.
