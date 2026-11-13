# API Contracts

OpenAPI 3.x YAML under `docs/api/openapi/<service>.yaml` is the canonical HTTP
contract. Keep it in the same change as the service DTOs and implementation.
Internal account endpoints are documented here and are not exposed through the
Gateway unless a separate public route is approved.

Run `npm ci --prefix tools/apigen`, `npm test --prefix tools/apigen`, and
`npm run api:lint --prefix tools/apigen` to validate the documents. Pull
requests also compare changed contracts against their base revision and fail
when Redocly classifies a change as breaking.
