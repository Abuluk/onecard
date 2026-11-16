# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1568.
- HTTP throughput: 2753.4 requests/minute.
- Latency: p50=4599.1 ms, p95=8528 ms, p99=9864 ms.
- HTTP failure rate: 0%; checks: 1568 passed, 0 failed; dropped iterations: 32.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Both relay containers used the batch-acknowledgment build `7e07d102a262`; `cache_wash_threshold` was temporarily set to 2G and restored to 4G. The post-run snapshot found 1,336 pending events, zero manual-review events and no balance or journal mismatches; a later snapshot showed all 32,741 events published. The 30-second run failed due to 32 dropped iterations and does not establish sustained throughput.
- During the run, a rolling OceanBase SQL-audit sample of the two relays showed 270 individual claim updates affecting 145 rows and 15 successful acknowledgment updates affecting 138 rows. This sample is not the complete run and does not establish a causal comparison with previous shared-host tests.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: a1d2bbae06c9446f8da82f70ce92bc5e
