# Approval: release_approval

UAT: release candidate is ready.
Checklist: [{check=mvn verify succeeds, ok=true, detail=green}, {check=tests pass, ok=true, detail=10 run, 0 failed, 0 errors}, {check=line coverage >= 0.7, ok=true, detail=0.957}, {check=no blocking policy finding, ok=true, detail=[]}, {check=documentation updated, ok=true, detail={files=[openapi.yaml, README.md]}}, {check=change within policy limits, ok=true, detail=20 files, 998 lines}]
Changed files: {README.md=11, openapi.yaml=85, pom.xml=90, src/main/java/org/sdlcagents/urlshortener/ApiExceptionHandler.java=57, src/main/java/org/sdlcagents/urlshortener/CacheConfig.java=13, src/main/java/org/sdlcagents/urlshortener/ClickEvent.java=55, src/main/java/org/sdlcagents/urlshortener/ClickEventRepository.java=15, src/main/java/org/sdlcagents/urlshortener/CodeGenerator.java=24, src/main/java/org/sdlcagents/urlshortener/Link.java=50, src/main/java/org/sdlcagents/urlshortener/LinkController.java=67, src/main/java/org/sdlcagents/urlshortener/LinkRepository.java=13, src/main/java/org/sdlcagents/urlshortener/LinkService.java=149, src/main/java/org/sdlcagents/urlshortener/RateLimitFilter.java=70, src/main/java/org/sdlcagents/urlshortener/RedirectController.java=30, src/main/java/org/sdlcagents/urlshortener/UrlShortenerApplication.java=22, src/main/java/org/sdlcagents/urlshortener/UrlValidator.java=30, src/main/resources/application.yml=21, src/main/resources/db/migration/V1__create_links.sql=18, src/test/java/org/sdlcagents/urlshortener/LinkApiTest.java=132, src/test/java/org/sdlcagents/urlshortener/LinkServiceTest.java=46}

Evidence hash: `c397d9e4a9a0bc3f`

Decision: APPROVED by demo-release-manager (AUTO: no human looked at this run)
