# Architecture

One supervisor routes work to agents over shared state. Agents produce data; the orchestrator decides
what happens with it: whether a gate passes, whether a file may be written, whether a human must decide.

## Components

```mermaid
flowchart TB
    operator(["Operator and approver"])

    subgraph app["orchestrator-app"]
        entry["demo command and REST API"]
        service["WorkflowService and RunExecutor"]
        reporter["RunReporter"]
        stores["JPA stores"]
    end

    subgraph agents["orchestrator-agents"]
        graphdef["SdlcGraph: stages, gates, approvals"]
        roles["Agents"]
        model["ChatClient: mock, or Anthropic with retry, breaker, fallback"]
        build["MavenBuildRunner"]
    end

    subgraph core["orchestrator-core"]
        engine["WorkflowEngine: LangGraph4j supervisor"]
        approvals["ApprovalGateway"]
        writer["PolicyEngine and GuardedWriter"]
        evidence["AuditLog and RunMetrics"]
    end

    db[("H2")]
    workspace[/"run workspace"/]
    saved[/"scenarios folder"/]
    product[/"v1 product: scenarios/greenfield/workspace"/]

    operator --> entry --> service
    service --> engine
    service --> graphdef
    graphdef --> roles
    engine --> roles
    roles --> model
    roles --> build
    roles --> writer
    engine --> approvals
    engine --> evidence
    writer --> workspace
    build --> workspace
    product -. "copied for brownfield and ambiguous" .-> workspace
    approvals --> stores
    evidence --> stores
    stores --> db
    service --> reporter --> saved
```

| Module | Responsibility | Depends on |
|---|---|---|
| `orchestrator-core` | Everything that governs a run. Knows nothing about LLMs or the SDLC. | LangGraph4j, Resilience4j, Micrometer |
| `orchestrator-agents` | The SDLC itself: agents, graph, model access | core, Spring AI |
| `orchestrator-app` | Entry points, persistence, profiles, saved reports | agents |

| Sketch box | Implementation |
|---|---|
| Orchestrator | `WorkflowEngine` supervisor node and conditional edges |
| Requirement & Design Agent | `RequirementsAgent`, `DesignAgent` |
| Code Analyzer | `CodebaseAnalysisAgent` |
| Task Planner | `PlannerAgent` |
| Coding Agent | `ImplementationAgent` |
| Test | `TestAgent`, with the loop back to implement |
| CI/CD | `ReleaseReadinessAgent` and `.github/workflows/ci.yml`; nothing is deployed |
| UAT | the human approval `release_approval` |
| Added | `DocsAgent`, `SecurityReview`, the `design_approval` and `clarify` gates |

## How control moves

The LangGraph4j graph is hub-and-spoke. After every step the supervisor checks the kill switch, works out
which stages have all their dependencies done, and routes.

```mermaid
flowchart LR
    start((start)) --> sup{"supervisor"}
    sup -->|"one stage ready"| stage["stage node"]
    sup -->|"several ready"| fork["fork_join: run together, wait for all"]
    sup -->|"nothing ready, stopped or halted"| finish["finish: roll back if requested"]
    stage --> sup
    fork --> sup
    finish --> stop((exit))
```

## SDLC graph

Solid arrows are dependencies. A stage starts only when everything pointing into it is done or skipped.
Hexagons are human decisions.

```mermaid
flowchart TB
    intake --> requirements
    intake --> analysis["codebase_analysis (only if code exists)"]
    requirements --> clarify{{"clarify: HUMAN, only for high-impact ambiguity"}}
    requirements --> design
    clarify --> design
    analysis --> design
    design --> plan
    plan --> da{{"design_approval: HUMAN"}}
    da --> implement
    design --> implement
    implement --> tests
    implement --> review["security_review"]
    implement --> docs
    tests --> release["release_readiness"]
    review --> release
    docs --> release
    release --> ra{{"release_approval: HUMAN (UAT)"}}
    ra --> done(["completed"])

    tests -. "tests fail: back to implement, at most 3 runs in total" .-> implement
    tests -. "still failing" .-> rollback["roll back to baseline, safe stop"]
```

- **Fork and join:** `requirements` with `codebase_analysis`; then `tests`, `security_review` and `docs`.
- **Approval placement:** each approval belongs to the stage before it. The stage's output is kept, the run
  pauses, and the decision is bound to a hash of what the approver saw.

### Gates

| Stage | Gate (exit unless stated) |
|---|---|
| requirements | every functional requirement has acceptance criteria |
| design | entry: requirements exist. Exit: every functional requirement maps to a component |
| plan | the task graph has no cycle, and every protected file and new dependency is declared |
| implement | every planned code file was written |
| tests | tests ran and passed |
| security_review | no blocking policy finding in the whole workspace |
| docs | the OpenAPI file covers every route |
| release_readiness | build, tests, line coverage of at least 0.70, policy, docs and change size are all green |

