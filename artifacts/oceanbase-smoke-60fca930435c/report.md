# OceanBase account and transaction migration smoke

- Temporary container: onecard-oceanbase-smoke-c9d211628a7b
- Target: admin1@192.168.0.41
- Resource profile: CI compact (sys tenant)
- Generated credentials were checked against test output; no credential leak found.
- Account business V1 migration and account ledger integration tests ran against the isolated OceanBase schemas; see migration-1.log and migration-2.log.
- Transaction migration and cross-schema isolation tests ran separately; see migration-3.log and schema-isolation.log.
- Isolated database restart verification: not requested.
- Isolated OceanBase and broker outage verification: passed; see the linked phase2-rocketmq-fault artifact.
- Test logs are in this directory.
