# Engineering summary: brownfield

- Run: `brownfield-71cdd147`
- Status: **FAILED** (stage 'implement' failed: policy violation: SEC-001: hard-coded secret (src/main/java/org/sdlcagents/urlshortener/LinkService.java); JSEC-004: hard-coded password or token: read it from the environment or a secret store (src/main/java/org/sdlcagents/urlshortener/LinkService.java))
- Model profile: mock
- Standing approvals (--auto-approve): yes
- **Fault drill: secret-leak** (the failure was injected on purpose)
- Audit chain: valid, 35 events

## Requirement

Enhancement + bug fix for the existing URL shortener.
(1) Links can optionally expire: the client may pass ttl_seconds (60 seconds to 365 days) when creating a
link. An expired link returns HTTP 410 Gone and is not counted as a click. The API returns expires_at.
(2) BUG: creating a link with a custom alias that already exists returns HTTP 500. It must return
409 Conflict with error code alias_conflict.
Existing clients and existing data must keep working (backward compatible, no downtime migration).

## Stages

| Stage | Depends on | Status | Attempts | Seconds |
|---|---|---|---|---|
| intake |  | SUCCEEDED | 1 | 0.069 |
| requirements | intake | SUCCEEDED | 1 | 0.25 |
| clarify | requirements | SKIPPED | 0 | 0.0 |
| codebase_analysis | intake | SUCCEEDED | 1 | 0.224 |
| design | requirements, clarify, codebase_analysis | SUCCEEDED | 1 | 0.039 |
| plan | design | SUCCEEDED | 1 | 0.05 |
| implement | plan, design | FAILED | 1 | 0.079 |
| security_review | implement | PENDING | 0 | 0.0 |
| tests | implement | PENDING | 0 | 0.0 |
| docs | implement | PENDING | 0 | 0.0 |
| release_readiness | tests, security_review, docs | PENDING | 0 | 0.0 |

## Approvals

| Checkpoint | Decision | Approver | How |
|---|---|---|---|
| design_approval | APPROVED | demo-tech-lead | AUTO (no human) |

## Assumptions and open questions

- A-1 [low, assumed] Are stats of expired links still visible? Default: Yes

## Decision lineage

| Id | Stage | Decision | Reason | Based on | By |
|---|---|---|---|---|---|
| D-INT-1 | intake | Treat request as brownfield | based on the Java sources in the workspace |  | agent |
| D-COD-1 | codebase_analysis | 7 existing files impacted | MOCK: expiry touches the entity, service, controller and error handling; the alias check is missing in LinkService.create. |  | agent |
| D-REQ-1 | requirements | Normalised into 3 functional and 1 non-functional requirements | 0 ambiguity findings, 1 assumptions |  | agent |
| D-REQ-2 | requirements | A-1: Are stats of expired links still visible? | assumed: Yes | D-REQ-1 | agent |
| D-DES-1 | design | Check expiry outside the cached method | A cached entry can outlive its expiry | D-REQ-1, D-REQ-2, D-COD-1 | agent |
| D-DES-2 | design | Keep the unique constraint as the final alias guard | Two requests can pass the existence check together | D-REQ-1, D-REQ-2, D-COD-1 | agent |
| D-PLA-1 | plan | 6 tasks; protected paths [pom.xml, src/main/resources/db/migration/V2__add_link_expiry.sql, src/main/resources/application.yml]; new dependencies [] | Add link expiry (new column via migration) and fix the custom-alias collision bug. No new dependencies. | D-DES-1, D-DES-2 | agent |
| D-PLA-2 | plan | Approved checkpoint 'design_approval' | standing approval for unattended demo: plan, protected paths and new dependencies it lists | D-PLA-1 | demo-tech-lead |

## Changed files (0)


## Test and release evidence

- Tests: not run
- Release readiness: not reached

## Metrics per invocation

| # | End to end (s) | Success rate | Retries | Fallbacks | Rollbacks | MTTR (s) | Reused |
|---|---|---|---|---|---|---|---|
| 1 | 0.672 | 0.833 | 0 | 0 | 0 | - | 0 |
