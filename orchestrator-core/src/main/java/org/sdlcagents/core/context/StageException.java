package org.sdlcagents.core.context;

/** Permanent stage failure: running the same input again will not help, so it is never retried. */
public class StageException extends RuntimeException {

    public StageException(String message) {
        super(message);
    }

    public StageException(String message, Throwable cause) {
        super(message, cause);
    }
}
