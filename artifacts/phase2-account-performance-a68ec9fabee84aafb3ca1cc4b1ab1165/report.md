# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 250; maximum 1000.
- Scheduled: 3200 requests/minute for 2m; completed: 6154.
- HTTP throughput: 2737.3 requests/minute.
- Latency: p50=1654.8 ms, p95=14632 ms, p99=18280.9 ms.
- HTTP failure rate: 0%; checks: 6154 passed, 0 failed; dropped iterations: 247.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 64 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: a68ec9fabee84aafb3ca1cc4b1ab1165
