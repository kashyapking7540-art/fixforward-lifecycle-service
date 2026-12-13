# K6 Lifecycle Decision Service

## Scope and decision semantics

The service creates a persisted assessment and returns a deterministic ranking of lifecycle options. The current screening model considers product age and condition. It supports repair, continue using, replace, sell, exchange/trade-in, refurbish, resale, donate, recycle and parts recovery.

**Important limitation:** condition/age screening scores are not currency values, market valuations, repair estimates or safety certifications. The service does not invent resale prices or exchange offers. A financial recommendation requires actual repair estimates, replacement prices, historical repair/maintenance costs, remaining useful life and sourced resale/trade-in/refurbishment/recycling values. Safety and donation eligibility require inspection.

## API

- `POST /api/v1/lifecycle-assessments` — create an assessment.
- `GET /api/v1/lifecycle-assessments/{id}` — retrieve an assessment.
- `GET /actuator/health` — health.

Create request:

```json
{
  "productId": "11111111-1111-4111-8111-111111111111",
  "customerId": "22222222-2222-4222-8222-222222222222",
  "repairRequestId": null,
  "conditionScore": 72,
  "ageYears": 4
}
```

Condition is 0–100; age is non-negative. The response returns feasible/infeasible options sorted by screening score, highest first. Scores are heuristic comparison scores and must not be displayed as monetary amounts.

## Current integrations and explicit blockers

### Product Service
Lifecycle verifies the product with authenticated `GET /api/products/{productId}/passport`. The original customer Bearer token is forwarded; Product Service independently derives ownership from the signed JWT `userId` claim. A 401, 403, 404 or transport failure rejects assessment creation.

### Quotation Service

Quotation Service is queried with the authenticated customer's original Bearer token at `GET /api/v1/quotations?repairRequestId={id}`; it enforces ownership. Only an `ACCEPTED` quotation is mapped to sourced repair-estimate evidence, using its total, currency, ID and creation time. An explicit caller-supplied repair estimate is preserved. Non-accepted quotations are ignored. If multiple accepted quotations exist, required evidence is incomplete, or either dependency is unavailable, assessment creation fails closed. The deterministic lifecycle engine remains authoritative; quotation evidence informs the repair option but does not set the recommendation or ranking.

### AI Service
Lifecycle calls `POST /api/v1/lifecycle-explanations` with the configured internal service token. It sends only the persisted deterministic assessment snapshot. AI output is narrative-only and cannot change calculated values, ranks or feasibility. The shared-token mode is a development/deployment bridge; production service OAuth2 can replace it without changing the deterministic engine.

## Verification status

The automated CI workflow runs Java 21 Maven verification, validates Compose configuration and builds the Docker image. CI does not perform a live cross-service integration or a live model call. Local Docker/Postman execution must be recorded separately from CI results.

## Local run

```bash
mvn -B clean verify
docker compose up --build --detach
curl http://localhost:8087/actuator/health
```
