package org.sdlcagents.core.workspace;

import org.sdlcagents.core.context.StageException;

/** An edit does not fit the current file (missing file, duplicate create, ambiguous anchor). */
public class EditConflictException extends StageException {

    public EditConflictException(String message) {
        super(message);
    }
}
