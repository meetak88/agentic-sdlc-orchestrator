package org.sdlcagents.core.policy;

/** One policy hit. {@code line} is 0 when the finding is not about a specific line. */
public record PolicyFinding(String rule, String category, Severity severity, String path, int line, String message) {
}
