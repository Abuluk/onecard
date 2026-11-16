# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- The run was interrupted after approximately 2m34s to limit outbox accumulation on the shared development database. It did not complete the 30-minute target; 542 interrupted requests may have committed after the client stopped waiting.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30m; completed: 7384.
- HTTP throughput: 2867.5 requests/minute.
- Latency: p50=2050.5 ms, p95=10982.6 ms, p99=14203.5 ms.
- HTTP failure rate: 0%; checks: 7384 passed, 0 failed; dropped iterations: 313.
- Interrupted iterations: 542; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-metrics-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1776 synthetic accounts/cards and 960 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- During this run `cache_wash_threshold` was temporarily 2G and was restored to 4G afterward. The post-interruption snapshot found 7,019 pending outbox events and zero balance or journal mismatches; a later query showed all 27,791 events published.
- With thousands of events pending, OceanBase's plan for the original relay query estimated a 5,571-row range scan followed by a top-N sort. Ordering by next-attempt time and event ID uses the existing delivery index with a 100-row limit and no sort. In a rolling audit sample while the queue was concurrently draining, the old and new queries each had 13 executions, averaging 1,039 ms and 396 ms respectively; this is not an end-to-end relay throughput result.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: ecd30d2b235f4402aa610521990ce051
