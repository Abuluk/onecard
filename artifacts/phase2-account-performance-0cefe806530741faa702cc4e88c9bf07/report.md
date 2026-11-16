# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1550.
- HTTP throughput: 3056.1 requests/minute.
- Latency: p50=2438.9 ms, p95=6384.2 ms, p99=9247.4 ms.
- HTTP failure rate: 0%; checks: 1550 passed, 0 failed; dropped iterations: 51.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Both relay containers ran batch-claim and batch-acknowledgment build `403e18c28a0c`; `cache_wash_threshold` was temporarily 2G and restored to 4G. The post-run snapshot showed all 1,550 new events published, zero pending or manual-review events, and zero balance or journal mismatches. This snapshot does not measure the peak backlog or establish sustained throughput.
- A rolling OceanBase SQL-audit sample during the run captured 1,000 claim statements, 100 transaction commits, 690 claimed rows, and 69 acknowledgment statements affecting 690 rows. The sample is incomplete and does not establish a causal comparison across shared-host runs.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 0cefe806530741faa702cc4e88c9bf07
