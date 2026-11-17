# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 business requests/minute for 30s; completed: 1601.
- Business throughput: 2514.8 requests/minute; total HTTP requests including token renewals: 1604.
- Latency: p50=7527.9 ms, p95=12607.3 ms, p99=14360.5 ms.
- HTTP failure rate: 0%; checks: 1601 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool60-mgmt-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 9085; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 80 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 39e1a51ec6474930b44fe0d1806c5463
