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
