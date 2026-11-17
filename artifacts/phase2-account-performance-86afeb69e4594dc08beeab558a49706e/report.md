# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 business requests/minute for 30m; completed: 68669.
- Business throughput: 2251.3 requests/minute; total HTTP requests including token renewals: 68672.
- Latency: p50=37160.6 ms, p95=60000.1 ms, p99=60000.8 ms.
- HTTP failure rate: 7.0436%; checks: 63832 passed, 4837 failed; dropped iterations: 26758.
- Interrupted iterations: 574; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8082; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 960 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 86afeb69e4594dc08beeab558a49706e
