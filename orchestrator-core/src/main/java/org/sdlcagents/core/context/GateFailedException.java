package org.sdlcagents.core.context;

/** An exit gate rejected a stage's output. */
public class GateFailedException extends StageException {

    public GateFailedException(String message) {
        super(message);
    }
}
