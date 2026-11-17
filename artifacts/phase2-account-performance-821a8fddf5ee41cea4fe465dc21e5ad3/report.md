# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 2500; maximum 2500.
- Scheduled: 3200 requests/minute for 2m; completed: 4093.
- HTTP throughput: 1636.3 requests/minute.
- Latency: p50=60000.1 ms, p95=60001 ms, p99=60001.2 ms.
- HTTP failure rate: 70.6328%; checks: 1202 passed, 2891 failed; dropped iterations: 712.
- Interrupted iterations: 1595; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-diagnostic-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 8083; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 128 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 821a8fddf5ee41cea4fe465dc21e5ad3
