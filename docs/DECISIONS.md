# Decisions

Each entry: the decision, the alternatives considered, and why.

## D1 — Dependency versions (Phase 0, 2026-12-06)

| Library | Version | Alternatives | Why |
|---|---|---|---|
| Spring Boot | 4.2.0 | 4.1.x | Spring AI 2.1.0 is built against Boot 4.2.0; matching avoids autoconfig drift. |
| Spring AI | 2.1.0 | 2.0.x | Latest GA in the 2.x line required by the brief. |
| LangGraph4j | 1.9.12 | 2.0.0-beta2 | Latest stable. A beta core library is an avoidable risk for a governance engine. |
| Resilience4j | 2.4.0 (`resilience4j-spring-boot4`) | `-spring-boot3` starter | The Boot 3 starter is not built for Boot 4. The 2.4.0 BOM does not list the Boot 4 module, so its version is pinned in the parent POM. |
| springdoc-openapi | 3.2.1 | 2.x | 3.x is the line that supports Spring Boot 4. |
| Maven (via wrapper) | 3.9.16 | 4.0.0-rc | Latest stable Maven; 4.x is still a release candidate. |

## D2 — Build layout (Phase 0)

- **Decision:** the root POM inherits from `spring-boot-starter-parent` and imports the Spring AI, LangGraph4j and Resilience4j BOMs. Internal module versions are managed in one place.
- **Alternatives:** a standalone parent that imports `spring-boot-dependencies` as a BOM.
- **Why:** the starter parent also gives tested plugin defaults (compiler release, surefire, boot repackage). The library modules (`orchestrator-core`, `orchestrator-agents`) do not apply the Boot plugin, so they stay plain jars.

## D3 — Maven wrapper type (Phase 0)

- **Decision:** the `only-script` wrapper (no `maven-wrapper.jar` in git), with the Maven distribution pinned by `distributionSha256Sum`.
- **Alternatives:** the classic wrapper that commits a jar.
- **Why:** no binary in the repo, and the download is integrity-checked. The machine has no global Maven, so the wrapper is the only entry point.

## D4 — Line endings (Phase 0)

- **Decision:** `.gitattributes` sets `* text=auto eol=lf`, with an override that keeps `*.cmd` / `*.bat` as CRLF.
- **Why:** with LF endings, `cmd.exe` can mis-parse labels and `goto` in batch files, and that would break `mvnw.cmd` on the Windows dev machine.

## D5 — Deferred dependencies (Phase 0)

- The Anthropic model starter and the Langfuse/OpenTelemetry exporter are **not** added yet. They are added with the `mock`/`real` profile wiring. If they were on the classpath without that wiring, the default (no API key) startup would fail.

## D6 — Two-layer engine: explicit stage graph executed by a LangGraph4j supervisor (Phase 1)

- **Decision:** `StageGraph` (plain Java, ported from the reference `graph.py`) is the source of truth for stages, dependencies, gates and runtime insertions. `WorkflowEngine` runs it as a LangGraph4j hub-and-spoke graph: a `supervisor` node works out which stages are ready and routes over conditional edges to one stage node, or to `fork_join` when several are ready together, or to `finish`. Every stage node (and `fork_join`) routes back to the supervisor.
- **Alternatives:** (a) hard-code the SDLC as static LangGraph4j edges with native parallel branches; (b) keep the reference's thread-pool scheduler and not use LangGraph4j for control flow.
- **Why:** (a) cannot express runtime stage insertion, conditional skips that still let dependants run, or the Dev↔Test loop without duplicating the graph in two places. (b) would ignore the brief's LangGraph4j requirement and the sketch's hub-and-spoke shape. With this split, the governance logic stays testable without LangGraph4j, and LangGraph4j owns the routing loop.
- **Trade-off:** parallelism is per *wave*: the stages ready at the same moment start together, and the supervisor waits for all of them before scheduling again. A long branch therefore delays a short sibling's dependants. For this SDLC graph the waves are the natural join points (design, release_readiness), so nothing is lost.

