# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS for this short diagnostic only; this is not stage acceptance.
- Workload: 60 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 60 requests/minute for 10s; completed: 10.
- HTTP throughput: 59.8 requests/minute.
- Latency: p50=526.6 ms, p95=1359.4 ms, p99=1717.3 ms.
- HTTP failure rate: 0%; checks: 10 passed, 0 failed; dropped iterations: 0.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 961 synthetic accounts/cards and 960 posted refund originals; each account was provisioned with 10.00 CNY.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: dbaa0b178e6144b9844b504d18816f33
