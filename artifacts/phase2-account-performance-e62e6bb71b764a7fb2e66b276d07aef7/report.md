# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 requests/minute for 30s; completed: 712.
- HTTP throughput: 711.8 requests/minute.
- Latency: p50=25370.2 ms, p95=45192.4 ms, p99=46491.5 ms.
- HTTP failure rate: 0.4213%; checks: 709 passed, 3 failed; dropped iterations: 0.
- Interrupted iterations: 888; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 16 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: e62e6bb71b764a7fb2e66b276d07aef7
