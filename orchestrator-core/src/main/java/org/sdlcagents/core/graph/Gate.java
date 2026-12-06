package org.sdlcagents.core.graph;

/** A named pre-condition (entry gate) or post-condition (exit gate) of a stage. */
public record Gate(String name, GateCheck check) {
}
