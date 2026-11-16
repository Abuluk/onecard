# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 requests/minute for 30m; completed: 96000.
- HTTP throughput: 3199.8 requests/minute.
- Latency: p50=120.3 ms, p95=1200.1 ms, p99=3169.9 ms.
- HTTP failure rate: 0%; checks: 96000 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 960 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 4f86244838874c46a9a4ec324d2d2bde
