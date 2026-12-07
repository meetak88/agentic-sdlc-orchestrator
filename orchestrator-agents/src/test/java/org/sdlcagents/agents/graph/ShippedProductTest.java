package org.sdlcagents.agents.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.agents.analysis.ExistingProject;
import org.sdlcagents.agents.mock.MockTemplates;

/**
 * The two committed copies of the product: v1 (the greenfield output, where changes start) and
 * {@code url-shortener/} (the brownfield output). The mock edits replace v1 files by exact match.
 */
class ShippedProductTest {

    private static final String MIGRATION = "src/main/resources/db/migration/V2__add_link_expiry.sql";

    @TempDir
    Path dir;

    @Test
    void seedProjectIsTheGreenfieldOutput() throws IOException {
        List<String> files = copy(Path.of("..", "scenarios", "greenfield", "workspace"));

        assertEquals(new TreeSet<>(MockTemplates.v1Files()), new TreeSet<>(files));
        for (String file : files) {
            assertEquals(MockTemplates.read("v1/" + file), Files.readString(dir.resolve(file)), file);
        }
    }

    @Test
    void urlShortenerModuleIsTheBrownfieldOutput() throws IOException {
        List<String> files = copy(Path.of("..", "url-shortener"));

        Set<String> expected = new TreeSet<>(MockTemplates.v1Files());
        expected.add(MIGRATION);
        assertEquals(expected, new TreeSet<>(files));
        for (String file : files) {
            boolean changed = getClass().getResource("/mock/templates/v2/" + file) != null;
            String template = (changed ? "v2/" : "v1/") + file;
            assertEquals(MockTemplates.read(template), Files.readString(dir.resolve(file)), file);
        }
    }

    private List<String> copy(Path project) {
        return ExistingProject.copyInto(project, dir);
    }
}
