# Testing and limitations

## Governance features and the tests that prove them

Every requirement has an end-to-end test named after it (`requirement1_…` to `requirement9_…`) using fake agents: 4 and 7 in `orchestrator-app` against H2 (`H2GovernanceTest`), the others in `engine.GovernanceRequirementsTest`. The classes below cover the details. The REST endpoints are not built yet.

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
| 9 | Fingerprint re-planning, runtime stage insertion | `engine.ReplanTest` |

## Known limitations (so far)

- **Audit tail truncation.** The chain detects edited, re-ordered or removed events *inside* the log. Deleting the newest events leaves a shorter chain that is still valid. Closing that gap needs an external anchor: the last hash written to WORM storage or to a second system. This is not implemented (the reference has the same gap).
- **Wave-granular parallelism.** The supervisor starts every ready stage together and waits for all of them before scheduling again (see DECISIONS D6), so a slow branch delays the dependants of a fast sibling.
- **In-flight stages are not interrupted.** The kill switch and failure safe-stop prevent new work; stages already running finish first (by design, so the workspace is never left half-written).
- **Policy rules are line-based regular expressions.** The `JSEC-*` rules (DECISIONS D9) see one line at a time, so they miss constructs split across lines: a `verify()` method body that returns `true`, SQL concatenated in a later statement or through `StringBuilder.append` / `String.format`, and text blocks. They can also flag harmless code, e.g. a constant `TOKEN_HEADER = "Authorization"` (JSEC-004) or a log message containing "where" joined with `+` (JSEC-005). A production setup would add Semgrep / SpotBugs with find-sec-bugs. The reference Python rules (`include: *.py`) stay in the file for comparison and do not fire on Java code.
- **No CLI or REST yet.** Runs are started through `WorkflowService` (and the tests). `--auto-approve` exists as a flag of that service. `mvnw -pl orchestrator-app spring-boot:run` starts the application but no scenario; saved scenario outputs under `scenarios/` are not produced yet, and `.github/workflows/ci.yml` is not written.
- **Cross-run metrics history** (the reference's `update_history` / `aggregate`) is not ported yet. Per-invocation summaries and Micrometer meters exist. The roll-up comes with the app module.
- **Interactive terminal approvals** from the reference were dropped in favour of the REST decision endpoint.
- **The real model has never been called.** The `real` profile is tested for wiring and request shape against a stand-in on the loopback interface. Langfuse export has not been checked against a Langfuse server. Prompts are untuned, and a whole greenfield code base may not fit in the 16 000 output tokens of one call.
- **Mock results say nothing about model quality.** Plans, code and notes of the mock are fixed fixtures. The brownfield edits replace whole files and only apply to the exact seeded v1.
- **A fallback to the mock can end a `real` run with canned content.** It is audited and counted (`llm_fallback`), but the release approval summary does not mention it. An approver must check the audit log.
- **Brownfield always works on the seeded v1** in the run workspace, in both profiles. The `url-shortener/` module is still a skeleton: generated code stays under `runs/<id>/workspace`. Its POM lists the product's dependencies so that they are downloaded before the nested builds.
- **The ambiguous mock ends at `clarify`.** There is no canned design for it, so approving or answering lets the run continue only to a failed design stage.
- **Generated code is built and tested on the host.** Credentials are removed from the child environment, but the code has the user's file and network access. A POM change needs approval, yet plugins inside an approved POM are not checked. Use a sandbox before trusting a real model with this.
- **The first build needs the network** to download Maven and the dependencies. After that, `mvnw -o verify` runs offline.
- **The kill switch is held in memory.** A halt request does not survive a restart (nothing runs after a restart until someone resumes).
- **A crash between journal and file write** leaves a journal entry for a write that did not happen. Undoing it is harmless, but its lines are counted.
- **Database schema is managed by Hibernate** (`ddl-auto: update`) for the orchestrator itself; there are no migrations for its tables.
