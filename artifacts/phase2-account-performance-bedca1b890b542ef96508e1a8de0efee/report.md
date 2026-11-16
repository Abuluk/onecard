# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS for this 5-second diagnostic; this alone is not stage acceptance. The original report incorrectly marked this run FAIL because the script rounded 266.67 scheduled iterations down to 266; k6 scheduled and completed 267. The script has been corrected.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 5s; completed: 267.
- HTTP throughput: 845 requests/minute.
- Latency: p50=7863.2 ms, p95=13665.2 ms, p99=13961.7 ms.
- HTTP failure rate: 0%; checks: 267 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 965 synthetic accounts/cards and 4 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- During the run, a transient OceanBase SQL audit sample showed USER_IO event `db file data read`: 557 INSERT samples averaged 65.9 ms of total wait, 350 SELECT samples averaged 45.5 ms, and 126 UPDATE samples averaged 28.8 ms. A concurrent sample of 112 transaction completions averaged 162.3 ms of commit time. The audit is a rolling sample, not a complete trace; it does not identify the physical storage or explain the commit delay.
- The post-run snapshot had zero balance and journal mismatches and 111 pending outbox events; a later query showed all 17,610 events published.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: bedca1b890b542ef96508e1a8de0efee
