# OceanBase account and transaction migration smoke

- Temporary container: onecard-oceanbase-smoke-057d2781cfd8
- Target: local Docker engine
- Resource profile: development (onecard tenant)
- Generated credentials were checked against test output; no credential leak found.
- Account business V1 migration and account ledger integration tests ran against the isolated OceanBase schemas; see migration-1.log and migration-2.log.
- Transaction migration and cross-schema isolation tests ran separately; see migration-3.log and schema-isolation.log.
- Test logs are in this directory.
