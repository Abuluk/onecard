# Stage 2 Account Business Performance

- Development load, latency, delivery and ledger thresholds: FAIL.
- Workload: 3200 requests/minute across four sites; target debit/credit/refund pattern is 92/7/1 per 100 iterations. Short or interrupted runs may differ.
- k6 VUs: preallocated 250; maximum 500.
- Scheduled: 3200 business requests/minute for 1m; completed: 3200.
- Business throughput: 3191.6 requests/minute; total HTTP requests including token renewals: 3203.
- Latency: p50=413.6 ms, p95=3332.7 ms, p99=4560.4 ms.
- HTTP failure rate: 0%; checks: 3200 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Outbox: oldest pending maximum 2.606 seconds (limit 10); samples in outbox-samples.csv.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool60-mgmt-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Container-local management port: 9085; missing resource samples do not imply zero wait or errors.
- Dataset: 1796 synthetic accounts/cards and 48 refund originals supplied by the selected fixture file.
- Distribution: uniform by site and across the accounts supplied for each site; no read workload.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- Approved development limits: HTTP failure <1%, zero dropped/interrupted iterations, p95 <=1000 ms, oldest pending <=10 s, zero ledger differences. Formal acceptance also requires 30 minutes at 3200/min and separate recovery evidence. Production capacity and future business consumers belong to later stages.
- Run ID: f7e35ca0e333422faf30a77bf835c2ec