## D7 — Engine persistence is our own snapshot, not a LangGraph4j checkpointer (Phase 1)

- **Decision:** after every stage the engine saves a `WorkflowSnapshot` (stage records, outputs, decisions, answers, feedback, inserted stages, run counts) through a `WorkflowStateStore`. Resume starts a fresh LangGraph4j invocation, and the stages whose fingerprints are unchanged are reused.
- **Alternatives:** LangGraph4j `MemorySaver` / checkpoint + `interruptBefore` for approvals.
- **Why:** re-planning needs per-stage fingerprints and selective invalidation. A graph checkpoint resumes from one position and cannot say "re-run design and plan but keep codebase analysis". The H2/JPA store plugs in behind the same interface in the app module.

## D8 — Deviations from the reference engine (Phase 1)

| Change | Why |
|---|---|
| Retries use Resilience4j `Retry` (exponential backoff, predicate: transient errors, plus exit-gate failures when the stage opts in) | Required stack; same semantics as the hand-written loop. |
| Exit gates also run on fallback output | A fallback must not bypass the post-conditions. |
| A stage paused at a checkpoint keeps its output; on resume, with an unchanged fingerprint, it is reused and not regenerated | With a real LLM a re-run would produce different evidence and void the approval the human just gave. |
| Dev↔Test feedback loop (`feedbackTo("implement", 3)`): a failing test stage resets implement and its dependants, with the failure passed in as feedback. When the loop is exhausted the engine rolls back to the baseline and safe-stops | The design sketch and the brief require it; the reference just failed the run. |
| Rollback is requested by the engine after a stage's outcome is known, not inside the stage | So that a failure that leads into another feedback loop does not roll back too early. |
| Kill switch is an in-process `KillSwitch` (REST `POST /workflows/{id}/halt`) and not a `STOP` file; Ctrl-C handling dropped | The REST API is the control surface. |
| Audit events store `data` as canonical JSON text | The hash then survives a round trip through H2 byte for byte. |
| Dependency policy compares POM dependencies before and after; new ones need approval unless allow-listed or granted | The Python version scanned `requirements.txt`; in Java "new" has to be measured against the existing POM. |

## D9 — Java rules added to `policy/policy.json` (Phase 1) — RESOLVED

- **Background:** the reference policy was copied unchanged, but its language-specific rules target Python (`*.py` includes, `shortener/storage.py` as a protected path, `tests/*` exclusion), so against the Java product only the language-neutral rules fired.
- **Decision (owner, 2026-12-06):** keep the Python rules for reference and add Java equivalents, all with severity `block` and `include: ["*.java"]`:

