# Clearing metrics and report operations

The pending reconciliation gauge refreshes from the clearing database every 15 seconds. Prometheus scraping reads the cached value and does not query the database.

`onecard_clearing_reconciliation_metrics_refresh_enabled` indicates whether database refresh is enabled. `onecard_clearing_reconciliation_pending_imports_refresh_success_timestamp_seconds` records the last successful refresh time. The N9E alert fires when refresh is enabled and the timestamp is zero or older than 60 seconds.

When the alert fires, inspect clearing-service database connectivity and the `Failed to refresh pending reconciliation metrics` log message. The pending count retains its last successful value until the next refresh succeeds. A zero refresh timestamp means the service has not yet completed a successful refresh.

The read-only batch report queries the clearing database and uses keyset pagination. Its registered-time cutoff is a `create_time` upper bound, not a database commit watermark. Batch status can change between page requests. Business-day reporting and report-load limits remain pending the approved business-day definition and workload target.
