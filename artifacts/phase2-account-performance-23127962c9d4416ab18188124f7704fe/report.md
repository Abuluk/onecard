# Stage 2 Account Business Performance

- Result: PASS for this short diagnostic only; this is not the 30-minute acceptance run.
- Target: 60 requests/minute for 10 seconds across four sites; no refunds happened in this small sample.
- Scheduled: 60 requests/minute for 10s; completed: 10.
- HTTP throughput: 60 requests/minute.
- Latency: p50=223.8 ms, p95=434.7 ms, p99=449.1 ms.
- HTTP failure rate: 0%; checks: 10 passed, 0 failed; dropped iterations: 0.
- Environment: remote Docker on 192.168.0.41; account-service Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: one synthetic account and card per site, four total.
- Distribution assumption: uniform across four accounts and four sites; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 23127962c9d4416ab18188124f7704fe
