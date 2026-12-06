# Testing and limitations

## Governance features and the tests that prove them

| # | Requirement | Test (orchestrator-core) |
|---|---|---|
| 1 | Explicit dependency graph, entry/exit gates | `graph.StageGraphTest`, `graph.TaskDagTest`, `engine.GatesTest` |
| 2 | Parallel paths with synchronisation | `engine.ParallelJoinTest` (a barrier only releases when every branch runs concurrently) |
| 3 | Context persisted after every stage; decision lineage | `engine.PersistenceAndLineageTest` |
| 4 | Human checkpoints, pause / approve / deny / resume with reuse, evidence binding | `engine.ApprovalCheckpointTest` |
| 5 | Bounded retries, fallback, rollback, Dev↔Test loop, kill switch | `engine.RetryAndFallbackTest`, `engine.RollbackAndFeedbackTest`, `engine.KillSwitchTest` |
| 6 | Policy checked before any write | `policy.PolicyEngineTest`, `workspace.GuardedWriterTest` |
| 7 | Hash-chained audit log + verification | `audit.AuditChainTest` |
| 8 | Metrics | `metrics.RunMetricsTest`, plus metric assertions in the engine tests |
| 9 | Fingerprint re-planning, runtime stage insertion | `engine.ReplanTest` |

## Known limitations (so far)

- **Audit tail truncation.** The chain detects edited, re-ordered or removed events *inside* the log. Deleting the newest events leaves a shorter chain that is still valid. Closing that gap needs an external anchor: the last hash written to WORM storage or to a second system. This is not implemented (the reference has the same gap).
- **Wave-granular parallelism.** The supervisor starts every ready stage together and waits for all of them before scheduling again (see DECISIONS D6), so a slow branch delays the dependants of a fast sibling.
- **In-flight stages are not interrupted.** The kill switch and failure safe-stop prevent new work; stages already running finish first (by design, so the workspace is never left half-written).
- **`policy/policy.json` is the reference file, reused unchanged.** Several of its content rules (`SEC-003`…`SEC-007`, `CMP-001`, `CMP-002`) only `include` `*.py` / `shortener/*.py`, its protected paths name Python files, and the `SEC-001` exclusion is `tests/*`. Against the Java product, only the language-neutral rules apply for now: secrets, private keys, path escape, forbidden paths, change size and new dependencies. See the open question in DECISIONS.
- **Cross-run metrics history** (the reference's `update_history` / `aggregate`) is not ported yet. Per-invocation summaries and Micrometer meters exist. The roll-up comes with the app module.
- **Interactive terminal approvals** from the reference were dropped in favour of the REST decision endpoint.
