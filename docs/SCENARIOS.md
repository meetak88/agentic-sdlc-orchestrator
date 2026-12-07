# Scenarios

Three scenarios and four fault drills, all on the mock model. Commands are in
[scenarios/README.md](../scenarios/README.md). The figures below come from the saved runs; timings differ
per machine.

The requirement analysis, design, plan and code are fixed mock answers. What these runs demonstrate is
the orchestration and the validation around them: the graph, gates, policy, approvals, real Maven builds,
rollback and audit.

| Run | Ends | Tests | Audit events | Evidence |
|---|---|---|---|---|
| greenfield | `COMPLETED` | 10 | 54 | [scenarios/greenfield](../scenarios/greenfield/summary.md) |
| brownfield | `COMPLETED` | 14 | 56 | [scenarios/brownfield](../scenarios/brownfield/summary.md) |
| ambiguous, with re-plan | `COMPLETED` | 11 | 131 | [scenarios/ambiguous](../scenarios/ambiguous/summary.md) |
| llm-outage | `COMPLETED` | 14 | 70 | [faults/llm-outage](../scenarios/faults/llm-outage/summary.md) |
| bad-patch | `FAILED` | red | 90 | [faults/bad-patch](../scenarios/faults/bad-patch/summary.md) |
| secret-leak | `FAILED` | not run | 35 | [faults/secret-leak](../scenarios/faults/secret-leak/summary.md) |
| flaky-tests | `COMPLETED` | 14 | 57 | [faults/flaky-tests](../scenarios/faults/flaky-tests/summary.md) |

## The two versions of the product

- **v1**, [`scenarios/greenfield/workspace/`](../scenarios/greenfield/workspace/): the greenfield output,
  with a planted bug. Brownfield, ambiguous and the drills start from a copy of it.
- **v2**, [`url-shortener/`](../url-shortener/): the output of the brownfield run, shipped as the product.
  A taken alias returns 409, proved by `LinkApiTest.takenAliasIsAConflictNotAServerError`.

`ShippedProductTest` fails the build if either folder drifts from what the mock produces.

## 1. Greenfield: build the shortener

**Input** ([requirement.txt](../scenarios/greenfield/requirement.txt)): create short links with optional
aliases, redirect, click analytics, delete, health; no raw IP addresses; p95 redirect under 50 ms;
7-character codes.

**Decomposition**
- Five functional requirements (create, redirect, analytics, delete, health), two non-functional, five
  acceptance criteria. Two assumptions, neither high impact: no authentication, 60 creations per minute.
- Plan of seven tasks: build file → configuration and migration → domain → service → web layer → tests,
  with contract and readme after the web layer.
- Declared for approval: `pom.xml`, `application.yml`, the first migration, ten dependencies.

**Path:** intake → requirements → design → plan → *design_approval* → implement →
{tests, security_review, docs} → release_readiness → *release_approval*. `clarify` and
`codebase_analysis` are skipped.

