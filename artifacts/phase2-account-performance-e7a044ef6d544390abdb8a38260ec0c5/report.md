# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 400 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 500; maximum 500.
- Scheduled: 400 requests/minute for 30s; completed: 200.
- HTTP throughput: 219.4 requests/minute.
- Latency: p50=13107.2 ms, p95=23236.4 ms, p99=24135.6 ms.
- HTTP failure rate: 0%; checks: 200 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 4 synthetic accounts/cards and 8 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: e7a044ef6d544390abdb8a38260ec0c5
