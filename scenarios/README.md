# Scenarios and fault drills

Everything here runs on the mock model: no API key, no network after the first build.

## Before the first run

```
mvnw.cmd install -DskipTests
```

Repeat it after changing `orchestrator-core` or `orchestrator-agents`. Do not run a demo while the API
server is running: they share one database file. On Linux and macOS use `./mvnw`.

Every command below has this shape:

```
mvnw.cmd -pl orchestrator-app spring-boot:run -Dspring-boot.run.arguments="<command>"
```

In PowerShell put the whole `-D...` argument in single quotes.

## Reading the saved outputs

Each run replaces the files in its folder:

| File | Content |
|---|---|
| `audit.jsonl` | Hash-chained audit log, one event per line (`type`, `stage`, `actor`, `dataJson`) |
| `metrics.json` | One metrics summary per engine invocation |
| `summary.md` | Stages, approvals, re-planning, decision lineage, changed files, evidence |
| `release_report.md` | Release checklist and notes (only if the release stage was reached) |
| `approval_request_release_approval.md` | What the release approver was shown, and who decided |
| `clarifications.md` | Questions and assumed defaults (ambiguous only) |

To list the event types of a run (Git Bash): `grep -o '"type":"[a-z_]*"' audit.jsonl | sort | uniq -c`.

`auto_approved: true` in an `approval` event means no human looked at that run.

## Scenarios

### greenfield: build the shortener v1

Command: `demo greenfield --auto-approve`. Output: `greenfield/`. Ends `COMPLETED`, 10 tests.

In the audit log:
- `stage_skipped` for `clarify` and `codebase_analysis` (nothing ambiguous, no existing code)
- `approval` at `design_approval`, then `change_grant` listing the protected paths and dependencies it unlocked
- `fork` and `join` around `tests`, `security_review` and `docs`
- `approval` at `release_approval`

The generated product (v1) is saved in `greenfield/workspace/`. It has one planted defect, which its own
tests do not cover: creating a custom alias that is already taken returns HTTP 500. The saved copy is part
of the repository; running the demo again does not replace it.

### brownfield: add link expiry and fix the alias bug

Command: `demo brownfield --auto-approve`. Output: `brownfield/`. Ends `COMPLETED`, 14 tests.

The workspace starts as a copy of `greenfield/workspace/` (v1, with the bug). The result of this run is what
`url-shortener/` contains (v2). `ambiguous` and the drills start from v1 too.

In the audit log:
- `workspace_seeded` first, with `source: scenarios/greenfield/workspace` and a hash of the copied files
- `fork` of `requirements` and `codebase_analysis`, joined before `design`
- `decision` of `codebase_analysis`: the existing files that are impacted
- `change_grant` for the new migration, `application.yml` and `pom.xml`

### ambiguous: "Make links more secure"

Command: `demo ambiguous --auto-approve`. Ends `AWAITING_APPROVAL` at `clarify`. Standing approvals never
cover `clarify`. Output: `ambiguous/`, with the questions in `clarifications.md`.

To finish it and re-plan: `demo ambiguous --auto-approve --approve-clarify --replan`. This is what the
saved `ambiguous/` folder contains. Three invocations of one run:

1. stops at `clarify`;
2. the script approves the assumed defaults (`demo-product-owner`, recorded as automatic) and the run completes;
3. the run is resumed with `ambiguous_answers_revised.json` (codes of 10 characters instead of 7).

In the audit log:
- `run_resumed` marks invocations 2 and 3
- invocation 3: `stage_reused` for `intake` and `codebase_analysis` only; `stage_invalidated` and
  `stage_started` for `requirements` and what depends on it; `stage_skipped` for `clarify`
- `workspace_reset` before `implement` runs again from the baseline
- a second `approval` at `design_approval` and `release_approval`, with new `evidence_hash` values

`summary.md` shows the same under "Resumes and re-planning".

To answer by hand instead, run without `--replan`, start the API
(`mvnw.cmd -pl orchestrator-app spring-boot:run`), then:

```
POST /workflows/{id}/approvals/clarify   {"decision":"approve","approver":"you"}
POST /workflows/{id}/resume              {"answers":{"code_length":"10 characters"}}
```

The mock knows two designs only: the assumed defaults, and an answer for `code_length` that starts with `10`.

## Fault drills

Command: `demo brownfield --auto-approve --fault <name>`. Output: `faults/<name>/`.

Only the failure is injected. Retries, circuit breaker, policy, rollback and audit are the normal code.
Drills use the mock model in every profile and never call a provider. The command prints each expectation
with `ok` or `FAILED` and exits 0 only if the orchestrator reacted as intended, even when the run itself
is meant to fail.

| Drill | Injected failure | Run ends | In the audit log |
|---|---|---|---|
| `llm-outage` | the primary model always fails | `COMPLETED` on the fallback | `llm_attempt_failed` (attempt 1, 2, 3), `llm_circuit_opened`, `llm_fallback` for every model stage, later ones with "circuit breaker open: the primary model was not called". The release report, release approval request and summary start with `MOCK FALLBACK USED` |
| `bad-patch` | the change makes a taken alias answer 500 | `FAILED` | `stage_attempt_failed` for `tests` three times, `feedback_loop` twice, `feedback_exhausted`, `rollback_requested`, `rollback` (`restored_from: snapshots/baseline`), `safe_stop` |
| `secret-leak` | a hard-coded API key in `LinkService` | `FAILED` | `policy_block` with `SEC-001` and `JSEC-004`, no `edits_applied`, no `snapshot`, `rollback_skipped` (nothing was written), `safe_stop`. The value appears in no file and not in the log |
| `flaky-tests` | the first test run dies before reporting | `COMPLETED` | one `stage_retry` for `tests` ("test JVM crashed"), then `stage_succeeded`; no `feedback_loop`, no `rollback` |