**Validation:** all gates in [ARCHITECTURE.md](ARCHITECTURE.md#gates); `mvn test` and `mvn verify` on the
generated project (10 tests, line coverage 0.95); 20 files, 998 lines, within policy limits.

**Audit log:** two `stage_skipped`; `approval` followed by `change_grant`; `snapshot` before the first
write; two `edits_applied` (code, then docs); `fork` and `join`; a second `approval`.

**Result:** v1, saved in [`scenarios/greenfield/workspace/`](../scenarios/greenfield/workspace/). It has one
planted defect: a custom alias that is already taken returns HTTP 500. The requirements include an
acceptance criterion for this (409), no v1 test checks it, and the release gate still passes. That is a
real gap in the gates, listed under [limitations](TESTING_AND_LIMITATIONS.md#limitations).

## 2. Brownfield: add link expiry and fix the alias bug

**Input** ([requirement.txt](../scenarios/brownfield/requirement.txt)): optional `ttl_seconds`
(60 seconds to 365 days), expired links return 410 and are not counted; a taken alias must return 409
`alias_conflict`; existing clients and data keep working. The workspace starts as a copy of v1, bug
included.

**Decomposition**
- Three functional requirements and one on backward compatibility.
- Codebase analysis scans the Java sources for packages, routes and entities, then names the impacted
  files: `Link`, `LinkService`, `LinkController`, `ApiExceptionHandler`, `application.yml`, `openapi.yaml`,
  `pom.xml`.
  Risks: cached links must be re-checked for expiry; the new column must be nullable.
- Six tasks: migration and settings → entity and service → API → regression tests, then contract and readme.
- Declared for approval: the new migration, `application.yml` and `pom.xml` (version 1.1.0 only). No new
  dependency.

**Path:** as greenfield, but `codebase_analysis` runs in parallel with `requirements` and both join at
`design`.

**Validation:** 14 tests, including expiry after a cache hit and the 409 regression test; line coverage
0.95; 11 files, 149 lines. The result is what `url-shortener/` now contains.

**Audit log:** `workspace_seeded` with the source folder and a hash of the copied code; first `fork` is
requirements with codebase_analysis; the `decision` of the analysis; `change_grant` names the three files.

## 3. Ambiguous: "Make links more secure"

**Input** ([requirement.txt](../scenarios/ambiguous/requirement.txt)): that one sentence. Starts from a
copy of v1, not from the shipped v2, so its result has neither expiry nor the alias fix.

**Decomposition**
- A deterministic word check flags "secure" and the missing measurable target before any model call.
- Assumptions: threat scope (high; default: reject private, loopback and link-local targets),
  authentication (high; default: none), code length (medium; default: 7). Three open questions.
  See [clarifications.md](../scenarios/ambiguous/clarifications.md).

**Path**, three invocations of one run:
1. intake → {requirements, codebase_analysis} → **stop at `clarify`**. No code is written.
2. The demo script approves the defaults (recorded as automatic) → design → plan → *design_approval* →
   implement → validation → *release_approval*.
3. Revised answers from
   [ambiguous_answers_revised.json](../scenarios/ambiguous_answers_revised.json) ask for 10-character
   codes. `intake` and `codebase_analysis` are reused; `clarify` is skipped because nothing high impact is
   open; the other eight stages run again, and both approvals are asked again.

**Validation:** 11 tests, including the rejected address forms and the new code length; line coverage 0.95;
4 files changed.

**Audit log:** `safe_stop` and a pending `approval` at `clarify`; `run_resumed` twice; `stage_reused`;
`stage_invalidated`; `workspace_reset` before the second implementation; new `evidence_hash` values on the
repeated approvals. The summary has a "Resumes and re-planning" table.

## Fault drills

All four run the brownfield requirement with one injected failure
([`Fault`](../orchestrator-agents/src/main/java/org/sdlcagents/agents/fault/Fault.java)). Decomposition is
that of brownfield. Only the failure is simulated; the reaction is the normal code.

### llm-outage

- **Input:** the primary model throws on every call.
- **Path:** the full graph. Each model call is tried up to three times; the circuit breaker opens, later
  calls skip the primary, and the mock fallback answers.
- **Validation:** same gates and tests as brownfield; the release report, release approval request and
  summary start with `MOCK FALLBACK USED`.
- **Audit log:** 6 `llm_attempt_failed`, 1 `llm_circuit_opened`, 7 `llm_fallback`.

### bad-patch

- **Input:** every generated change makes a taken alias answer 500.
- **Path:** implement → tests fail → back to implement with the failure as feedback → three runs in total →
  rollback → safe stop. Release is never reached.
- **Validation:** two real tests fail each time; the drill compares the workspace with the seeded hash.
- **Audit log:** 3 `stage_attempt_failed`, 2 `feedback_loop`, `feedback_exhausted`, `rollback`,
  `safe_stop`. Metrics: success rate 0.889, one rollback.

### secret-leak

- **Input:** the generated `LinkService` contains a hard-coded API key (a fake value).
- **Path:** stops at `implement`. A policy violation is not retried.
- **Validation:** nothing is written, no build runs; the drill searches every run file and the audit log
  for the value.
- **Audit log:** `policy_block` with rules `SEC-001` and `JSEC-004`, no `edits_applied`,
  `rollback_skipped`, `safe_stop`.

### flaky-tests

- **Input:** the first test run dies before reporting a result.
- **Path:** the test stage is retried and passes; the coding agent is not asked again.
- **Validation:** same as brownfield.
- **Audit log:** one `stage_retry` for `tests`, then `stage_succeeded`. Metrics: one retry, time to
  recovery about the length of one test run.
