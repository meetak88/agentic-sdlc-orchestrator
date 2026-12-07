package org.sdlcagents.agents.analysis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.sdlcagents.core.workspace.Workspace;

/**
 * Brings the code a run has to change into its workspace, before the run starts. This is not an agent
 * write. Only the product files are copied, with LF line endings so that exact edits apply on any checkout.
 */
public final class ExistingProject {

    private ExistingProject() {
    }

    /** Returns the copied paths, relative to the workspace. */
    public static List<String> copyInto(Path project, Path workspace) {
        Workspace source = new Workspace(project);
        if (source.read("pom.xml") == null) {
            throw new IllegalStateException("no existing project at " + project + ": pom.xml is missing");
        }
        List<String> copied = new ArrayList<>();
        try {
            for (String file : source.listFiles()) {
                if (isProductFile(file)) {
                    Path target = workspace.resolve(file);
                    Files.createDirectories(target.getParent());
                    Files.writeString(target, source.read(file).replace("\r\n", "\n"), StandardCharsets.UTF_8);
                    copied.add(file);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return copied;
    }

    private static boolean isProductFile(String file) {
        return file.equals("pom.xml") || file.equals("openapi.yaml") || file.equals("README.md")
                || file.startsWith("src/");
    }
}