| Rule | Blocks |
|---|---|
| `JSEC-001` | OS command execution: `Runtime.getRuntime().exec(` and any `ProcessBuilder` |
| `JSEC-002` | `System.exit(` / `Runtime.getRuntime().halt(` |
| `JSEC-003` | Disabled TLS checks: `trustAll*`, `InsecureTrustManagerFactory`, `NoopHostnameVerifier`, `ALLOW_ALL_HOSTNAME_VERIFIER`, a `HostnameVerifier` lambda that returns `true` |
| `JSEC-004` | Hard-coded passwords/tokens: an identifier containing password/passwd/pwd/secret/token/api key/credential assigned a string literal of 6+ characters (`${...}` placeholders allowed). Excludes `src/test/**` |
| `JSEC-005` | SQL built by concatenation: a literal containing `SELECT…FROM` / `INSERT INTO` / `UPDATE … SET` / `DELETE FROM` / `WHERE` joined with `+` |
| `JSEC-006` | CORS open to every origin: `@CrossOrigin("*")`, `@CrossOrigin(origins = … "*" …)`, bare `@CrossOrigin` (Spring's default allows all origins), `allowedOrigins("*")` / `allowedOriginPatterns("*")` |

- **Protected paths (need approval):** `pom.xml`, `application.yml`, `db/migration/*`, `SecurityConfig.java`, each listed at the root and as `*/…`. The glob follows fnmatch, so `*` also crosses `/`; the pair covers any depth, and lookalikes such as `MySecurityConfig.java` or `application-test.yml` are not matched.
- **Secrets exclusion:** `src/test/**` (and `*/src/test/**` for module directories) on `JSEC-004` and also on the reference `SEC-001`, which is language-neutral and would otherwise block test fixtures.
- **Interpretation:** the request's `@CrossOrigin("")` and `/application.yml` were read as `@CrossOrigin("*")` and "application.yml at any depth" (markdown swallowed the asterisks).
- **Consequence:** `pom.xml` is now protected in its own right, so adding a dependency needs two grants: the path grant (`CHG-003`) and the dependency grant (`SUP-001`). The plan approved at `design_approval` has to list both. Greenfield creation of `pom.xml` also goes through this approval.
- **Alternatives:** replace the Python rules (rejected: the owner wants them kept for comparison); use a real static analyser such as Semgrep or SpotBugs (out of scope for the prototype, and recorded as the production path).
- **Tests:** `JavaPolicyRulesTest` has positive and negative cases for each rule, the `src/test/**` exclusion, and every protected path and its lookalikes.

## D10 — Protected-path and dependency grants travel with the approval checkpoint (Phase 1)

- **Decision:** an `ApprovalRequest` can carry `grantPaths` and `grantDependencies`. They are part of the evidence hash, are listed in the approval request the human sees, and are applied to the `GuardedWriter` only when the checkpoint is approved. When an approved stage is reused on resume, its grants are re-applied, but only if the stored decision still matches the evidence. `policy/approvals.demo.json` pre-approves `design_approval` and `release_approval` for `--auto-approve` demo runs. The plan's `design_approval` request lists `pom.xml`, any other protected paths (e.g. a brownfield `db/migration/*` script) and the new dependencies, so auto-approved greenfield and brownfield runs can write them. `clarify` is deliberately not pre-approved.
- **Alternatives:** put blanket path/dependency grants (`pom.xml`, a fixed dependency list per scenario) in the demo file.
- **Why:** a blanket grant would let any later edit to `pom.xml` through, whatever plan was approved, and the dependency list would have to be guessed before the agents exist. Binding grants to the checkpoint keeps "a human approves *this* plan" true, even in unattended runs: the standing approval is still recorded against that run's evidence, with a named approver.
- **Tests:** `DemoApprovalsTest` covers greenfield (pom created), brownfield (pom changed + migration added), no demo file (waits for a human), approval without grants (policy block), and grants re-applied on resume.

## D11 — `implement` always starts from the baseline snapshot (Phase 1)

- **Decision:** before every attempt of the code-writing stage (first run, retry, Dev↔Test loop, fallback) the workspace is restored to the baseline and the change log cleared. Rollback uses the same `GuardedWriter.resetToBaseline()`.
- **Alternatives:** ask the coding agent to emit edits relative to whatever the last attempt left behind.
- **Why:** a re-run that creates a file again failed with an edit conflict, and earlier attempts counted again against the change-size limits. Both are covered by tests that fail without the reset. Starting from a known state also keeps each attempt reviewable on its own.

## D12 — Change-size limits raised to 3000 lines / 60 files (Phase 1)

- **Decision (owner, 2026-12-06):** `max_changed_lines_per_run` 900 → 3000 and `max_files_per_run` 25 → 60.
- **Alternatives:** keep the reference limits and split greenfield into several runs.
- **Why:** the limits were sized for the Python product; a Spring Boot service with tests is larger. The limits still block runaway changes.

## D13 — Flyway for the product's schema (Phase 1)

- **Decision (owner, 2026-12-06):** the URL shortener manages its schema with Flyway (`spring-boot-starter-flyway`).
- **Alternatives:** Hibernate `ddl-auto`.
- **Why:** a schema change (brownfield expiry) becomes a reviewable migration file on a protected path. Cost: one more dependency.

## D14 — Planner declarations are checked, not completed (Phase 1)

- **Decision:** `PlannerAgent` declares `protectedPaths` and `newDependencies`; they become the grants of `design_approval`. The exit gate `PlanCompletenessGate` rejects a plan that omits a protected file it touches, declares a path no task touches, or declares dependencies without touching a `pom.xml`.
- **Alternatives:** let the orchestrator silently add the missing protected paths.
- **Why:** the human approves what the plan says. Adding grants behind the planner's back would widen the approval without anyone proposing it. Dependencies cannot be derived from file names, so an omitted one is still blocked at write time.
- **Brownfield:** the mock plan changes no `pom.xml` and adds no dependency, because expiry and the alias fix need none. It declares the migration and `application.yml`.

## D15 — Workflow state, approvals, audit and change journal in H2 via JPA (Phase 2)

- **Decision:** the app implements the four core store interfaces with Spring Data JPA. The snapshot is one JSON document per run; audit rows, approvals and change entries are relational. The default database is a file under `runs/db/`. The audit repository exposes only insert and read methods.
- **Alternatives:** map every field of the context to tables; keep the change log as files in the run directory.
- **Why:** the core stays free of persistence code, and the snapshot is only ever read whole. The change journal also keeps the previous text of each write, which is what makes a per-stage undo possible after a restart.
- **Tests:** requirements 4 and 7 moved from the in-memory versions to `H2GovernanceTest`; `RestartTest` carries one run across four application contexts on a file database.

## D16 — "Reset before re-run" undoes only the stage's own writes (Phase 2)

- **Decision:** before a re-run, `implement` restores the baseline (D11). Any other writing stage (docs, tests) has only its own earlier writes undone, newest first, from the change journal.
- **Alternatives:** restore the baseline for every writing stage.
- **Why:** docs runs after `implement`. A literal baseline reset there would delete the code it documents. Undoing its own writes gives the same clean starting point for that stage.

## D17 — Deterministic stages stay deterministic (Phase 2)

- **Decision:** intake, clarify, tests and the security review call no model. The release checklist is computed from build, coverage, policy and change journal; the model only writes the release notes. The codebase scan is regex-based and the model only judges impact, restricted to files that exist.
- **Alternatives:** let a model summarise test output or declare readiness.
- **Why:** gates must rest on facts a model cannot talk its way around.

## D18 — Mock answers are fixture files, code lives in templates (Phase 2)

- **Decision:** `mock/<agent>/<scenario>.json` holds the reviewed answers. Code edits name template files, marked "MOCK TEMPLATE", so the generated product is readable and diffable as code. The copied `openapi.yaml` of v1 is unmarked. The brownfield starting point is v1 plus one `LinkService` with the planted alias bug.
- **Alternatives:** code escaped inside JSON strings; generate code from Java string builders.
- **Why:** reviewability. The templates are compiled and tested by the scenario tests through the real Maven build.
- **Ambiguous text:** the scenario uses "Make links more secure" from CLAUDE.md, not the reference's "Make the short links safer and faster."

## D19 — Resilience around the real model: retry, circuit breaker, visible fallback (Phase 2)

- **Decision:** `ResilientChatModel` makes up to 3 attempts, each counted by a circuit breaker, then answers from the mock. The Anthropic SDK's own retries are switched off. Every fallback is written to the audit log (`llm_fallback`) and counted in the run metrics.
- **Alternatives:** fail the stage when the provider is down; leave the SDK retries on.
- **Why:** CLAUDE.md asks for the fallback. Stacked retries would multiply attempts, and a silent fallback would pass canned output off as the model's work.

## D20 — Provider and exporter are wired by hand, only under `real` (Phase 2)

- **Decision:** the default profile disables every Spring AI model and all telemetry export. Under `real`, the app builds its `ChatClient` from the auto-configured `AnthropicChatModel`, and adds a Langfuse OTLP exporter only when both keys are present. Keys come from the environment. The model defaults to `claude-opus-5-5` (override with `SDLC_MODEL`); no temperature is sent.
- **Alternatives:** register the resilient wrapper as a second `ChatModel` bean.
- **Why:** a second bean makes injection ambiguous. Span tags (`workflowId`, `stage`, `agent`) are copied to model-call spans by an observation filter.

## D21 — Builds of generated code run in a child process without credentials (Phase 2)

- **Decision:** `TestAgent` and release readiness run the repository's Maven wrapper on the run workspace. Environment variables whose names look like credentials are removed from the child. `mvnw -o` on this repository makes the nested builds of the tests offline too.
- **Alternatives:** compile in-process; a container sandbox (ruled out: no Docker).
- **Why:** generated code runs during its tests and must not read the API keys.

## D22 — Operator API: background execution, local only (Phase 3)

- **Decision:** `POST /workflows` and every action return 202 and the run executes on a small pool; clients poll `GET /workflows/{id}`. An approval decision also resumes the run. The server binds to 127.0.0.1, and every POST requires a JSON content type.
- **Alternatives:** execute inside the request; add Spring Security.
- **Why:** a build takes minutes, and a run can only be halted if the caller is not blocked on it. Authentication is out of scope for the prototype, so the API is kept off the network and the content-type rule stops simple cross-site POSTs from a browser.
- **Shared audit writer:** the engine and a concurrent halt use the same `AuditLog` per run; two writers would reuse a sequence number.

## D23 — A halt is persisted and only `resume` lifts it (Phase 3)

- **Decision:** the halt reason is stored with the run and audited as `halt_requested`. An approval given to a halted run is recorded but does not continue it.
- **Alternatives:** keep the kill switch in memory; let the next approval resume.
- **Why:** an operator's stop must not be undone as a side effect of someone else's approval.

## D24 — Auto-approvals are marked in the data, not inferred from names (Phase 3)

- **Decision:** `ApprovalRecord.autoApproved` is true only for standing decisions from `policy/approvals.demo.json`. It is written to every `approval` audit event, stored with the decision and shown as "AUTO" in the demo output and summary.
- **Alternatives:** recognise the `demo-` approver prefix.
- **Why:** a name is a convention anyone can type into the API.

## D25 — Demo command and saved scenario outputs (Phase 3)

- **Decision:** `demo <scenario> [--auto-approve]` runs in the same application without a web server, prints the outcome and exits non-zero only on failure. After every engine invocation (CLI or REST) the run's `audit.jsonl`, `metrics.json` and `summary.md` are written to `scenarios/<name>/`, replacing the previous run's.
- **Alternatives:** a separate CLI module; export only on demand; one folder per run.
- **Why:** one code path for both entry points. The repository keeps the latest evidence of each scenario; full history stays under `runs/`.
- **Prerequisite:** `mvnw -pl orchestrator-app` resolves the sibling modules from the local repository, so `mvnw.cmd install -DskipTests` is needed once and after changes to core or agents.

## D26 — `url-shortener/` is a verbatim copy of the greenfield workspace (Phase 3)

*Superseded by D33: the module now holds the brownfield output.*

- **Decision:** the generated files, including the standalone POM with `spring-boot-starter-parent`, were copied unchanged from a completed `demo greenfield --auto-approve` run. The module is part of the reactor, so its tests run in `verify`.
- **Alternatives:** adapt the POM to inherit from this repository's parent; write generated output straight into the module.
- **Why:** the repository then holds exactly what passed the gates, and it can be built on its own. Agents never write into the repository itself.
- **Rate limit:** the filter matches the create path the way Spring routes it, so `;x` or percent-encoded variants cannot skip the limit.

## D27 — The release approver is told about mock fallbacks first (Phase 3)

- **Decision:** if any `llm_fallback` event exists for the run, the `release_approval` request starts with "WARNING: MOCK FALLBACK USED" and names the stages. The engineering summary carries the same warning.
- **Alternatives:** block the release; mention it only in metrics.
- **Why:** the human decides, but must not be able to miss that some output is canned.

## D28 — Changes start from `url-shortener/`, and the planted defect lives there (Phase 4)

*Superseded by D33.*

- **Decision:** brownfield and ambiguous copy `url-shortener/` into the run workspace before the run and audit it as `workspace_seeded`. The missing alias check moved from a separate seed file into the greenfield template, so the module itself has the defect.
- **Alternatives:** keep a seeded copy; copy the module and then remove the check.
- **Why:** impact analysis and the fix work on the code that is really in the repository, with no hidden mutation. The price is a known defect in the shipped module until a brownfield result is adopted.

## D29 — Re-planning needs honest dependencies and honest evidence (Phase 4)

- **Decision:** `design` now depends on `requirements`, and `implement` on `design`, because they read those outputs. `intake` and `codebase_analysis` no longer fingerprint the human answers. When `implement` runs again, every earlier result built on it is invalidated, because the reset to the baseline removed their writes. `design_approval` evidence includes the design hash, `release_approval` evidence the workspace hash.
- **Alternatives:** re-run everything after new answers; trust output fingerprints alone.
- **Why:** an undeclared read means a stale result is reused, and an approval must not carry over to content the approver never saw.

## D30 — Scripted decisions are automatic decisions (Phase 4)

- **Decision:** `--approve-clarify` approves the assumed defaults as `demo-product-owner` with `auto_approved: true`. It is a separate flag; `approvals.demo.json` still never covers `clarify`. Every approval request is saved as an artifact, also when a standing approval answers it.
- **Alternatives:** add `clarify` to the standing approvals; require the REST API for the demo.
- **Why:** the ambiguous scenario must stop by default, and a script must never look like a person in the audit log.

## D31 — Fault drills inject only the failure (Phase 4)

- **Decision:** `--fault <name>` swaps the model or the build runner of that run; everything that reacts is production code. The fault is stored with the run, drills always use the mock model, and each drill checks its own expectations from the audit log and disk.
- **Alternatives:** fault switches inside the engine or agents; scripted audit output.
- **Why:** a drill is evidence only if the reaction is real. No test hook sits in the normal code path.

## D32 — What is retried (Phase 4)

- **Decision:** the test stage retries transient failures twice (a build timeout is now transient). Failing tests are not retried; they go back to `implement`. Model calls record every failed attempt and the opening of the circuit as audit events.
- **Alternatives:** re-run failing tests; keep model retries invisible.
- **Why:** re-running a red build hides defects, and an operator needs to see why a fallback happened.

## D33 — Ship the fixed product; keep v1 as the starting point (Phase 6)

- **Decision:** `url-shortener/` holds the brownfield output (v2). The greenfield output (v1), with its planted alias bug, is committed under `scenarios/greenfield/workspace/`, and brownfield and ambiguous runs start from it. `ShippedProductTest` checks both folders against the mock templates.
- **Alternatives:** keep shipping v1 with a known defect; seed from `url-shortener/` and re-plant the bug at run time.
- **Why:** the shipped product should work, and the demo must still find a real bug in code a reviewer can read. Cost: two copies of the product, and the ambiguous run does not build on v2.

## D34 — `autoApprove` is optional and defaults to false (Phase 6)

- **Decision:** a start request without `autoApprove` is accepted, and the run waits for a human.
- **Alternatives:** require the field.
- **Why:** leaving something out must never mean less oversight.

## D35 — The shortener takes a `Clock`; brownfield raises the version (Phase 6)

- **Decision:** the rate limiter, and in v2 link creation, expiry and click times, read an injected `Clock`. Tests set the time themselves and never sleep. The brownfield plan includes `pom.xml` to set version 1.1.0, so it is approved as a protected path; no dependency is added.
- **Alternatives:** widen the test's tolerance or retry it; edit the version in `url-shortener/` by hand.
- **Why:** a test that depends on the wall clock fails at random and sends good code back to the coding agent. The shipped module must stay exactly what a run produced.
