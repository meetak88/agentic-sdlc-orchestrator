package org.sdlcagents.core.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable description of one SDLC stage: its agent, declared dependencies,
 * gates, optional human approval, failure handling and fingerprint inputs.
 * Dependencies can change at runtime (stage insertion), so the live edges are
 * kept by {@link StageGraph}, not here.
 */
public final class StageDefinition {

    private final String name;
    private final String description;
    private final StageAgent agent;
    private final List<String> dependsOn;
    private final List<Gate> entryGates;
    private final List<Gate> exitGates;
    private final ApprovalRule approval;
    private final StageCondition condition;
    private final int maxRetries;
    private final boolean retryOnGateFailure;
    private final StageAgent fallback;
    private final boolean rollbackOnFailure;
    private final boolean usesInputs;
    private final FingerprintExtra fingerprintExtra;
    private final String version;
    private final String feedbackTarget;
    private final int maxFeedbackRuns;

    private StageDefinition(Builder b) {
        this.name = Objects.requireNonNull(b.name, "name");
        this.description = b.description;
        this.agent = Objects.requireNonNull(b.agent, "agent");
        this.dependsOn = List.copyOf(b.dependsOn);
        this.entryGates = List.copyOf(b.entryGates);
        this.exitGates = List.copyOf(b.exitGates);
        this.approval = b.approval;
        this.condition = b.condition;
        this.maxRetries = b.maxRetries;
        this.retryOnGateFailure = b.retryOnGateFailure;
        this.fallback = b.fallback;
        this.rollbackOnFailure = b.rollbackOnFailure;
        this.usesInputs = b.usesInputs;
        this.fingerprintExtra = b.fingerprintExtra;
        this.version = b.version;
        this.feedbackTarget = b.feedbackTarget;
        this.maxFeedbackRuns = b.maxFeedbackRuns;
    }

    public static Builder builder(String name, StageAgent agent) {
        return new Builder(name, agent);
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public StageAgent agent() {
        return agent;
    }

    public List<String> dependsOn() {
        return dependsOn;
    }

    public List<Gate> entryGates() {
        return entryGates;
    }

    public List<Gate> exitGates() {
        return exitGates;
    }

    /** May be null: no approval needed. */
    public ApprovalRule approval() {
        return approval;
    }

    /** May be null: always runs. */
    public StageCondition condition() {
        return condition;
    }

    public int maxRetries() {
        return maxRetries;
    }

    public boolean retryOnGateFailure() {
        return retryOnGateFailure;
    }

    /** May be null: no fallback agent. */
    public StageAgent fallback() {
        return fallback;
    }

    public boolean rollbackOnFailure() {
        return rollbackOnFailure;
    }

    public boolean usesInputs() {
        return usesInputs;
    }

    /** May be null. */
    public FingerprintExtra fingerprintExtra() {
        return fingerprintExtra;
    }

    public String version() {
        return version;
    }

    /** Stage to loop back to when this stage fails (e.g. tests -> implement); null for none. */
    public String feedbackTarget() {
        return feedbackTarget;
    }

    /** How many times the feedback target may run in total before the loop gives up. */
    public int maxFeedbackRuns() {
        return maxFeedbackRuns;
    }

    public static final class Builder {
        private final String name;
        private final StageAgent agent;
        private String description = "";
        private final List<String> dependsOn = new ArrayList<>();
        private final List<Gate> entryGates = new ArrayList<>();
        private final List<Gate> exitGates = new ArrayList<>();
        private ApprovalRule approval;
        private StageCondition condition;
        private int maxRetries = 1;
        private boolean retryOnGateFailure;
        private StageAgent fallback;
        private boolean rollbackOnFailure;
        private boolean usesInputs;
        private FingerprintExtra fingerprintExtra;
        private String version = "1";
        private String feedbackTarget;
        private int maxFeedbackRuns;

        private Builder(String name, StageAgent agent) {
            this.name = name;
            this.agent = agent;
        }

        public Builder description(String value) {
            this.description = value;
            return this;
        }

        public Builder dependsOn(String... stages) {
            this.dependsOn.addAll(List.of(stages));
            return this;
        }

        public Builder entryGate(String gateName, GateCheck check) {
            this.entryGates.add(new Gate(gateName, check));
            return this;
        }

        public Builder exitGate(String gateName, GateCheck check) {
            this.exitGates.add(new Gate(gateName, check));
            return this;
        }

        public Builder approval(ApprovalRule rule) {
            this.approval = rule;
            return this;
        }

        public Builder condition(StageCondition value) {
            this.condition = value;
            return this;
        }

        public Builder maxRetries(int value) {
            if (value < 0) {
                throw new IllegalArgumentException("maxRetries must be >= 0");
            }
            this.maxRetries = value;
            return this;
        }

        public Builder retryOnGateFailure(boolean value) {
            this.retryOnGateFailure = value;
            return this;
        }

        public Builder fallback(StageAgent value) {
            this.fallback = value;
            return this;
        }

        public Builder rollbackOnFailure(boolean value) {
            this.rollbackOnFailure = value;
            return this;
        }

        public Builder usesInputs(boolean value) {
            this.usesInputs = value;
            return this;
        }

        public Builder fingerprintExtra(FingerprintExtra value) {
            this.fingerprintExtra = value;
            return this;
        }

        public Builder version(String value) {
            this.version = value;
            return this;
        }

        /** On failure, loop back to {@code target} until it has run {@code maxRuns} times in total. */
        public Builder feedbackTo(String target, int maxRuns) {
            if (maxRuns < 1) {
                throw new IllegalArgumentException("maxRuns must be >= 1");
            }
            this.feedbackTarget = target;
            this.maxFeedbackRuns = maxRuns;
            return this;
        }

        public StageDefinition build() {
            return new StageDefinition(this);
        }
    }
}
