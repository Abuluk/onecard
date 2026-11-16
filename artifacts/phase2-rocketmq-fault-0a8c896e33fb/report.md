# Stage 2 Real Broker Outage Test

- Isolated nameserver: onecard-phase2-fault-namesrv-c6efe15fb8b9; broker: onecard-phase2-fault-broker-c6efe15fb8b9; Docker network: onecard-phase2-fault-c6efe15fb8b9.
- Broker stopped after producer warmup; relay persisted a failed attempt with a retry time, and at least 20 more account credits committed while it was down.
- Writing continued during broker recovery, with relay and writes running concurrently. All 101 credit events were published and received with their stable event IDs; the account balance was checked.
- A test-only transactional inbox verified duplicate delivery and failures before and after consumer commit produced one local effect; real business consumers require their own verification.
- Existing services and data were not stopped or removed; isolated containers remain available.
- Outbox database: isolated OceanBase.
- Post-test isolated database query: 102 outbox rows published, zero unbalanced journals and zero balance projection mismatches. The database and broker containers were retained for later development.
- This is a bounded test using synthetic credits and a test-only consumer; it does not establish target-rate fault tolerance or validate a production business consumer.
