# Stage 2 Account Business Performance

- Result: FAIL
- Run was interrupted after 3m23s when the 1,000 VU ceiling was reached and iterations were being dropped. The 30-minute target was not completed; 1,000 iterations were interrupted, so completed HTTP requests do not represent all database effects.
- Workload: 3200 requests/minute across four sites; operation mix is debit/credit/refund 92/7/1.
- Scheduled: 3200 requests/minute for 30m; completed: 5719.
- HTTP throughput: 1689.5 requests/minute.
- Latency: p50=1444 ms, p95=49313.8 ms, p99=53819.9 ms.
- HTTP failure rate: 0.1224%; checks: 5712 passed, 7 failed; dropped iterations: 4112.
- Environment: remote Docker on 192.168.0.41; account-service Java 25; OceanBase 4.4.2; RocketMQ 5.3.1; k6 2.3.0.
- Dataset: 961 synthetic accounts/cards and 960 posted refund originals; each account was provisioned with 10.00 CNY.
- Distribution assumption: uniform by site and account; no hot-account or read workload was specified.
- Database invariant and outbox samples are in database-before.txt and database-after.txt; container/host samples are in resource-samples.csv.
- At the post-interruption snapshot, balance and journal mismatch counts were zero and 5,437 outbox events were pending; relay recovery was still in progress. The account-service log recorded transaction creation errors; Hikari samples were unavailable, so the root cause is not established.
- OpenAPI/SLA note: latency is reported only; no p95/p99 development threshold or approved financial maximum exists.
- Run ID: ce10d4cb49f340d19d6986d379c2a827
