# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 250; maximum 1000.
- Scheduled: 3200 requests/minute for 30s; completed: 1600.
- HTTP throughput: 3138.8 requests/minute.
- Latency: p50=218.1 ms, p95=1799.9 ms, p99=1989.5 ms.
- HTTP failure rate: 0%; checks: 1600 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1812 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Pool comparison: the separate account instance used Hikari maximum/minimum 20. OceanBase `cache_wash_threshold` was temporarily 2G and restored to 4G afterward. The post-run snapshot showed 195 pending events, which subsequently drained to zero; balance and journal checks had zero mismatches. The Hikari timeout counter remained at 18, carried over from the preceding 4G run, and did not increase in the sampled values.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: c9e7a3926e3b4fbf8a6553b59e1a28c2
