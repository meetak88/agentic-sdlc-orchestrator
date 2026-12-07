package org.sdlcagents.app.demo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Parses {@code demo <scenario> [--auto-approve]} from the application arguments. */
public record DemoCommand(String scenario, boolean autoApprove) {

    public static final String AUTO_APPROVE = "--auto-approve";

    /**
     * {@code spring-boot.run.arguments="demo greenfield --auto-approve"} can arrive as one argument;
     * split it so both forms work.
     */
    public static String[] normalise(String[] args) {
        List<String> out = new ArrayList<>();
        for (String arg : args) {
            if (arg.equals("demo") || arg.startsWith("demo ")) {
                for (String part : arg.split("\\s+")) {
                    out.add(part);
                }
            } else {
                out.add(arg);
            }
        }
        return out.toArray(new String[0]);
    }

    public static Optional<DemoCommand> parse(String[] args) {
        List<String> words = new ArrayList<>();
        boolean autoApprove = false;
        for (String arg : args) {
            if (arg.equals(AUTO_APPROVE)) {
                autoApprove = true;
            } else if (!arg.startsWith("--")) {
                words.add(arg);
            }
        }
        if (words.isEmpty() || !words.get(0).equals("demo")) {
            return Optional.empty();
        }
        if (words.size() != 2) {
            throw new IllegalArgumentException("usage: demo <greenfield|brownfield|ambiguous> [" + AUTO_APPROVE + "]");
        }
        return Optional.of(new DemoCommand(words.get(1), autoApprove));
    }
}
