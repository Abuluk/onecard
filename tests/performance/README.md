# Account ledger load test

`account-ledger.js` sends the Stage 2 business mix through the private account
service API. Defaults are 3,200 requests per minute for 30 minutes with a
deterministic 92% debit, 7% credit, and 1% reversal sequence (96,000 scheduled
requests total). Each request is assigned to one of four site datasets, giving
800 scheduled requests per minute per site. The site is recorded in the k6 tag
and `sourceType`; all four streams use the configured `BASE_URL` and one k6
load generator. It fails the run when k6 drops iterations, the HTTP failure
rate reaches 1%, or successful API checks fall below 99%. Latency is reported;
no p95/p99 acceptance threshold is set until an account-service target is
approved.

The site and operation allocation can be checked without a running service:

```powershell
node --experimental-vm-modules --test tests/performance/account-ledger.test.mjs
```

The test requires active account/card pairs under exactly four site IDs and 960
unique, already-posted debit operation IDs (240 per site) with at least the
configured amount still reversible. Refund entries must identify the original
operation's account and site. Provision enough available balance for the debit
workload before running.
Use synthetic accounts and transactions only; the supplied bearer tokens must
be valid for the private account-service audience and have the corresponding
operation scope and authorized `azp`.
Enable the account database and outbox when collecting outbox backlog and
recovery metrics; this k6 script only measures HTTP business operations and
does not inspect database state.

Create a local data file outside version control with this shape:

```json
{
  "accounts": [
    { "siteId": "site-1", "accountId": "account-uuid-1", "cardId": "card-uuid-1" },
    { "siteId": "site-2", "accountId": "account-uuid-2", "cardId": "card-uuid-2" },
    { "siteId": "site-3", "accountId": "account-uuid-3", "cardId": "card-uuid-3" },
    { "siteId": "site-4", "accountId": "account-uuid-4", "cardId": "card-uuid-4" }
  ],
  "refundOriginals": [
    { "siteId": "site-1", "operationId": "posted-debit-operation-1", "accountId": "account-uuid-1" }
  ]
}
```

At the default workload, `refundOriginals` needs at least 960 unique entries,
with 240 assigned to each site. Each entry is used once. Set credentials only
in the runner environment; k6 does not write request bodies or authorization
headers to the summary.

PowerShell example:

```powershell
$env:BASE_URL = 'https://private-account-service'
$env:ACCOUNT_PERF_DATA_FILE = 'D:\load-data\account-ledger.json'
$env:ACCOUNT_PERF_DEBIT_TOKEN = '<transaction-service-token>'
$env:ACCOUNT_PERF_CREDIT_TOKEN = '<payment-adapter-or-clearing-token>'
$env:ACCOUNT_PERF_REFUND_TOKEN = '<authorized-reversal-token>'
k6 run tests/performance/account-ledger.js
```

Override `RATE_PER_MINUTE`, `DURATION`, `ACCOUNT_PERF_AMOUNT`, `PREALLOCATED_VUS`,
and `MAX_VUS` for smaller diagnostics. A reduced run validates wiring only and
is not the Stage 2 performance acceptance run. The full run still requires a
recorded OceanBase/service environment, hardware, build revision, and k6
summary/report.
