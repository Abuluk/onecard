# Four-account lower-rate diagnostic

- Four sites each used one synthetic account/card. The 30-second arrival rate was 400/minute with the 92/7/1 mix; the original database settings were used (6G memory limit, 2G tenant memory, 4G cache threshold).
- All 200 requests completed without failure, dropped starts or interruption. p50 was 13.1 seconds and p95 23.2 seconds; throughput including the drain period was 219.4/minute. This is a single shared-host diagnostic, not proof of sustainable capacity or an approved latency target.
- The final database snapshot recorded no pending or manual-review events and zero balance projection or journal balance discrepancies.
- These results cannot be directly compared to the 3,200/minute extreme hotspot diagnostic because the database configuration and run conditions differed.
