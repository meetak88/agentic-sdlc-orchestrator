package org.sdlcagents.agents.requirements;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic check for vague words, run before the model so it cannot be talked out of it. */
public final class AmbiguityLint {

    private static final Pattern WORD = Pattern.compile("[a-z][a-z\\-]*");
    private static final Map<String, String> VAGUE = new LinkedHashMap<>();

    static {
        VAGUE.put("faster", "Which operation must be faster and what is the target?");
        VAGUE.put("fast", "What latency or throughput target defines 'fast'?");
        VAGUE.put("safer", "Which threats does 'safer' cover?");
        VAGUE.put("secure", "Which threats and which compliance controls are in scope?");
        VAGUE.put("better", "Better by which measurable criterion?");
        VAGUE.put("improve", "What is the baseline and the measurable target?");
        VAGUE.put("scalable", "What load must be supported?");
        VAGUE.put("robust", "Which failure modes must be handled?");
        VAGUE.put("user-friendly", "Which user journey and which usability criterion?");
        VAGUE.put("optimize", "Optimise for what: latency, cost, storage?");
        VAGUE.put("soon", "What is the deadline?");
        VAGUE.put("etc", "The list is open-ended: what exactly is in scope?");
    }

    private AmbiguityLint() {
    }

    /** One line per finding: {@code term: clarifying question}. */
    public static List<String> findings(String requirement) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = WORD.matcher(requirement.toLowerCase(Locale.ROOT));
        while (m.find()) {
            if (VAGUE.containsKey(m.group())) {
                found.add(m.group() + ": " + VAGUE.get(m.group()));
            }
        }
        if (!requirement.matches("(?s).*\\d.*")) {
            found.add("(no measurable target): what are the acceptance targets?");
        }
        return new ArrayList<>(found);
    }
}
