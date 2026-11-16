# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 1500; maximum 1500.
- Scheduled: 3200 requests/minute for 30s; completed: 1258.
- HTTP throughput: 1256.5 requests/minute.
- Latency: p50=18804.5 ms, p95=35210.2 ms, p99=37638.4 ms.
- HTTP failure rate: 0.2385%; checks: 1255 passed, 3 failed; dropped iterations: 0.
- Interrupted iterations: 342; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-diagnostic-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8083; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 42df48abbf324f23aacfa594257c4285
