# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1601.
- HTTP throughput: 2531.8 requests/minute.
- Latency: p50=184.5 ms, p95=7640.4 ms, p99=7984.2 ms.
- HTTP failure rate: 0%; checks: 1601 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Both relay containers used the claim-based build `250c432b4df0`; `cache_wash_threshold` was temporarily set to 2G and restored to 4G. The post-run snapshot found 1,144 pending events, zero manual-review events and no balance or journal mismatches; a later snapshot showed all 31,093 events published. Four sampled event IDs each had one RocketMQ message. The comparison does not establish sustained throughput or a global duplicate rate.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 14529a3ecfc6484aa1d149cfe57c33a3
