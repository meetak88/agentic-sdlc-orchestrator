package org.sdlcagents.core.graph;

/** The graph is invalid: unknown dependency, duplicate stage or a cycle. */
public class GraphException extends RuntimeException {

    public GraphException(String message) {
        super(message);
    }
}
