package org.sdlcagents.core.context;

/** Temporary failure (timeout, flaky dependency): the engine may retry it with backoff. */
public class TransientStageException extends RuntimeException {

    public TransientStageException(String message) {
        super(message);
    }

    public TransientStageException(String message, Throwable cause) {
        super(message, cause);
    }
}
