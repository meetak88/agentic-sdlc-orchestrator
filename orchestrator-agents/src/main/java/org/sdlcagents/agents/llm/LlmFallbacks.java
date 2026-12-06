package org.sdlcagents.agents.llm;

import java.util.ArrayList;
import java.util.List;

/**
 * Notes, per thread, that an answer came from the fallback model, so the stage that asked can audit
 * it. A fallback must never be silent: canned output would otherwise pass as the real model's.
 */
public final class LlmFallbacks {

    private static final ThreadLocal<List<String>> REASONS = ThreadLocal.withInitial(() -> new ArrayList<>());

    private LlmFallbacks() {
    }

    static void record(String reason) {
        REASONS.get().add(reason);
    }

    /** Returns and forgets the fallbacks of this thread. */
    public static List<String> drain() {
        List<String> out = List.copyOf(REASONS.get());
        REASONS.remove();
        return out;
    }
}
