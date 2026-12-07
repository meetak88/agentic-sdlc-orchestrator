package org.sdlcagents.agents.llm;

import java.util.ArrayList;
import java.util.List;

/**
 * Notes, per thread, what happened to model calls (failed attempts, an opened circuit, answers from
 * the fallback model), so the stage that asked can audit it. A fallback must never be silent: canned
 * output would otherwise pass as the real model's.
 */
public final class LlmFallbacks {

    public static final String ATTEMPT_FAILED = "llm_attempt_failed";
    public static final String CIRCUIT_OPENED = "llm_circuit_opened";
    public static final String FALLBACK = "llm_fallback";

    /** {@code type} is the audit event type. */
    public record Note(String type, String detail) {
    }

    private static final ThreadLocal<List<Note>> NOTES = ThreadLocal.withInitial(() -> new ArrayList<>());

    private LlmFallbacks() {
    }

    static void note(String type, String detail) {
        NOTES.get().add(new Note(type, detail));
    }

    /** Returns and forgets the notes of this thread, oldest first. */
    public static List<Note> drain() {
        List<Note> out = List.copyOf(NOTES.get());
        NOTES.remove();
        return out;
    }
}
