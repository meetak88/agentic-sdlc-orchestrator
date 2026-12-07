# Release readiness 1.0.1

Ready: true

## Checklist
- [x] mvn verify succeeds: green
- [x] tests pass: 11 run, 0 failed, 0 errors
- [x] line coverage >= 0.7: 0.951
- [x] no blocking policy finding: []
- [x] documentation updated: {files=[README.md]}
- [x] change within policy limits: 4 files, 76 lines

## Changes (4 files, 76 lines)
- README.md: 7
- src/main/java/org/sdlcagents/urlshortener/CodeGenerator.java: 4
- src/main/java/org/sdlcagents/urlshortener/UrlValidator.java: 46
- src/test/java/org/sdlcagents/urlshortener/LinkServiceTest.java: 19

## Highlights
- MOCK: internal link targets are rejected
- Generated codes have 10 characters

## Rollback plan
Redeploy 1.0.0; no data or schema change, both code lengths resolve.

## Open risks
- Host names are not resolved
- No authentication
