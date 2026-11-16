# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 250; maximum 1000.
- Scheduled: 3200 requests/minute for 30m; completed: 47118.
- HTTP throughput: 3197.4 requests/minute.
- Latency: p50=124.9 ms, p95=1092.4 ms, p99=4065 ms.
- HTTP failure rate: 0%; checks: 47118 passed, 0 failed; dropped iterations: 28.
- Interrupted iterations: 7; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 960 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 150c3dcbc34a4817979eca330de1fe25
