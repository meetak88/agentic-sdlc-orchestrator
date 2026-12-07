# Testing and limitations

## Governance features and the tests that prove them

Every requirement has an end-to-end test named after it (`requirement1_…` to `requirement9_…`) using fake agents: 4 and 7 in `orchestrator-app` against H2 (`H2GovernanceTest`), the others in `engine.GovernanceRequirementsTest`. The classes below cover the details. `WorkflowApiTest` covers the REST endpoints.

| # | Requirement | Test (orchestrator-core) |
|---|---|---|
| 1 | Explicit dependency graph, entry/exit gates | `graph.StageGraphTest`, `graph.TaskDagTest`, `engine.GatesTest` |
| 2 | Parallel paths with synchronisation | `engine.ParallelJoinTest` (a barrier only releases when every branch runs concurrently) |
| 3 | Context persisted after every stage; decision lineage | `engine.PersistenceAndLineageTest` |
| 4 | Human checkpoints, pause / approve / deny / resume with reuse, evidence binding, standing demo approvals and the grants they carry | `engine.ApprovalCheckpointTest`, `engine.DemoApprovalsTest`, app `H2GovernanceTest`, `RestartTest` |
| 5 | Bounded retries, fallback, rollback, Dev↔Test loop, kill switch | `engine.RetryAndFallbackTest`, `engine.RollbackAndFeedbackTest`, `engine.KillSwitchTest` |
| 6 | Policy checked before any write | `policy.PolicyEngineTest`, `policy.JavaPolicyRulesTest`, `workspace.GuardedWriterTest` |
| 7 | Hash-chained audit log + verification | `audit.AuditChainTest`, app `H2GovernanceTest` (row tampered through SQL) |
| 8 | Metrics | `metrics.RunMetricsTest`, plus metric assertions in the engine tests |
| 9 | Fingerprint re-planning, runtime stage insertion | `engine.ReplanTest`, `engine.StageResetTest`, agents `ReplanScenarioTest` |

The fault drills are covered by agents `FaultDrillTest` and app `DemoFlowTest`; `bad-patch` runs real Maven only through the demo command.

## Known limitations (so far)

- **Audit tail truncation.** The chain detects edited, re-ordered or removed events *inside* the log. Deleting the newest events leaves a shorter chain that is still valid. Closing that gap needs an external anchor: the last hash written to WORM storage or to a second system. This is not implemented (the reference has the same gap).
- **Wave-granular parallelism.** The supervisor starts every ready stage together and waits for all of them before scheduling again (see DECISIONS D6), so a slow branch delays the dependants of a fast sibling.
- **In-flight stages are not interrupted.** The kill switch and failure safe-stop prevent new work; stages already running finish first (by design, so the workspace is never left half-written).
- **Policy rules are line-based regular expressions.** The `JSEC-*` rules (DECISIONS D9) see one line at a time, so they miss constructs split across lines: a `verify()` method body that returns `true`, SQL concatenated in a later statement or through `StringBuilder.append` / `String.format`, and text blocks. They can also flag harmless code, e.g. a constant `TOKEN_HEADER = "Authorization"` (JSEC-004) or a log message containing "where" joined with `+` (JSEC-005). A production setup would add Semgrep / SpotBugs with find-sec-bugs. The reference Python rules (`include: *.py`) stay in the file for comparison and do not fire on Java code.
- **Cross-run metrics history** (the reference's `update_history` / `aggregate`) is not ported yet. Per-invocation summaries and Micrometer meters exist. The roll-up is not built.
- **Interactive terminal approvals** from the reference were dropped in favour of the REST decision endpoint.
- **The real model has never been called.** The `real` profile is tested for wiring and request shape against a stand-in on the loopback interface. Langfuse export has not been checked against a Langfuse server. Prompts are untuned, and a whole greenfield code base may not fit in the 16 000 output tokens of one call.
- **Mock results say nothing about model quality.** Plans, code and notes of the mock are fixed fixtures. The brownfield and ambiguous edits replace whole files and only apply to `url-shortener/` as generated.
- **Generated code is built and tested on the host.** Credentials are removed from the child environment, but the code has the user's file and network access. A POM change needs approval, yet plugins inside an approved POM are not checked. Use a sandbox before trusting a real model with this.
- **The first build needs the network** to download Maven and the dependencies. After that, `mvnw -o verify` runs offline.
- **A crash between journal and file write** leaves a journal entry for a write that did not happen. Undoing it is harmless, but its lines are counted.
- **Database schema is managed by Hibernate** (`ddl-auto: update`) for the orchestrator itself; there are no migrations for its tables.
- **The REST API has no authentication.** It listens on 127.0.0.1 only, and the approver name is whatever the caller sends. Do not expose it.
- **One process per database.** The H2 file is locked, so the demo command cannot run while the API server is running.
- **A run whose process died shows `RUNNING`** until someone calls `resume`. Nothing recovers it automatically. Resume reuses completed stages.
- **The demo needs `mvnw.cmd install -DskipTests` once** (and again after changing core or agents), because `-pl orchestrator-app` takes the siblings from the local repository.
- **Every run overwrites `scenarios/<name>/`**, including runs started through REST, so running the app changes tracked files.
- **`.github/workflows/ci.yml` has never run.** It was written on Windows without access to a runner; the Linux path of the nested build (`sh mvnw`) is untested.
- **Metrics are per invocation.** A resumed run reports a list of summaries; success rate and MTTR are not aggregated across them.
- **`url-shortener/` ships with the planted alias defect.** A taken custom alias returns HTTP 500 and its 10 tests do not cover that. The brownfield run fixes it in its own workspace; the fix is not copied back into the module.
- **Changing `url-shortener/` by hand breaks the mock edits** of brownfield and ambiguous. `ReplanScenarioTest.urlShortenerModuleIsTheGreenfieldOutput` reports it. A real model reads whatever is there.
- **The ambiguous mock knows two answer sets:** the assumed defaults, and `code_length` starting with `10`. Other answers are recorded and re-plan the run, but produce the default design.
- **The URL check added in the ambiguous run does not resolve host names,** so a public name pointing at an internal address is accepted.
- **Fault drills simulate the failure itself.** The outage is a model that always throws, not a network fault; the flaky run is a thrown exception, not a real JVM crash. Drills exist for brownfield only, from the command line.
- **Only infrastructure failures of a test run are retried** (a timeout, or the drill). A test that fails intermittently with an assertion counts as a real failure and goes back to the coding agent.
- **The test-loop budget is per run, not per re-plan.** Runs of `implement` are counted across resumes, so a re-planned run has fewer attempts left before the loop gives up.
- **The circuit breaker is in memory.** It is shared by the runs of one process (each drill gets its own) and resets on restart.
