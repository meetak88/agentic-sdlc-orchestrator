package org.sdlcagents.agents.mock;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The mock's code templates. */
public final class MockTemplates {

    private static final String JAVA = "src/main/java/org/sdlcagents/urlshortener/";
    private static final String TEST = "src/test/java/org/sdlcagents/urlshortener/";

    private static final List<String> V1_FILES = List.of(
            "pom.xml", "openapi.yaml", "README.md",
            "src/main/resources/application.yml", "src/main/resources/db/migration/V1__create_links.sql",
            JAVA + "UrlShortenerApplication.java", JAVA + "Link.java", JAVA + "ClickEvent.java",
            JAVA + "LinkRepository.java", JAVA + "ClickEventRepository.java", JAVA + "LinkService.java",
            JAVA + "CodeGenerator.java", JAVA + "UrlValidator.java", JAVA + "CacheConfig.java",
            JAVA + "LinkController.java", JAVA + "RedirectController.java", JAVA + "RateLimitFilter.java",
            JAVA + "ApiExceptionHandler.java", TEST + "LinkServiceTest.java", TEST + "LinkApiTest.java");

    private MockTemplates() {
    }

    /** The files of the greenfield product, as saved in {@code scenarios/greenfield/workspace/}. */
    public static List<String> v1Files() {
        return V1_FILES;
    }

    /** Template text with LF line endings. */
    public static String read(String name) {
        try (InputStream in = MockTemplates.class.getResourceAsStream("/mock/templates/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing mock template " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
