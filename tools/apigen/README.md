# OpenAPI contract checks

This directory contains the versioned OpenAPI lint and compatibility tooling.
The canonical contracts live in `../../docs/api/openapi/`; generated output is
not authoritative.

```powershell
npm ci --prefix tools/apigen
npm test --prefix tools/apigen
npm run api:lint --prefix tools/apigen
$env:OPENAPI_BASE_SHA = "<base-commit>"
npm run api:diff --prefix tools/apigen
```

The lint command validates OpenAPI 3.x and the repository's operation,
description, parameter example, Result envelope, business error, pagination,
security, and idempotency requirements. CI compares modified contracts with
the pull request base and rejects major breaking changes or deletion of an
existing service contract. A newly added contract has no prior consumer
contract to compare.
