# Engineering summary: brownfield

- Run: `brownfield-81b6d299`
- Status: **COMPLETED**
- Model profile: mock
- Standing approvals (--auto-approve): yes
- **Fault drill: llm-outage** (the failure was injected on purpose)
- Audit chain: valid, 70 events

> **WARNING: MOCK FALLBACK USED** by codebase_analysis, requirements, design, plan, implement, docs, release_readiness. That output is canned, not the work of the real model.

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
| intake |  | SUCCEEDED | 1 | 0.063 |
| requirements | intake | SUCCEEDED | 1 | 3.297 |
| clarify | requirements | SKIPPED | 0 | 0.0 |
| codebase_analysis | intake | SUCCEEDED | 1 | 3.273 |
| design | requirements, clarify, codebase_analysis | SUCCEEDED | 1 | 0.035 |
| plan | design | SUCCEEDED | 1 | 0.047 |
| implement | plan, design | SUCCEEDED | 1 | 0.117 |
| security_review | implement | SUCCEEDED | 1 | 0.068 |
| tests | implement | SUCCEEDED | 1 | 26.925 |
| docs | implement | SUCCEEDED | 1 | 0.081 |
| release_readiness | tests, security_review, docs | SUCCEEDED | 1 | 26.963 |

## Approvals

| Checkpoint | Decision | Approver | How |
|---|---|---|---|
| design_approval | APPROVED | demo-tech-lead | AUTO (no human) |
| release_approval | APPROVED | demo-release-manager | AUTO (no human) |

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
| D-IMP-1 | implement | Wrote 9 files | MOCK: link expiry and alias collision fix from reviewed templates. | D-PLA-1, D-PLA-2 | agent |
| D-DOC-1 | docs | Updated [openapi.yaml, README.md] | MOCK: contract and readme for v1.1. | D-IMP-1 | agent |
| D-TES-1 | tests | 14 tests passed | Maven test on the workspace | D-IMP-1 | agent |
| D-REL-1 | release_readiness | Release candidate 1.1.0 is ready | checklist computed from build, policy and change log | D-TES-1, D-DOC-1 | agent |
| D-REL-2 | release_readiness | Approved checkpoint 'release_approval' | standing approval for unattended demo (UAT) | D-REL-1 | demo-release-manager |

## Changed files (11)

- `README.md`: 4 lines
- `openapi.yaml`: 8 lines
- `pom.xml`: 2 lines
- `src/main/java/org/sdlcagents/urlshortener/ApiExceptionHandler.java`: 22 lines
- `src/main/java/org/sdlcagents/urlshortener/Link.java`: 12 lines
- `src/main/java/org/sdlcagents/urlshortener/LinkController.java`: 11 lines
- `src/main/java/org/sdlcagents/urlshortener/LinkService.java`: 50 lines
- `src/main/resources/application.yml`: 2 lines
- `src/main/resources/db/migration/V2__add_link_expiry.sql`: 3 lines
- `src/test/java/org/sdlcagents/urlshortener/LinkApiTest.java`: 29 lines
- `src/test/java/org/sdlcagents/urlshortener/LinkServiceTest.java`: 6 lines

## Test and release evidence

- Tests: 14 run, 0 failures, 0 errors
- Line coverage: 0.953
- [x] mvn verify succeeds
- [x] tests pass
- [x] line coverage >= 0.7
- [x] no blocking policy finding
- [x] documentation updated
- [x] change within policy limits

## Metrics per invocation

| # | End to end (s) | Success rate | Retries | Fallbacks | Rollbacks | MTTR (s) | Reused |
|---|---|---|---|---|---|---|---|
| 1 | 57.647 | 1.0 | 0 | 7 | 0 | - | 0 |
