# Stage 2 Account Business Performance

- HTTP/load thresholds: PASS for this 30-second diagnostic; this alone is not stage acceptance. The original report incorrectly marked the run FAIL because k6 scheduled one additional iteration at the exact duration boundary; the script now accepts that boundary case.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30s; completed: 1601.
- HTTP throughput: 3156.4 requests/minute.
- Latency: p50=97.5 ms, p95=540.3 ms, p99=834.9 ms.
- HTTP failure rate: 0%; checks: 1601 passed, 0 failed; dropped iterations: 0.
- Interrupted iterations: 0; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 977 synthetic accounts/cards and 16 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- Controlled configuration experiment: `cache_wash_threshold` was temporarily set to 2G during this run and restored to 4G afterwards. The 4G baseline 30-second diagnostic completed 1,042 requests, dropped 413 iterations, and had p95 30.86 seconds; this run completed 1,601, dropped none, and had p95 0.54 seconds. These are short single runs under a shared host and do not establish 30-minute capacity or a production setting.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 23d790372bad40d494850a02db1a2b97
