# API Contracts

OpenAPI 3.x YAML under `docs/api/openapi/<service>.yaml` is the canonical HTTP
contract. Keep it in the same change as the service DTOs and implementation.
Internal account endpoints are intended for service-to-service calls, not as
front-end contracts. The compose gateway route matches `/api/account/**`,
including internal paths; gateway security denies business requests by default,
while test and performance profiles have separate authorization rules. Account
service authorization still applies to requests reaching the service.
The account contract also describes its development-only probes and their
activation and authentication conditions. Framework-provided actuator endpoints
are operational endpoints, not custom business API contracts.

These files are static OpenAPI documents; the services do not currently expose
Swagger UI or a runtime OpenAPI endpoint.

Run `npm ci --prefix tools/apigen`, `npm test --prefix tools/apigen`, and
`npm run api:lint --prefix tools/apigen` to validate the documents. Pull
requests also compare changed contracts against their base revision and fail
when Redocly classifies a change as breaking.
