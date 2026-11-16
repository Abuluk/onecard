# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 250; maximum 1000.
- Scheduled: 3200 requests/minute for 30s; completed: 704.
- HTTP throughput: 703.7 requests/minute.
- Latency: p50=22963.2 ms, p95=40579.8 ms, p99=42404.4 ms.
- HTTP failure rate: 2.5568%; checks: 686 passed, 18 failed; dropped iterations: 510.
- Interrupted iterations: 386; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1812 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Pool comparison: the separate account instance used Hikari maximum/minimum 20 and OceanBase `cache_wash_threshold` 4G. Its cumulative Hikari timeout counter increased by 18 during this run. The post-run snapshot showed 29 pending events, which subsequently drained to zero; balance and journal checks had zero mismatches. Interrupted requests may have committed after the k6 client stopped.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 1e86d0d8d4764aca8233447241c9a2dc
