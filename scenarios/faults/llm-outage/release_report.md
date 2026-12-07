> **WARNING: MOCK FALLBACK USED** by codebase_analysis, requirements, design, plan, implement, docs, release_readiness. That output is canned, not the work of the real model.

# Release readiness 1.1.0

Ready: true

## Checklist
- [x] mvn verify succeeds: green
- [x] tests pass: 14 run, 0 failed, 0 errors
- [x] line coverage >= 0.7: 0.958
- [x] no blocking policy finding: []
- [x] documentation updated: {files=[openapi.yaml, README.md]}
- [x] change within policy limits: 11 files, 192 lines

## Changes (11 files, 192 lines)
- README.md: 4
- openapi.yaml: 8
- pom.xml: 2
- src/main/java/org/sdlcagents/urlshortener/ApiExceptionHandler.java: 22
- src/main/java/org/sdlcagents/urlshortener/Link.java: 12
- src/main/java/org/sdlcagents/urlshortener/LinkController.java: 11
- src/main/java/org/sdlcagents/urlshortener/LinkService.java: 55
- src/main/resources/application.yml: 2
- src/main/resources/db/migration/V2__add_link_expiry.sql: 3
- src/test/java/org/sdlcagents/urlshortener/LinkApiTest.java: 67
- src/test/java/org/sdlcagents/urlshortener/LinkServiceTest.java: 6

## Highlights
- MOCK: optional link expiry with HTTP 410
- Fixed: a taken alias now returns 409 alias_conflict

## Rollback plan
Redeploy 1.0.0; the added column is nullable and ignored by it.

## Open risks
- Expired rows are not purged
