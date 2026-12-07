# Agentic SDLC Orchestrator

A Java prototype that takes a written requirement through requirements, design, plan, code, tests, docs and
release readiness, and stops where a person has to decide. The product it builds and then changes is a URL
shortener ([`url-shortener/`](url-shortener/)).

**Principle:** agents do the work inside fixed limits, and people make the calls that matter. An agent can
only propose file edits. A policy check runs before anything is written, and design and release need a
decision from a named approver.

Stack: Java 21, Spring Boot 4, Spring AI 2, LangGraph4j, Resilience4j, H2, Maven. No Docker, no external
services. By default it uses a mock model, so no API key is needed.

## Quick start

**Prerequisites:** Java 21 (`java -version`, and `JAVA_HOME` pointing at it). Maven is not needed: the
wrapper is included. The first build and first demo need network access to download Maven and the
libraries; after that everything runs offline.

**1. Build once** (repeat after changing `orchestrator-core` or `orchestrator-agents`):

```
Windows:     mvnw.cmd install -DskipTests
Mac/Linux:   ./mvnw install -DskipTests
```

**2. Run a demo.** The command has the same shape every time.

Windows, Command Prompt:

```
mvnw.cmd -pl orchestrator-app spring-boot:run -Dspring-boot.run.arguments="demo greenfield --auto-approve"
```

Windows, PowerShell (quote the whole `-D` argument):

```
.\mvnw.cmd -pl orchestrator-app spring-boot:run '-Dspring-boot.run.arguments="demo greenfield --auto-approve"'
```

Mac/Linux:

```
./mvnw -pl orchestrator-app spring-boot:run -Dspring-boot.run.arguments="demo greenfield --auto-approve"
```

Replace the text inside the quotes with any of these:

| What it shows | Arguments | Expected end |
|---|---|---|
| Build the shortener from nothing | `demo greenfield --auto-approve` | `COMPLETED` |
| Add link expiry and fix a bug in existing code | `demo brownfield --auto-approve` | `COMPLETED` |
| Vague request: stop, ask, finish, then re-plan | `demo ambiguous --auto-approve --replan` | `COMPLETED` |
| Model provider outage | `demo brownfield --auto-approve --fault llm-outage` | `COMPLETED` on the fallback |
| Change that never passes its tests | `demo brownfield --auto-approve --fault bad-patch` | `FAILED`, rolled back |
| Secret in generated code | `demo brownfield --auto-approve --fault secret-leak` | `FAILED`, nothing written |
| One-off test crash | `demo brownfield --auto-approve --fault flaky-tests` | `COMPLETED` after a retry |

A fault drill exits 0 when the orchestrator reacted as intended, even if the run itself is meant to fail.
`demo ambiguous --auto-approve` without `--replan` stops at the `clarify` question, which standing
approvals never answer.

`--auto-approve` loads [`policy/approvals.demo.json`](policy/approvals.demo.json). Every such approval is
marked `auto_approved: true` in the audit log. Leave the flag out and the run pauses for you.

Each run saves its audit log, metrics and summary under [`scenarios/`](scenarios/), replacing the previous
files. The demos have been run on Windows only; the Mac/Linux commands are untested.

**3. Run the tests:** `mvnw.cmd verify` (or `./mvnw verify`).

## REST API flow

Stop any running demo first (they share one database file), then start the server. It listens on
`127.0.0.1:8080` only and has no authentication.

```
mvnw.cmd -pl orchestrator-app spring-boot:run
```

Send the calls one at a time: an approval is only accepted once the run is waiting for it. For a Mac/Linux
shell or Git Bash:

```bash
BASE=http://127.0.0.1:8080/workflows
JSON='Content-Type: application/json'

# start: returns a runId. "autoApprove" is optional (default false: a human decides).
# "requirement" is optional too and defaults to scenarios/<scenario>/requirement.txt
curl -X POST $BASE -H "$JSON" -d '{"scenario":"greenfield"}'
ID=greenfield-xxxxxxxx

# poll until "executing" is false; "pendingApprovals" says what is waiting
curl $BASE/$ID

# approve (or "deny"); the run continues by itself
curl -X POST $BASE/$ID/approvals/design_approval -H "$JSON" -d '{"decision":"approve","approver":"alice"}'
curl -X POST $BASE/$ID/approvals/release_approval -H "$JSON" -d '{"decision":"approve","approver":"alice"}'

# kill switch: no new stage starts, and approvals do not restart a halted run
curl -X POST $BASE/$ID/halt -H "$JSON" -d '{"reason":"stop now"}'

# resume: lifts a halt; "answers" re-plans from new answers to open questions
curl -X POST $BASE/$ID/resume -H "$JSON" -d '{}'

# evidence
curl $BASE/$ID/audit/verify
curl $BASE/$ID/metrics
```

