# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 2500; maximum 2500.
- Scheduled: 3200 requests/minute for 30s; completed: 357.
- HTTP throughput: 356.4 requests/minute.
- Latency: p50=29551.3 ms, p95=50225.9 ms, p99=50564.5 ms.
- HTTP failure rate: 16.8067%; checks: 297 passed, 60 failed; dropped iterations: 0.
- Interrupted iterations: 1244; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-diagnostic-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8083; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 32 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 005f4b6ee0dd421e959836c63c6a64e6
