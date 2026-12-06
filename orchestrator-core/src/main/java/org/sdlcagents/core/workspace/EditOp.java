package org.sdlcagents.core.workspace;

public enum EditOp {
    /** New file; fails if it exists. */
    CREATE,
    /** Replace the single occurrence of {@code find}; fails if it occurs zero or several times. */
    REPLACE,
    /** Append to an existing file. */
    APPEND
}
