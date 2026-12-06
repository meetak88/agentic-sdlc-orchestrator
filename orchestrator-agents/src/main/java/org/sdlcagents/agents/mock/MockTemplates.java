package org.sdlcagents.agents.mock;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The mock's code templates, and the seeded v1 project the brownfield scenario changes. */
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

    /**
     * Writes the brownfield starting point: v1 with one planted defect (a taken custom alias is not
     * checked, so it surfaces as a server error). This seeds a workspace before a run; it is not an agent write.
     */
    public static void seedBrownfield(Path workspace) {
        try {
            for (String file : V1_FILES) {
                String source = file.equals(JAVA + "LinkService.java") ? "seed/" + file : "v1/" + file;
                Path target = workspace.resolve(file);
                Files.createDirectories(target.getParent());
                Files.writeString(target, read(source), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
