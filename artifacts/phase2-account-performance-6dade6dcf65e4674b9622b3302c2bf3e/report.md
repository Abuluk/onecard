# Stage 2 Account Business Performance

- HTTP/load thresholds: FAIL; this alone is not stage acceptance.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- k6 VUs: preallocated 250; maximum 1000.
- Scheduled: 3200 requests/minute for 2m; completed: 5295.
- HTTP throughput: 2117.4 requests/minute.
- Latency: p50=3798.8 ms, p95=30674.5 ms, p99=39722.3 ms.
- HTTP failure rate: 0.0189%; checks: 5294 passed, 1 failed; dropped iterations: 697.
- Interrupted iterations: 408; interrupted requests may still commit on the server.
- Environment: remote Docker on 192.168.0.41; account container onecard-dev-account-pool20-phase2, Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 1796 synthetic accounts/cards and 64 refund originals supplied by the selected fixture file.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Hikari maximum/minimum was 20; `cache_wash_threshold` was temporarily 2G and restored to 4G. The end snapshot had 2,122 pending events, zero manual-review events, and zero balance or journal mismatches. Interrupted requests may have committed after the client stopped.
- A rolling OceanBase audit sample during the run contained 156 business transaction commits averaging 372.7 ms, plus several insert fingerprints averaging 28.5-67.9 ms. The host's `/proc/pressure/io` immediately after the run showed `some avg60=36.77` and `full avg60=33.49`; the virtual disk identifies as a QEMU hard disk. These shared-host samples indicate substantial I/O pressure but do not isolate the physical storage cause.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: 6dade6dcf65e4674b9622b3302c2bf3e
