# Stage 2 relay deployment

- Target: `admin1@192.168.0.41`, development environment, 2026-11-15.
- Java 25 full repository `clean verify` passed before deployment; the account ledger suite also passed against isolated OceanBase in `oceanbase-smoke-6847730c4805`.
- Artifact SHA-256: `a738200084dd2493cfc712250d7d93eeb8601526ba3eb7ab00200bc4781c410d`.
- `onecard-dev-account-clockfix-phase2` and `onecard-dev-account-phase2` were updated sequentially in their existing containers. Both reported Actuator health UP and the artifact hash after restart; neither container nor its data was deleted.
- Existing JARs were retained in each container as `/app/app-before-relay-a738200084dd.jar`. The remote release bundle is `/home/admin1/onecard-dev/phase2/releases/relay-a738200084dd`; previous images are tagged `phase2-before-relay-a738200084dd` and `phase2-clockfix-before-relay-a738200084dd`. The `phase2` and `phase2-clockfix` image tags now point to the new image for future container recreation. Existing container image IDs still identify their original images because the JARs were replaced in place.
- Four synthetic accounts/cards were created through the account API using server-issued scoped tokens. All 20 resulting outbox events for run `b479b22addf448bc80004a166d575d28` reached `PUBLISHED` with one recorded attempt each.
- The two performance-only account containers were not restarted; their relay is disabled. Existing OceanBase and RocketMQ services and volumes remain running.
- This confirms deployment and publisher acknowledgment, not domain consumer deduplication or the 30-minute performance and failure-recovery acceptance gates.
