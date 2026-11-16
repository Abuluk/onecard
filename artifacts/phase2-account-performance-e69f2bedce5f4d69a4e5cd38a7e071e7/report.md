# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 500; maximum 1000.
- Scheduled: 3200 requests/minute for 30s; completed: 1519.
- HTTP throughput: 2140.1 requests/minute.
- Latency: p50=6609.9 ms, p95=15832.3 ms, p99=19148.6 ms.
- HTTP failure rate: 0%; checks: 1519 passed, 0 failed; dropped iterations: 81.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Both relay containers ran batch-claim and batch-acknowledgment build `403e18c28a0c`; `cache_wash_threshold` was temporarily 2G and restored to 4G. The post-run snapshot showed all 1,519 new events published, zero pending or manual-review events, and zero balance or journal mismatches. The 81 dropped iterations mean the HTTP/load thresholds failed; increasing preallocated VUs did not make this run pass.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: e69f2bedce5f4d69a4e5cd38a7e071e7
