# N9E Configuration

`greptimedb-datasource.json` records the Prometheus-like query data source.
On a fresh MySQL volume, create it from the N9E data source page using this
configuration. Categraf writes metrics through N9E Pushgw to
`http://greptimedb:4000/v1/prometheus/write`.

`onecard-service-overview.json` is the initial dashboard template for all
`onecard-*` applications. `onecard-service-availability.json` is a disabled
alert rule template. Bind both to the GreptimeDB data source when importing.
Enable the alert only after the service labels and notification routing are
confirmed in the target environment.

`onecard-device-observability.json` adds device HTTP route/status, active
connections, outbox publish/retry rates, pending backlog age, and manual-review
panels. With the device database enabled, the service refreshes its persisted
connection and outbox gauges every 15 seconds and records observed backlog
drain duration. `onecard-device-alerts.json`
contains disabled templates for authentication failures, old backlog, manual
review events, publish failures, and database metric refresh failures. Enable
them only after the device metrics are present in GreptimeDB and the alert
thresholds and notification routing are verified.

`onecard-transaction-alerts.json` contains a disabled alert for failed audited
device-consumption DLQ replays. The service overview dashboard includes replay
outcomes by result. Enable the alert only after the transaction replay metric
is present in GreptimeDB and the transaction on-call route is confirmed.

`onecard-payment-alerts.json` covers reconciliation imports awaiting processing
or manual review and verified payment callbacks awaiting recovery. The local
validation profile has no notification channels. The clearing gauge returns to
zero on the next refresh after an import reaches `MATCHED`, and the callback
gauge returns to zero after pending recovery events reach a terminal processing
state. The service overview includes Alipay signature outcomes, callback recovery
delay, pending events, provider operation rates and latency, account posting
delay, and refund convergence delay. Provider outcome rates distinguish the
configured Alipay product, operation and normalized outcome while keeping raw
provider error codes out of metric labels. Clearing pending-import metrics
refresh from the database every 15 seconds outside the scrape request. The alert
and dashboard track the last successful refresh so a database outage does not
block Prometheus scraping.

`onecard-notification-alerts.json` contains disabled templates for provider
temporary failures, rate limits, unknown results and delivery failures. Enable
them only after notification metrics, dead-letter routing and recovery actions
are verified in the target environment.
