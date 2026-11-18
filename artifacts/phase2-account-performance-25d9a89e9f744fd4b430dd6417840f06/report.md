# Stage 2 Account Business Performance

- Development load, latency, delivery and ledger thresholds: PASS.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 500; maximum 500.
- Scheduled: 3200 business requests/minute for 1m; completed: 3201.
- Business throughput: 3186.7 requests/minute; total HTTP requests including token renewals: 3204.
- Latency: p50=126.7 ms, p95=649.5 ms, p99=1110.2 ms.
- HTTP failure rate: 0%; checks: 3201 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Outbox: oldest pending maximum 1.038 seconds (limit 10); samples in outbox-samples.csv.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-perf-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 9085; missing resource samples do not imply zero wait or errors.
- Dataset: 480 synthetic accounts/cards and 480 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- Approved development limits: HTTP failure <1%, zero dropped/interrupted iterations, p95 <=1000 ms, oldest pending <=10 s, zero ledger differences. Formal acceptance also requires 30 minutes at 3200/min and separate recovery evidence. Production capacity and future business consumers belong to later stages.
- Run ID: 25d9a89e9f744fd4b430dd6417840f06
