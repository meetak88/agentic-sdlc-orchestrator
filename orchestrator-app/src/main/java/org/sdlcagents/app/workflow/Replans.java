package org.sdlcagents.app.workflow;

import java.util.ArrayList;
import java.util.List;

import org.sdlcagents.core.audit.AuditEvent;

/** What each resume of a run did with each stage, read from the audit log. */
public final class Replans {

    /** {@code invocation} counts from 1, the start of the run. */
    public record Invocation(int invocation, List<String> reused, List<String> rerun, List<String> skipped) {
    }

    private Replans() {
    }

    /** One entry per resume, oldest first. */
    public static List<Invocation> of(List<AuditEvent> events) {
        List<Invocation> out = new ArrayList<>();
        Invocation current = null;
        int number = 0;
        for (AuditEvent event : events) {
            if (event.type().equals("run_started") || event.type().equals("run_resumed")) {
                number++;
                current = null;
                if (number > 1) {
                    current = new Invocation(number, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
                    out.add(current);
                }
            } else if (current != null && event.type().equals("stage_reused")) {
                current.reused().add(event.stage());
            } else if (current != null && event.type().equals("stage_started")
                    && !current.rerun().contains(event.stage())) {
                current.rerun().add(event.stage());
            } else if (current != null && event.type().equals("stage_skipped")) {
                current.skipped().add(event.stage());
            }
        }
        return out;
    }
}
