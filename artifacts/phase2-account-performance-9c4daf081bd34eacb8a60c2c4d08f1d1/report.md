# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 requests/minute for 30s; completed: 478.
- HTTP throughput: 477.2 requests/minute.
- Latency: p50=30004.6 ms, p95=49634.5 ms, p99=52800 ms.
- HTTP failure rate: 20.9205%; checks: 378 passed, 100 failed; dropped iterations: 0.
- Interrupted iterations: 1122; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-diagnostic-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8083; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 9c4daf081bd34eacb8a60c2c4d08f1d1
