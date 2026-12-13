# K6 secure integration contract

This document records the contracts and current implementation boundary for customer-scoped Product, Quotation and AI integrations.

## 1. Customer authentication

Identity customer JWTs contain:
- `userId`: the customer UUID and authoritative ownership principal
- `roles`: role authorities such as `ROLE_CUSTOMER`
- `iss`, `aud`, `iat`, and `exp`

The Lifecycle implementation now authenticates the JWT signature through Identity's JWKS endpoint, validates issuer, audience and standard time claims, requires `ROLE_CUSTOMER`, and derives the customer UUID exclusively from the verified `userId` claim. The request body's `customerId` is optional and ignored.

### Signing-algorithm alignment

Identity's normal customer-token path issues RS256 JWTs. Product Service's RS256/JWKS decoder has been merged to main in [Product Service PR #4](https://github.com/FixForward/fixforward-product-service/pull/4). Its HS256 compatibility decoder is disabled by default and enabled only for synthetic HS256 Postman tests in CI.

- Identity JWKS endpoint: `/oauth2/jwks`
- Default expected issuer: `http://localhost:8080`
- Default expected audience: `fixforward-api`

Product Service's RS256/JWKS migration is merged. Do not enable the legacy HS256 option in production. Local CI compatibility is not evidence that a deployed environment has been configured correctly.

## 2. Product ownership

Product Service exposes `GET /api/products/{productId}/passport`. It authenticates the customer JWT and resolves the customer from the signed `userId` claim before returning the passport.

Lifecycle now calls this endpoint with the original bearer token after Lifecycle's own JWT validation and before creating an assessment. A 401/403/404 or transport failure fails closed; Lifecycle does not create an assessment using caller-supplied product or customer identity.

The Product HTTP client tests verify the original bearer token is forwarded and 403/503 responses fail closed. The controller test verifies the owner is derived from the JWT even when the request body omits `customerId`.

## 3. Financial calculation input contract

The current Lifecycle create request contains product ID, condition score and age. That is insufficient to calculate actual monetary outcomes.

The financial calculation contract must receive sourced, currency-tagged values:
- repair estimate (including currency and quote ID/source)
- replacement price (including source and observation date)
- sell/resale value or trade-in offer (including source and expiry)
- refurbishment cost and expected resale value
- recycling/parts-recovery value and processing cost
- applicable taxes/fees where the value is tax-inclusive or tax-exclusive

All monetary calculations use `BigDecimal`, a single ISO-4217 currency per assessment, explicit rounding, and no fabricated fallback prices. Missing inputs make the relevant option unevaluable rather than assigning a zero or guessed market price. Scores and estimated monetary values must be separate fields.

## 4. Quotation integration
Quotation Service exposes `GET /api/v1/quotations?repairRequestId=...` and returns customer-scoped quotation details. Lifecycle forwards the original customer Bearer token and therefore relies on both services' verified customer ownership checks.

Lifecycle uses only one quotation status for repair evidence: `ACCEPTED`. It maps that quotation's total and currency into a sourced repair estimate, records the quotation ID as `sourceReference`, and uses its creation time as `observedAt`. Submitted, cancelled and rejected quotations are ignored. A caller-supplied repair estimate is preserved and cannot be overwritten. If the dependency is unavailable or rejects the repair-request ownership check, assessment creation fails closed.

## 5. AI explanation integration

AI Service lifecycle explanation endpoint is implemented in [AI Service PR #16](https://github.com/FixForward/fixforward-ai-service/pull/16). Lifecycle now calls it through a customer-scoped `GET /api/v1/lifecycle-assessments/{id}/explanation` endpoint. The AI endpoint uses the prototype `X-Service-Token` filter only; production OAuth2 service authentication remains pending.

Implemented in the current K6 branch: Lifecycle sends its persisted deterministic option snapshot to the dedicated AI explanation API. The response contains narrative only; the AI validator requires one explanation per option and rejects numeric/currency claims. The Lifecycle client uses the prototype shared token, maps upstream failures to safe 502/503 responses and does not alter the persisted assessment. Production OAuth2, strict retry policy and live AI/Groq verification remain pending.

## 6. Required integration tests

Completed in the current K6 PRs:
- Lifecycle rejects unauthenticated assessment requests.
- Lifecycle owner is derived from verified JWT claims; request-body customer identity is not required.
- Product passport call forwards the original bearer token.
- Product 403 and service-unavailable responses fail closed.
- Product JWT decoder validates RS256 through a JWKS endpoint, rejects wrong audience, and rejects HS256 by default.
- Lifecycle AI explanation client posts deterministic assessment snapshots with the configured internal token; mocked HTTP contract tests pass.
- AI Service lifecycle explanation API CI passed; Product listing API CI passed.
- Product's explicit CI-only legacy HS256 option is covered by a test.
- Product's existing Newman collection passes in CI.

The deployed integration should verify:
- Real Identity-issued RS256 tokens are accepted by Product, Quotation and Lifecycle using the deployed JWKS URL.
- Customer A cannot retrieve Customer B's product passport, quotation or assessment.
- Invalid, expired, wrong-issuer and wrong-audience tokens are rejected by the deployed services.
- Product, Quotation and AI 401/403/404/timeout responses fail closed in the running integrated flow.

## 7. Deterministic lifecycle calculation rules

The K6 development plan names the lifecycle alternatives and requires deterministic calculations/ranking, but it does not prescribe numerical thresholds, weighting coefficients or valuation formulas. The current engine therefore uses explicit, auditable arithmetic over sourced inputs rather than inventing market prices or silently applying arbitrary age/condition thresholds.

### Required financial evidence

Each monetary input contains:
- amount (non-negative decimal)
- ISO-4217 currency
- source description
- optional source/reference identifier
- observation timestamp

All supplied monetary evidence in one assessment must use the same currency. Values are retained in the assessment evidence snapshot. Missing evidence produces `INSUFFICIENT_DATA`; it is never replaced with zero or a guessed price.

### Current deterministic calculations

| Option | Calculation / evidence rule |
|---|---|
| Repair | Replacement price − repair estimate |
| Replace | Baseline; requires a sourced replacement price; net advantage is zero |
| Sell | Sale offer − selling fees |
| Exchange | Sourced trade-in credit; requires a replacement price for the baseline |
| Refurbish | Expected resale value − refurbishment cost |
| Resale | Sourced expected resale proceeds; no preparation cost is inferred |
| Recycle | Recycler proceeds/credit − collection or processing cost |
| Parts recovery | Recoverable-parts value − recovery/processing cost |
| Continue using | Non-financial; requires inspection source, reference and observation timestamp confirming safe use and no critical safety issue |
| Donate | Non-financial; requires receiving-organisation acceptance source/reference/timestamp and inspection evidence clearing critical safety issues |

Financial alternatives are ranked by net value descending, with option name as a deterministic tie-break. A relative score from 0–100 is calculated against the best positive net value in the same assessment. If there is no positive net value, scores are zero. Non-financial and unevaluable options do not receive a financial rank or score. Safety-blocked options are explicitly marked `BLOCKED_FOR_SAFETY`.

### Interpretation and domain approval

- The engine's `estimatedValue` response field currently represents the option's calculated net financial outcome/advantage, not an independent market valuation.
- Condition score and product age are retained as assessment context. The project brief does not define defensible thresholds or weighting for those fields, so they are not used to invent a feasibility cutoff or distort financial ranking.
- In this implementation, `feasible=true` means the option has the minimum supplied evidence and is not blocked by the supplied safety flag. It does not certify physical repairability, legal transferability, recycler acceptance or operational availability beyond the evidence supplied. Those require verified inspection/provider/market evidence from their owning services.
- A quotation, trade-in offer, market valuation, recycler offer or inspection fact must come from its named source. The API records caller-supplied provenance but does not independently verify the source; integration with the owning service/provider and trust boundary is still required before production decisions.
- These formulas are deterministic and auditable, but business-owner approval is still required for the comparative treatment of options with different outcomes (retaining/repairing a product versus selling/recycling it), and for any future condition/age weighting.

### Remaining K6 business integration

The secure integration boundaries are implemented. Remaining production work is deployment verification and explicit business approval of any future condition/age weighting. AI may explain results but must never modify values, feasibility states or ranks.

## Current implementation boundary

The current K6 implementation contains customer JWT authentication, customer-scoped assessment retrieval, Product Passport verification, accepted-quotation repair-estimate mapping, lifecycle AI explanation integration, auditable evidence snapshots and deterministic ranking.

Runtime JWKS URL, issuer, audience, service URLs and internal AI token must be confirmed in each deployed environment. A final live deployment E2E run and optional domain-owner approval of condition/age weighting remain deployment/release gates, not missing K6 application code.
