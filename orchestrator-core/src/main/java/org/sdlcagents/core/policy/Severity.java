package org.sdlcagents.core.policy;

import java.util.Locale;

/** What happens to a change that matches a rule. */
public enum Severity {
    /** Rejected before it touches the workspace. */
    BLOCK,
    /** Allowed only after a named human approves it. */
    APPROVAL,
    /** Recorded in the audit log and the release report. */
    WARN;

    public static Severity parse(String text) {
        return Severity.valueOf(text.trim().toUpperCase(Locale.ROOT));
    }
}
