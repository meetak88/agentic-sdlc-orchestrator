package org.sdlcagents.core.graph;

public record GateResult(boolean passed, String detail) {

    public static GateResult pass(String detail) {
        return new GateResult(true, detail);
    }

    public static GateResult fail(String detail) {
        return new GateResult(false, detail);
    }
}