In PowerShell:

```powershell
$base = 'http://127.0.0.1:8080/workflows'
$run = Invoke-RestMethod -Method Post $base -ContentType 'application/json' -Body '{"scenario":"greenfield"}'
$id = $run.runId
Invoke-RestMethod "$base/$id"
Invoke-RestMethod -Method Post "$base/$id/approvals/design_approval" -ContentType 'application/json' -Body '{"decision":"approve","approver":"alice"}'
Invoke-RestMethod -Method Post "$base/$id/halt" -ContentType 'application/json' -Body '{"reason":"stop now"}'
Invoke-RestMethod -Method Post "$base/$id/resume" -ContentType 'application/json' -Body '{}'
```

For the ambiguous scenario the first checkpoint is `clarify`. Approving it accepts the listed defaults;
`resume` with `{"answers":{"code_length":"10 characters"}}` answers instead.

## Assessment requirements, code and proof

The assessment's eight core requirements, summarised in my own words (the brief itself is not part of
this repository). Class names are under `org.sdlcagents`; "core", "agents" and "app" are the
`orchestrator-*` modules.

| # | Requirement | Where in the code | Test that proves it |
|---|---|---|---|
| 1 | Make sense of the request and spot what is unclear | agents `RequirementsAgent`, `AmbiguityLint`, `ClarifyAgent` | `SdlcScenarioTest.ambiguousRequestStopsForAHumanBeforeAnyCodeIsWritten`, `WorkflowApiTest.ambiguousRequirementStopsEvenWithAutoApprove` |
| 2 | Break the work into ordered tasks | agents `PlannerAgent`, `PlanCompletenessGate`; core `TaskDag` | `PlannerAgentTest`, `TaskDagTest` |
| 3 | Work out what a change touches in existing code | agents `CodebaseScanner`, `CodebaseAnalysisAgent`, `ExistingProject` | `SdlcScenarioTest.brownfieldAnalysesTheCodeAddsExpiryAndFixesTheAliasBug` |
| 4 | **Orchestration**: dependency graph, entry/exit gates | core `StageGraph`, `WorkflowEngine`, `StageExecutor`; agents `SdlcGraph` | `GovernanceRequirementsTest.requirement1_…`, `GatesTest` |
| 4 | Parallel paths with a join | core `WorkflowEngine` (`fork_join`) | `requirement2_…`, `ParallelJoinTest` |
| 4 | Shared context, decision lineage | core `WorkflowContext`, `DecisionRecord`; app JPA stores | `requirement3_…`, `PersistenceAndLineageTest`, `RestartTest` |
| 4 | Human approval checkpoints | core `ApprovalGateway`; app `WorkflowController` | `H2GovernanceTest.requirement4_…`, `ApprovalCheckpointTest`, `WorkflowApiTest` |
| 4 | Retries, fallback, rollback, safe stop | core `StageRetryFactory`, `FeedbackLoop`, `RollbackCoordinator`, `KillSwitch`; agents `ResilientChatModel` | `requirement5_…`, `ResilientChatModelTest`, `FaultDrillTest` |
| 4 | Policy guardrails | core `PolicyEngine`, `GuardedWriter`; [`policy/policy.json`](policy/policy.json) | `requirement6_…`, `GuardedWriterTest`, `JavaPolicyRulesTest` |
| 4 | Audit and traceability | core `AuditLog`, `AuditVerifier` | `H2GovernanceTest.requirement7_…`, `AuditChainTest` |
| 4 | Reliability metrics | core `RunMetrics` (success rate, retries, rollbacks, MTTR, latency) | `requirement8_…`, `RunMetricsTest` |
| 4 | Re-planning on upstream change | core `StageExecutor` (fingerprints) | `requirement9_…`, `ReplanTest`, `ReplanScenarioTest` |
| 5 | Deliver code, contract, tests and docs | agents `ImplementationAgent`, `DocsAgent`; result in `url-shortener/` | `SdlcScenarioTest.greenfieldBuildsTheShortenerEndToEnd`, `LinkApiTest`, `LinkServiceTest` |
| 6 | Check results and contain risk | agents `TestAgent`, `SecurityReview`, `ReleaseReadinessAgent` | `SdlcScenarioTest.aProposedEditThatBreaksPolicyNeverReachesTheDisk`, `…failingTestsLoopBackThreeTimesThenRollBack` |
| 7 | Agents act, people supervise | core `GuardedWriter`, `ApprovalGateway`, `KillSwitch` | `DemoApprovalsTest`, `ApprovalCheckpointTest.approvalIsVoidWhenTheEvidenceChanges`, `WorkflowApiTest.anApprovalDoesNotRestartAHaltedRun` |
| 8 | Report the outcome | [`docs/ENGINEERING_SUMMARY.md`](docs/ENGINEERING_SUMMARY.md); per run: app `EngineeringSummary` | `WorkflowApiTest.pausesAtEachCheckpointAndIsResumedThroughTheApi` (saved `summary.md`) |

