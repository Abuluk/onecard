# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1601.
- HTTP throughput: 3184.5 requests/minute.
- Latency: p50=1252 ms, p95=3599 ms, p99=4088.4 ms.
- HTTP failure rate: 0%; checks: 1601 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1780 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- Both updated relay containers were running against the same test schema. `cache_wash_threshold` was temporarily 2G for comparability with the earlier diagnostic, then restored to 4G. The database snapshot had zero balance and journal mismatches, 1,198 events pending and 403 newly published; the backlog was still draining after the run. These observations do not establish sustained relay throughput.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 8533da3ddd274da88f48fd49ed4e895a
