# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1042.
- HTTP throughput: 1041.8 requests/minute.
- Latency: p50=18002.9 ms, p95=30856.2 ms, p99=33630.2 ms.
- HTTP failure rate: 0%; checks: 1042 passed, 0 failed; dropped iterations: 413.
- k6 interrupted 146 iterations at the end of its graceful stop; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 977 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- Two samples showed all 10 pool connections active with 189 and 185 requests waiting. At the post-run snapshot balance and journal mismatches were zero and 799 outbox events were pending; a later query found all 16,791 events published. This establishes pool saturation for this run, not the underlying cause of slow transactions.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: ef9ac4ab9dab48bd9fc2175247db4fb8
