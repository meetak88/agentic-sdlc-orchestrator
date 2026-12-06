package org.sdlcagents.core.workspace;

import java.util.Objects;

/** One structured change proposed by an agent. The orchestrator validates it before applying it. */
public record Edit(String path, EditOp op, String content, String find, String task) {

    public Edit {
        Objects.requireNonNull(op, "edit needs an op");
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("edit needs a path");
        }
        if (op == EditOp.REPLACE && (find == null || find.isEmpty())) {
            throw new IllegalArgumentException("replace edit needs 'find'");
        }
        if (content == null) {
            content = "";
        }
        if (task == null) {
            task = "";
        }
    }

    public static Edit create(String path, String content, String task) {
        return new Edit(path, EditOp.CREATE, content, null, task);
    }

    public static Edit replace(String path, String find, String content, String task) {
        return new Edit(path, EditOp.REPLACE, content, find, task);
    }

    public static Edit append(String path, String content, String task) {
        return new Edit(path, EditOp.APPEND, content, null, task);
    }
}
