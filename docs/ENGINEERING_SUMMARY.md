# Engineering summary

## Plan and rationale

**Goal:** take a written request all the way to something an engineer can review and release, with agents
doing the work and people keeping control. The product is a URL shortener.

**Approach:** put the control logic in plain, testable Java and treat every model answer as untrusted data.
Agents return structured records and edit sets; the orchestrator owns routing, gates, policy, approvals,
audit and metrics. The design of a colleague's Python reference was ported to Java.

**Build order:** governance engine first (tested with fake agents), then agents and persistence, then the
API and the generated product, then scenarios, re-planning and fault drills. Each stage of work was
committed with its tests passing.

**Main choices** ([all decisions](DECISIONS.md)): a LangGraph4j supervisor over an explicit stage graph;
state snapshots with per-stage fingerprints for re-planning; approvals bound to a hash of the evidence, which
also carry the grants for protected files; deterministic checks wherever a fact is available; a mock model
so that anyone can run everything without a key.

## Artifacts

| Artifact | Where |
|---|---|
| Orchestrator (engine, agents, app) | `orchestrator-core/`, `orchestrator-agents/`, `orchestrator-app/` |
| Finished product (v2): code, Flyway schema, OpenAPI contract, tests | [`url-shortener/`](../url-shortener/) |
| Greenfield output (v1), the starting point for changes | [`scenarios/greenfield/workspace/`](../scenarios/greenfield/workspace/) |
| Policy and demo approvals | [`policy/`](../policy/) |
| Evidence per run: audit log, metrics, summary, release report | [`scenarios/`](../scenarios/) |
| Architecture, scenarios, testing and limitations, decisions | [`docs/`](.) |
| CI workflow (`./mvnw verify`, Temurin 21) | `.github/workflows/ci.yml` |

## Validation

- 152 automated tests, offline and without a key, including one per governance requirement.
- Greenfield, brownfield and ambiguous (with re-plan) completed end to end with real Maven builds
  (10, 14 and 11 product tests; line coverage at least 0.95).
- Four fault drills behaved as intended: fallback after an outage, rollback after three failed attempts, a
  secret blocked before reaching disk, and recovery from a one-off test crash.

## Risks and trade-offs

| Risk | Mitigation now | Remaining exposure |
|---|---|---|
| A model writes harmful or unwanted code | Policy before every write, protected paths, human design and release approval | Rules are line-based; a reviewer can approve badly |
| Generated code runs during tests | Child process without credential variables | No sandbox |
| Provider failure | Retry, circuit breaker, fallback that is flagged to the approver | Fallback output is canned and must be rejected by a person |
| Stale work after a change | Fingerprints, declared dependencies, approvals tied to content | A new undeclared read between stages would reintroduce it |
| A green release that is still wrong | Tests, coverage and policy gates, human UAT | Acceptance criteria are not traced to tests |
| Tampering with history | Hash-chained audit log | Removal of the newest events is not detected |

Trade-offs accepted for a prototype: parallelism per wave rather than per stage; running work finishes
before a halt takes effect; H2 and local files instead of shared infrastructure.

## Assumptions

- A single trusted operator on one machine; approver identity is not verified.
- Requirements are short text; ambiguity that matters is answered by a person, and everything else is
  recorded as an assumption with a default.
- "Release readiness" ends the pipeline; deployment is out of scope.
- The product runs as one instance, so an in-process cache and rate limit are acceptable.

## Limitations

- **The real model and Langfuse have never been run.** All demonstrated results come from fixed mock
  answers, so they show orchestration and control, not the quality of generated engineering.
- **Release gates can pass defective code.** v1 carries a planted defect (a taken alias returns 500) that
  its tests and release gate do not catch; the shipped v2 has it fixed.
- The coding agent writes all files in one step; planned tasks are validated but not executed separately.
- No authentication, no sandbox, no latency measurement; the CI workflow and Mac/Linux are untested.

Full list and next steps: [Testing and limitations](TESTING_AND_LIMITATIONS.md).
