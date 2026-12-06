package org.sdlcagents.agents.testing;

import java.nio.file.Path;

@FunctionalInterface
public interface BuildRunner {

    /** Runs {@code goal} ({@code test} or {@code verify}) on the Maven project in {@code projectDir}. */
    BuildResult run(Path projectDir, String goal);
}
