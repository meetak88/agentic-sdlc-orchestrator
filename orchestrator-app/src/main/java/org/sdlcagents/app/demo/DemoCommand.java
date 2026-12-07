package org.sdlcagents.app.demo;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Parses {@code demo <scenario> [--auto-approve] [--approve-clarify] [--replan] [--fault <name>]}.
 *
 * @param approveClarify script the product owner's approval of the assumed defaults (ambiguous only)
 * @param replan         then resume with the revised answers (ambiguous only; implies approveClarify)
 * @param fault          id of the fault drill to inject, or null
 */
public record DemoCommand(String scenario, boolean autoApprove, boolean approveClarify, boolean replan, String fault) {

    public static final String AUTO_APPROVE = "--auto-approve";
    private static final String APPROVE_CLARIFY = "--approve-clarify";
    private static final String REPLAN = "--replan";
    private static final String FAULT = "--fault";
    private static final String USAGE = "usage: demo <greenfield|brownfield|ambiguous> [" + AUTO_APPROVE + "]"
            + " | demo ambiguous " + AUTO_APPROVE + " [" + APPROVE_CLARIFY + "] [" + REPLAN + "]"
            + " | demo brownfield " + AUTO_APPROVE + " " + FAULT + " <name>";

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
        boolean approveClarify = false;
        boolean replan = false;
        String fault = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals(AUTO_APPROVE)) {
                autoApprove = true;
            } else if (args[i].equals(APPROVE_CLARIFY)) {
                approveClarify = true;
            } else if (args[i].equals(REPLAN)) {
                replan = true;
                approveClarify = true;
            } else if (args[i].startsWith(FAULT + "=")) {
                fault = args[i].substring(FAULT.length() + 1);
            } else if (args[i].equals(FAULT)) {
                if (i + 1 == args.length) {
                    throw new IllegalArgumentException(USAGE);
                }
                i++;
                fault = args[i];
            } else if (!args[i].startsWith("--")) {
                words.add(args[i]);
            }
        }
        if (words.isEmpty() || !words.get(0).equals("demo")) {
            return Optional.empty();
        }
        if (words.size() != 2) {
            throw new IllegalArgumentException(USAGE);
        }
        String scenario = words.get(1);
        if (approveClarify && !(scenario.equals("ambiguous") && autoApprove)) {
            throw new IllegalArgumentException(USAGE);
        }
        if (fault != null && !(scenario.equals("brownfield") && autoApprove)) {
            throw new IllegalArgumentException(USAGE);
        }
        return Optional.of(new DemoCommand(scenario, autoApprove, approveClarify, replan, fault));
    }
}