## Stage lifecycle

```mermaid
flowchart TB
    ready(["dependencies done"]) --> cond{"condition met?"}
    cond -->|no| skipped["SKIPPED"]
    cond -->|yes| same{"succeeded before with the same fingerprint?"}
    same -->|yes| reused["reuse the output: SUCCEEDED"]
    same -->|no| entry{"entry gates pass?"}
    entry -->|no| blocked["BLOCKED, safe stop"]
    entry -->|yes| run["run the agent: bounded retries, then exit gates"]
    run -->|"error or gate failure"| failed["FAILED: loop back, or roll back and safe stop"]
    run -->|"policy violation"| failed
    run -->|ok| need{"approval needed?"}
    need -->|no| ok["SUCCEEDED"]
    need -->|yes| decision{"decision for this evidence?"}
    decision -->|none| waiting["AWAITING_APPROVAL: run pauses"]
    decision -->|denied| failed
    decision -->|approved| ok
```

The state is saved after every step. `resume` starts again from the top; unchanged stages are reused, and a
stage that was waiting keeps the output the approver was shown.

**Fingerprint:** a hash of the stage version, the output hashes of its dependencies, the run inputs it
uses and any feedback from a failed later stage. A changed upstream output therefore invalidates only
what depends on it.

## Safety boundaries

| Boundary | Mechanism |
|---|---|
| What can be written | Agents return edit sets. `GuardedWriter` checks paths, content, dependencies and size before writing; one violation rejects the whole set |
| Protected files and new dependencies | Need a grant, which comes only from approving a plan that declares them |
| Going back | A snapshot is taken before the first write; every re-run of `implement` starts from it |
| Stopping | `POST /workflows/{id}/halt`; stages already running finish, none start |
| Evidence | Append-only, SHA-256 chained audit log; `GET /workflows/{id}/audit/verify` |
| Generated code at test time | Built in a child process with credential-like environment variables removed (not a sandbox) |

## State and observability

H2 holds the run, one state snapshot per run, approvals, audit events and the change journal. Run
workspaces and artifacts are files under `runs/`. Micrometer meters (`sdlc.*`) are exposed through
Actuator, and each invocation writes a metrics report. Under the `real` profile, spans tagged with
workflow, stage and agent go to Langfuse.

## Key decisions

| Decision | In short | Detail |
|---|---|---|
| Two layers: our stage graph, run by a LangGraph4j supervisor | Runtime insertion, skips and loops stay in one place; parallelism is per wave | [D6](DECISIONS.md#d6--two-layer-engine-explicit-stage-graph-executed-by-a-langgraph4j-supervisor-phase-1) |
| Own snapshot instead of a graph checkpointer | Selective re-planning needs per-stage fingerprints | [D7](DECISIONS.md#d7--engine-persistence-is-our-own-snapshot-not-a-langgraph4j-checkpointer-phase-1) |
| Grants travel with an approval | No blanket permission for `pom.xml` or dependencies | [D10](DECISIONS.md#d10--protected-path-and-dependency-grants-travel-with-the-approval-checkpoint-phase-1) |
| `implement` always starts from the baseline | Re-runs are repeatable | [D11](DECISIONS.md#d11--implement-always-starts-from-the-baseline-snapshot-phase-1) |
| The plan is checked, never silently completed | The human approves exactly what was proposed | [D14](DECISIONS.md#d14--planner-declarations-are-checked-not-completed-phase-1) |
| Gates rest on facts | Tests, review and the release checklist do not ask a model | [D17](DECISIONS.md#d17--deterministic-stages-stay-deterministic-phase-2) |
| Visible fallback | Canned output can never pass as the real model's | [D19](DECISIONS.md#d19--resilience-around-the-real-model-retry-circuit-breaker-visible-fallback-phase-2), [D27](DECISIONS.md#d27--the-release-approver-is-told-about-mock-fallbacks-first-phase-3) |
| Local, unauthenticated operator API | Acceptable only because it listens on 127.0.0.1 | [D22](DECISIONS.md#d22--operator-api-background-execution-local-only-phase-3) |
| Honest dependencies and evidence for re-planning | No stale result or stale approval | [D29](DECISIONS.md#d29--re-planning-needs-honest-dependencies-and-honest-evidence-phase-4) |

The engine can also insert optional stages at run time and run a stage-level fallback agent. Both are
tested in `orchestrator-core`, but the SDLC graph above does not use them.
