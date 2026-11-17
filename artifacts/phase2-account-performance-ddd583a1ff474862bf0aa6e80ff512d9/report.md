# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 2500; maximum 2500.
- Scheduled: 3200 requests/minute for 2m; completed: 4096.
- HTTP throughput: 1637.4 requests/minute.
- Latency: p50=60000.1 ms, p95=60000.9 ms, p99=60001.1 ms.
- HTTP failure rate: 83.4717%; checks: 677 passed, 3419 failed; dropped iterations: 856.
- Interrupted iterations: 1448; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-perf-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8082; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 128 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: ddd583a1ff474862bf0aa6e80ff512d9