What each of these does *not* cover is listed in
[Testing and limitations](docs/TESTING_AND_LIMITATIONS.md#limitations).

## Mock and real profiles

**`mock` (default).** The model is `MockChatModel`: it returns reviewed, fixed answers from
`orchestrator-agents/src/main/resources/mock/`. No key, no network, same result every time. The code it
"writes" comes from template files, whose code, build, configuration and migration files carry a **MOCK TEMPLATE**
comment (the OpenAPI files do not), so it is not mistaken for model output. Everything around the model is real: the
graph, gates, policy, approvals, audit, Maven builds and tests. The mock says nothing about how good a
real model's plans or code would be.

**`real`.** Anthropic through Spring AI, behind retries, a circuit breaker and a fallback to the mock, with
traces sent to Langfuse. **This profile has never been run against the live services.** Keys come from
environment variables only; never put them in a file.

| Variable | Needed | Meaning |
|---|---|---|
| `ANTHROPIC_API_KEY` | yes | model access |
| `SDLC_MODEL` | no | model id, default `claude-opus-5-5` |
| `LANGFUSE_PUBLIC_KEY`, `LANGFUSE_SECRET_KEY` | for tracing | traces are exported only when both are set |
| `LANGFUSE_HOST` | no | default `https://cloud.langfuse.com` |

Set them in your shell, for example `$env:ANTHROPIC_API_KEY = Read-Host` (PowerShell) or
`read -s ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY` (bash), which keeps the value out of your shell
history. Then add the profile:

```
mvnw.cmd -pl orchestrator-app spring-boot:run -Dspring-boot.run.profiles=real -Dspring-boot.run.arguments="demo brownfield"
```

Leave out `--auto-approve` with a real model: generated code is built and run on your machine, so look at
the plan before approving it. If the provider fails, the release approval request starts with
**WARNING: MOCK FALLBACK USED**. Fault drills always use the mock.

## Repository layout

| Path | Content |
|---|---|
| `orchestrator-core/` | graph, engine, gates, policy, approvals, audit, metrics, re-planning |
| `orchestrator-agents/` | the agents, the SDLC graph, mock model, model resilience, fault drills |
| `orchestrator-app/` | REST API, demo command, H2 persistence, profiles |
| `url-shortener/` | the finished product (v2): the brownfield output, unchanged |
| `scenarios/` | requirement texts and saved run evidence |
| `scenarios/greenfield/workspace/` | the greenfield output (v1), where brownfield and ambiguous runs start |
| `policy/` | policy rules and the demo approvals |

## The two versions of the shortener

| Version | Where | What it is |
|---|---|---|
| v1 | [`scenarios/greenfield/workspace/`](scenarios/greenfield/workspace/) | What greenfield produced. It has one **planted bug**: a taken custom alias returns HTTP 500 |
| v2 | [`url-shortener/`](url-shortener/) | What brownfield made of v1: link expiry, and a taken alias returns 409 (`LinkApiTest.takenAliasIsAConflictNotAServerError`) |

Every brownfield and ambiguous run copies v1 into its own workspace, so the demo always has the bug to
find and fix. A run never writes into either folder.

To start the finished product: `java -jar url-shortener/target/url-shortener-1.1.0.jar` after a build.

## Documents

- [Architecture](docs/ARCHITECTURE.md): components, SDLC graph, stage lifecycle
- [Scenarios](docs/SCENARIOS.md): the three scenarios and four drills, step by step
- [Testing and limitations](docs/TESTING_AND_LIMITATIONS.md)
- [Engineering summary](docs/ENGINEERING_SUMMARY.md): one page
- [Decisions](docs/DECISIONS.md): each decision, the alternatives and the reason
- [Running the scenarios](scenarios/README.md): commands and what to look for in the audit log
