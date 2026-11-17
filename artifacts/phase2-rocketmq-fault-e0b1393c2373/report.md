# Stage 2 Real Broker Outage Test

- Isolated nameserver: onecard-phase2-fault-namesrv-c6efe15fb8b9; broker: onecard-phase2-fault-broker-c6efe15fb8b9; Docker network: onecard-phase2-fault-c6efe15fb8b9.
- Broker stopped after producer warmup; relay persisted a failed attempt with a retry time, and at least 20 more account credits committed while it was down.
- Writing continued during broker recovery, with relay and writes running concurrently. All 101 credit events were published and received with their stable event IDs; the account balance was checked.
- A test-only transactional inbox verified duplicate delivery and failures before and after consumer commit produced one local effect; real business consumers require their own verification.
- Existing services and data were not stopped or removed; isolated containers remain available.
- Outbox database: H2.
