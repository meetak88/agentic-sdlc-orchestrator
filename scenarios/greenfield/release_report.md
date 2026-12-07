# Release readiness 1.0.0

Ready: true

## Checklist
- [x] mvn verify succeeds: green
- [x] tests pass: 10 run, 0 failed, 0 errors
- [x] line coverage >= 0.7: 0.957
- [x] no blocking policy finding: []
- [x] documentation updated: {files=[openapi.yaml, README.md]}
- [x] change within policy limits: 20 files, 998 lines

## Changes (20 files, 998 lines)
- README.md: 11
- openapi.yaml: 85
- pom.xml: 90
- src/main/java/org/sdlcagents/urlshortener/ApiExceptionHandler.java: 57
- src/main/java/org/sdlcagents/urlshortener/CacheConfig.java: 13
- src/main/java/org/sdlcagents/urlshortener/ClickEvent.java: 55
- src/main/java/org/sdlcagents/urlshortener/ClickEventRepository.java: 15
- src/main/java/org/sdlcagents/urlshortener/CodeGenerator.java: 24
- src/main/java/org/sdlcagents/urlshortener/Link.java: 50
- src/main/java/org/sdlcagents/urlshortener/LinkController.java: 67
- src/main/java/org/sdlcagents/urlshortener/LinkRepository.java: 13
- src/main/java/org/sdlcagents/urlshortener/LinkService.java: 149
- src/main/java/org/sdlcagents/urlshortener/RateLimitFilter.java: 70
- src/main/java/org/sdlcagents/urlshortener/RedirectController.java: 30
- src/main/java/org/sdlcagents/urlshortener/UrlShortenerApplication.java: 22
- src/main/java/org/sdlcagents/urlshortener/UrlValidator.java: 30
- src/main/resources/application.yml: 21
- src/main/resources/db/migration/V1__create_links.sql: 18
- src/test/java/org/sdlcagents/urlshortener/LinkApiTest.java: 132
- src/test/java/org/sdlcagents/urlshortener/LinkServiceTest.java: 46

## Highlights
- MOCK: create, redirect, analytics, delete and health
- Hashed visitor addresses only

## Rollback plan
First release: remove the deployment; no existing data is affected.

## Open risks
- Rate limit and cache are per instance
- No authentication
