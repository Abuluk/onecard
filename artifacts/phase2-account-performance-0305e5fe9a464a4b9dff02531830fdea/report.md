# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 business requests/minute for 10m; completed: 32001.
- Business throughput: 3198.1 requests/minute; total HTTP requests including token renewals: 32004.
- Latency: p50=820.6 ms, p95=9531.3 ms, p99=13226.2 ms.
- HTTP failure rate: 0%; checks: 32001 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool60-mgmt-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 9085; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 960 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 0305e5fe9a464a4b9dff02531830fdea
