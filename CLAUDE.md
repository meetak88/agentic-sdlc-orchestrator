# CLAUDE.md — Agentic SDLC Orchestrator (Java) for a URL Shortener

## Goal
Interview take-home (Java AI role). Build a working prototype of an **agentic SDLC orchestration system** in Java that takes a written requirement through to reviewable, releasable work (requirements -> design -> plan -> code -> tests -> docs -> release readiness), with governance. The product the agents build/change is a **URL shortener** (Java, Spring Boot).
The full brief is in `docs/assessment.pdf` (kept locally only: gitignored, never commit it). The reference design (Python, by a colleague, used with permission) is in `D:\dev\reference\software-development-agent`. Port the reference design's logic to Java (engine, graph, approvals, audit chain, re-plan, LLM resilience). Reuse policy/policy.json, openapi.yaml and scenario requirement texts as-is. Write all docs in fresh wording.

## Hard constraints
- Java 21, Spring Boot 4, Spring AI 2.x, LangGraph4j, Resilience4j, H2 + Spring Data JPA, Spring Boot simple cache (ConcurrentMapCacheManager, no extra library), Micrometer/Actuator, JUnit 5.
- Maven multi-module with Maven wrapper (`mvnw.cmd` / `./mvnw`). Developer machine is **Windows**.
- **No Docker, no Testcontainers, no Redis, no Postgres.**
- Default Spring profile `mock`: deterministic mock `ChatModel`, runs with **no API key and no network**. Profile `real`: `spring-ai-starter-model-anthropic` using env var `ANTHROPIC_API_KEY`, plus Langfuse tracing via OpenTelemetry (env vars `LANGFUSE_PUBLIC_KEY`, `LANGFUSE_SECRET_KEY`, `LANGFUSE_HOST`), only active under `real`.
- Never write secrets to any file. `.env` is gitignored. Add `.gitattributes` with `* text=auto eol=lf`.
- The whole demo must run with: `mvnw.cmd -pl orchestrator-app spring-boot:run` (or a `demo` command) on the mock profile.

## Coding style (mandatory)
- Always use braces on every `if`, even single-statement ones.
- No `Map.merge`, no `::` method references (use lambdas or plain loops), prefer `containsKey`/`put` over `getOrDefault`.
- Small classes, constructor injection, records for DTOs/contracts, no Lombok.

## Modules
```
orchestrator-core/   graph model, engine, state, gates, policy, approvals, audit, metrics, re-plan
orchestrator-agents/ agents (Spring AI ChatClient + structured output into records), mock ChatModel
orchestrator-app/    Spring Boot app: REST API + CLI demo runner, H2 persistence, profiles
url-shortener/       target product (generated in greenfield, changed in brownfield)
scenarios/           input requirements + saved run outputs (audit log, metrics, summary) per scenario
docs/                ARCHITECTURE.md, SCENARIOS.md, TESTING_AND_LIMITATIONS.md, DECISIONS.md
```

## My design (from my hand-drawn sketch) — keep these names
Hub-and-spoke: a central **Orchestrator (supervisor)** node routes work to agents over shared state; the SDLC lifecycle is Req -> Design -> Dev -> Test -> UAT -> Release with feedback loops.
| Sketch box | Implementation |
|---|---|
| Orchestrator | LangGraph4j supervisor node + conditional edges; owns routing, gates, policy, audit, metrics |
| Requirement & Design Agent | `RequirementsAgent` + `DesignAgent` (two stages, one agent family) |
| Code Analyzer | `CodebaseAnalysisAgent` (brownfield only) |
| Task Planner | `PlannerAgent` |
| Coding Agent | `ImplementationAgent` (Java code generation) |
| Test | `TestAgent` (Dev <-> Test loop, max 3) |
| CI/CD | `ReleaseReadinessAgent` (mvn verify, coverage, policy, release notes) + `.github/workflows/ci.yml` running `./mvnw verify`. No real deployment. |
| UAT | HUMAN approval gate `release_approval` (not an agent) |
Additions beyond the sketch: `DocsAgent` and security/policy review in parallel with Test; human `design_approval` gate; governance layer.

## Agent graph (LangGraph4j, supervisor + conditional edges — NOT a linear chain)
Stages: intake -> requirements -> [clarify: HUMAN gate, only if high-impact ambiguity]
codebase_analysis (brownfield only) runs in PARALLEL with requirements; both JOIN at design.
design -> plan -> [design_approval: HUMAN gate] -> implement
implement -> PARALLEL { unit+integration tests, security/policy review, docs } -> JOIN -> release_readiness -> [release_approval: HUMAN gate (UAT)]
Test failure -> back to implement, max 3 attempts -> rollback to last snapshot -> safe stop.

## Governance requirements (each needs a JUnit test proving it)
1. A declared stage dependency graph; every stage has its entry and exit checks.
2. Parallel paths with synchronization (join).
3. Shared `WorkflowContext` persisted after every stage; `DecisionRecord` lineage (decision, reason, basedOn).
4. Human approval checkpoints: workflow pauses in `AWAITING_APPROVAL`; REST `POST /workflows/{id}/approvals/{checkpoint}` approve/deny; resume reuses completed work.
5. Bounded retries (Resilience4j), fallback (real LLM -> mock), rollback to snapshot, safe-stop/kill switch (`POST /workflows/{id}/halt`).
6. Policy engine (JSON rules) checked BEFORE any file write: no secrets, no writes outside workspace, protected paths need approval, no new dependency without approval.
7. Audit log: append-only table, each entry hash-chained (SHA-256 of previous); verify endpoint.
8. Metrics (Micrometer): success rate, retries, rollbacks, MTTR, stage + end-to-end latency; JSON report per run.
9. Re-planning: each stage output is fingerprinted; if an upstream output changes, invalidate and re-run only dependants.

## URL shortener (target product)
Spring Boot REST: POST /api/v1/links (random 7-char base62 or custom alias), GET /{code} -> 302 + click record, GET /api/v1/links/{code}/stats, DELETE, /actuator/health. H2, Spring Boot simple cache via @EnableCaching + @Cacheable (no Caffeine/Redis; evict on delete and expiry, and re-check expiry after a cache hit), per-IP rate limit, URL validation (http/https only), hashed IPs only. Unit + MockMvc integration tests. OpenAPI via springdoc.

## Scenarios (each run saves audit log, metrics JSON, engineering summary under scenarios/<name>/)
- greenfield: build the shortener v1.
- brownfield: add link expiry + fix a planted custom-alias collision bug (shows impact analysis on existing code).
- ambiguous: "Make links more secure" -> agent lists questions/assumptions, pauses at clarify gate.

## Working rules
- Build phase by phase. After each phase run `mvnw.cmd test`; do not continue until green; then commit.
- Keep `docs/DECISIONS.md` updated: decision, alternatives, why.
- Never stub a governance feature silently; if something is simplified, record it in TESTING_AND_LIMITATIONS.md.
