package org.sdlcagents.core.policy;

import java.util.List;
import java.util.regex.Pattern;

/** A content rule: lines matching {@code pattern} in files selected by include/exclude globs. */
public record PolicyRule(String id, String category, Severity severity, Pattern pattern, String message,
                         List<String> include, List<String> exclude) {

    public PolicyRule {
        include = List.copyOf(include);
        exclude = List.copyOf(exclude);
    }

    public boolean appliesTo(String path) {
        if (!include.isEmpty()) {
            boolean included = false;
            for (String g : include) {
                if (Glob.matches(g, path)) {
                    included = true;
                    break;
                }
            }
            if (!included) {
                return false;
            }
        }
        for (String g : exclude) {
            if (Glob.matches(g, path)) {
                return false;
            }
        }
        return true;
    }
}
