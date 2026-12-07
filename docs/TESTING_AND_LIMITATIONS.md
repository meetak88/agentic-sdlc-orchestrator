# Testing and limitations

## Testing approach

`mvnw.cmd verify` runs everything: 152 tests, no API key, offline after the first build.

| Layer | Tests | What it checks |
|---|---|---|
| `orchestrator-core` | 95 | Governance with fake agents: graph, gates, joins, approvals, retries, rollback, policy, audit chain, metrics, re-planning |
| `orchestrator-agents` | 22 | The real SDLC graph with the mock model, model resilience, fault drills, re-plan. Several tests build the generated product with real Maven |
| `orchestrator-app` | 21 | REST API, demo flags and drills, H2 persistence, restart, profile wiring (Maven replaced by a stand-in) |
| `url-shortener` | 14 | The finished product's unit and MockMvc tests, including 409 for a taken alias |

The principle: governance is tested without any model, so a rule holds whatever an agent returns. Agent
tests then show that the real graph uses those rules.

Each governance requirement has a test named `requirement1_…` to `requirement9_…`: 4 and 7 against H2 in
`H2GovernanceTest`, the others in `GovernanceRequirementsTest`. The full mapping to the assessment is in
the [README](../README.md#assessment-requirements-code-and-proof).

Checked by hand, not by an automated test:
- every demo command and drill with real Maven (outputs saved under `scenarios/`);
- a run paused from the command line and finished through the REST API;
- the planted alias defect, reproduced against a jar built from v1.

Not tested at all: the live Anthropic API, a Langfuse server, the CI workflow, Mac and Linux, load or
latency.

## Trade-offs

| Chosen | Instead of | Cost |
|---|---|---|
| Deterministic mock model by default | Requiring an API key | Shows orchestration, not model quality |
| Wave-by-wave parallelism | Scheduling each stage as soon as it is free | A slow branch delays the next step of a fast one |
| Let running stages finish on halt or failure | Interrupting threads | A stop is not instant, but the workspace is never half-written |
| Line-based regular expressions for policy | A static analyser | Misses and false alarms (below) |
| H2 and files | A database server and object storage | One process, one machine |
| Maven child process on the host | A container sandbox (no Docker allowed) | Generated code has the user's file and network access |
| Stage reuse by output hash | Re-running everything | Every read between stages must be a declared dependency |
| Whole-file edits in the mock | Real diffs | Mock edits only apply to the exact code they expect |

## Assumptions

- One operator on a trusted machine. Approver names are not verified.
- The requirement is short plain text; no attached documents or ticket system.
- The target is a single Maven module in Java, small enough to put the relevant files into a prompt.
- "Release" means ready for a human to ship. Nothing is deployed.
- The saved v1 product is the baseline for every demonstrated change, and a single instance of the
  shortener is enough.
- Policy, the demo approvals file and the build wrapper are trusted; agents may not edit them.

## Limitations

### Quality of what is produced

- **The real model has never been called.** The `real` profile is tested for wiring and request shape
  against a stand-in on the loopback interface. Prompts are untuned, and a whole greenfield code base may
  not fit in the 16,000 output tokens of one call. Langfuse export is unverified.
- **Mock results say nothing about model quality.** Plans, code and notes are fixed fixtures.
- **Acceptance criteria are not traced to tests.** The gates check that criteria exist and that tests pass,
  not that a test covers each criterion. The planted alias defect in v1 passes the greenfield release gate.
- **Adopting a run's output is manual.** `url-shortener/` was copied by hand from a brownfield run; no
  stage delivers changes to the repository.
- **The product's version number was not raised.** Its readme and release notes say 1.1.0, but the POM
  still says 1.0.0, because the plan did not include a POM change.
- **Non-functional requirements are not verified.** The 50 ms redirect target is never measured.
- **Planned tasks are not executed one by one.** The task graph is validated and approved, but the coding
  agent writes all files in one step.
- **Codebase analysis is shallow.** Packages, routes and entities are found by regular expression; the
  impact list comes from the model. There is no call graph or data-flow analysis.

### Mock behaviour

- Brownfield and ambiguous edits replace whole files and only apply to v1 exactly as generated, so they
  always start from the saved copy, never from `url-shortener/`. The ambiguous result therefore lacks
  expiry and the alias fix.
- `ShippedProductTest` fails the build if `url-shortener/` or the v1 copy is edited by hand. Evolving the
  product further means changing the templates or relaxing that test.
- The ambiguous mock knows two answer sets: the assumed defaults, and `code_length` starting with `10`.
  Other answers are recorded and re-plan the run, but produce the default design.
- The URL check added by the ambiguous run does not resolve host names, so a public name that points at an
  internal address is accepted.

### Governance and safety

- **Generated code is not sandboxed.** Credential-like variables are removed from the build's environment,
  but the code can read files and use the network. A POM change needs approval; plugins inside an approved
  POM are not checked.
- **No authentication on the REST API.** It listens on 127.0.0.1 only. The approver name is whatever the
  caller sends.
- **Audit tail truncation.** Editing, re-ordering or removing events inside the log is detected. Deleting
  the newest events leaves a shorter chain that still verifies. That needs an external anchor.
- **Policy rules see one line at a time.** They miss SQL built across statements, a hostname verifier
  method that returns `true`, and text blocks. They can flag harmless code, such as a constant
  `TOKEN_HEADER = "Authorization"`. The reference's Python rules remain in the file and do not apply to Java.
- **The engine's runtime stage insertion and per-stage fallback agent are unused** by the SDLC graph.

### Reliability and operations

- **A product test can depend on timing.** `linkCreationIsRateLimitedPerClientAddress` counts requests in a
  wall-clock minute, so it fails if the minute changes while it runs. One full verify also saw the
  ambiguous re-plan test loop back after a failed inner build that passed on rerun. The inner log was not
  kept, so this test is the suspected cause, not a confirmed one.
- **A run whose process died shows `RUNNING`** until someone calls `resume`.
- **Only infrastructure failures of a test run are retried** (a timeout, or the drill). A test that fails
  now and then counts as a real failure and goes back to the coding agent.
- **The test-loop budget is per run.** Runs of `implement` are counted across resumes, so a re-planned run
  has fewer attempts left.
- **The circuit breaker is in memory,** shared by the runs of one process, and resets on restart.
- **One process per database:** the demo cannot run while the API server is running.
- **Metrics are per invocation.** There is no total across resumes and no history across runs.
- **No migrations for the orchestrator's own tables** (Hibernate `ddl-auto: update`).
- **A crash between journal and file write** leaves a journal entry for a write that did not happen. Undoing
  it is harmless, but its lines are counted.

### Drills and tooling

- Drills simulate the failure itself: the outage is a model that always throws, the flaky run a thrown
  exception. They exist for brownfield only, from the command line. `bad-patch` runs real Maven only through
  the demo command; its automated test uses a stand-in build.
- `mvnw install -DskipTests` is needed before the demo command, and again after changing core or agents.
- Every run overwrites its folder under `scenarios/`, including REST runs, so using the app changes tracked
  files. The v1 copy under `scenarios/greenfield/workspace/` is not one of them: a new greenfield run does
  not refresh it.
- `.github/workflows/ci.yml` has never run, and the Linux path of the nested build is untested.
- Terminal approval prompts from the reference were not ported; decisions go through the REST API.

## What I would do next

1. **Run the real profile** on all three scenarios, tune prompts, split generation by planned task, and
   record cost and failure modes.
2. **Trace acceptance criteria to tests** and make that a release gate. It would have caught the planted bug.
3. **Sandbox the builds** (container or a restricted account with no network).
4. **Authenticate approvers** and require a second person for release.
5. **Anchor the audit chain** outside the database.
6. **Replace the regular expressions** with Semgrep or SpotBugs for Java rules, and add dependency
   vulnerability scanning.
7. **Deliver changes as pull requests** against the real repository, with CI as the final gate.
8. **Recover interrupted runs** on start-up, and keep metrics history across runs.
