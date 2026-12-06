package org.sdlcagents.agents.testing;

import java.util.List;

/** Outcome of one Maven build of the workspace. {@code lineCoverage} is null when no report was produced. */
public record BuildResult(boolean success, int tests, int failures, int errors, int skipped, List<String> failedTests,
                          Double lineCoverage, String outputTail) {

    public BuildResult {
        failedTests = List.copyOf(failedTests);
    }
}
