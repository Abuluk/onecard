# OceanBase account and transaction migration smoke

- Temporary container: onecard-oceanbase-smoke-22f76944540a
- Target: admin1@192.168.0.41
- Resource profile: CI compact (sys tenant)
- Generated credentials were checked against test output; no credential leak found.
- Account business V1 migration and account ledger integration tests ran against the isolated OceanBase schemas; see migration-1.log and migration-2.log.
- Transaction migration and cross-schema isolation tests ran separately; see migration-3.log and schema-isolation.log.
- Isolated database restart verification: passed; see restart-verification.txt and ledger-after-restart.log.
- Test logs are in this directory.
