# Testing and limitations

## Governance features and the tests that prove them

`engine.GovernanceRequirementsTest` has one end-to-end test per requirement (`requirement1_…` to `requirement9_…`) using fake agents. The classes below cover the details. For requirements 4 and 7 the REST endpoints and the database table are not built yet (Phase 2): approvals and the audit chain are tested against in-memory stores.

| # | Requirement | Test (orchestrator-core) |
|---|---|---|
| 1 | Explicit dependency graph, entry/exit gates | `graph.StageGraphTest`, `graph.TaskDagTest`, `engine.GatesTest` |
| 2 | Parallel paths with synchronisation | `engine.ParallelJoinTest` (a barrier only releases when every branch runs concurrently) |
| 3 | Context persisted after every stage; decision lineage | `engine.PersistenceAndLineageTest` |
| 4 | Human checkpoints, pause / approve / deny / resume with reuse, evidence binding, standing demo approvals and the grants they carry | `engine.ApprovalCheckpointTest`, `engine.DemoApprovalsTest` |
| 5 | Bounded retries, fallback, rollback, Dev↔Test loop, kill switch | `engine.RetryAndFallbackTest`, `engine.RollbackAndFeedbackTest`, `engine.KillSwitchTest` |
| 6 | Policy checked before any write | `policy.PolicyEngineTest`, `policy.JavaPolicyRulesTest`, `workspace.GuardedWriterTest` |
| 7 | Hash-chained audit log + verification | `audit.AuditChainTest` |
| 8 | Metrics | `metrics.RunMetricsTest`, plus metric assertions in the engine tests |
| 9 | Fingerprint re-planning, runtime stage insertion | `engine.ReplanTest` |

## Known limitations (so far)

- **Audit tail truncation.** The chain detects edited, re-ordered or removed events *inside* the log. Deleting the newest events leaves a shorter chain that is still valid. Closing that gap needs an external anchor: the last hash written to WORM storage or to a second system. This is not implemented (the reference has the same gap).
- **Wave-granular parallelism.** The supervisor starts every ready stage together and waits for all of them before scheduling again (see DECISIONS D6), so a slow branch delays the dependants of a fast sibling.
- **In-flight stages are not interrupted.** The kill switch and failure safe-stop prevent new work; stages already running finish first (by design, so the workspace is never left half-written).
- **Policy rules are line-based regular expressions.** The `JSEC-*` rules (DECISIONS D9) see one line at a time, so they miss constructs split across lines: a `verify()` method body that returns `true`, SQL concatenated in a later statement or through `StringBuilder.append` / `String.format`, and text blocks. They can also flag harmless code, e.g. a constant `TOKEN_HEADER = "Authorization"` (JSEC-004) or a log message containing "where" joined with `+` (JSEC-005). A production setup would add Semgrep / SpotBugs with find-sec-bugs. The reference Python rules (`include: *.py`) stay in the file for comparison and do not fire on Java code.
- **`--auto-approve` is not runnable yet.** The demo approvals are proven with the planner mock and a stand-in coding agent (`PlannerAgentTest`, `DemoApprovalsTest`). The CLI flag and the scenario runs come with the later phases.
- **Only `implement` is reset between attempts.** Another stage that writes files (tests or docs agents) and is retried after a partial write could still hit an edit conflict. A reset also removes build output in the run workspace.
- **The change log is not persisted.** After a resume in which `implement` is reused, the writer's diffs and changed-line counts start empty. The release report must not rely on them until Phase 2 persists them.
- **The planner is proven against the mock model only.** The canned greenfield and brownfield plans fix the file names that the coding agent's output must match later. No real model has been called, and the planner is not yet wired to a Spring profile.
- **Cross-run metrics history** (the reference's `update_history` / `aggregate`) is not ported yet. Per-invocation summaries and Micrometer meters exist. The roll-up comes with the app module.
- **Interactive terminal approvals** from the reference were dropped in favour of the REST decision endpoint.
