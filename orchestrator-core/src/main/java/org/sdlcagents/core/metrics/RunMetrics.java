package org.sdlcagents.core.metrics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Reliability metrics of one engine invocation: stage success rate, attempts,
 * retries, fallbacks, rollbacks, policy blocks, approvals, re-plans, reuse,
 * MTTR (first failure of a stage to its recovery) and stage / end-to-end latency.
 * Everything is also published to Micrometer under {@code sdlc.*} for Actuator.
 */
public final class RunMetrics {

    private final MeterRegistry registry;
    private final String scenario;
    private final long startedNanos = System.nanoTime();
    private Long finishedNanos;
    private final Map<String, Long> stageStart = new HashMap<>();
    private final Map<String, String> stageStatus = new LinkedHashMap<>();
    private final Map<String, Double> stageSeconds = new LinkedHashMap<>();
    private int attempts;
    private int failures;
    private int retries;
    private int fallbacks;
    private int rollbacks;
    private int policyBlocks;
    private int replans;
    private int feedbackLoops;
    private int reusedStages;
    private final Map<String, Integer> approvals = new TreeMap<>();
    private final Map<String, Long> openIncidents = new HashMap<>();
    private final List<Double> recoverySeconds = new ArrayList<>();

    public RunMetrics(MeterRegistry registry, String scenario) {
        this.registry = registry;
        this.scenario = scenario;
        approvals.put("approved", 0);
        approvals.put("denied", 0);
        approvals.put("pending", 0);
    }

    public synchronized void stageStarted(String stage) {
        stageStart.put(stage, System.nanoTime());
    }

    public synchronized void stageFinished(String stage, String status) {
        long now = System.nanoTime();
        long start = now;
        if (stageStart.containsKey(stage)) {
            start = stageStart.get(stage);
        }
        double seconds = round((now - start) / 1e9);
        stageStatus.put(stage, status);
        stageSeconds.put(stage, seconds);
        Timer.builder("sdlc.stage.latency")
                .tag("stage", stage).tag("status", status).tag("scenario", scenario)
                .register(registry).record(now - start, TimeUnit.NANOSECONDS);
    }

    public synchronized void attempt() {
        attempts++;
        count("sdlc.stage.attempts");
    }

    /** Counts a failure and starts the incident clock (first failure only) for MTTR. */
    public synchronized void failure(String stage) {
        failures++;
        count("sdlc.stage.failures");
        if (!openIncidents.containsKey(stage)) {
            openIncidents.put(stage, System.nanoTime());
        }
    }

    /** Closes the stage's incident, if one is open, and records time to recovery. */
    public synchronized void recovered(String stage) {
        if (!openIncidents.containsKey(stage)) {
            return;
        }
        long started = openIncidents.remove(stage);
        long nanos = System.nanoTime() - started;
        recoverySeconds.add(nanos / 1e9);
        Timer.builder("sdlc.mttr").tag("scenario", scenario).register(registry).record(nanos, TimeUnit.NANOSECONDS);
    }

    public synchronized void retry() {
        retries++;
        count("sdlc.retries");
    }

    public synchronized void fallback() {
        fallbacks++;
        count("sdlc.fallbacks");
    }

    public synchronized void rollback() {
        rollbacks++;
        count("sdlc.rollbacks");
    }

    public synchronized void policyBlock() {
        policyBlocks++;
        count("sdlc.policy.blocks");
    }

    public synchronized void replan() {
        replans++;
        count("sdlc.replans");
    }

    public synchronized void feedbackLoop() {
        feedbackLoops++;
        count("sdlc.feedback.loops");
    }

    public synchronized void reused() {
        reusedStages++;
        count("sdlc.stages.reused");
    }

    public synchronized void approval(String outcome) {
        String key = outcome.toLowerCase(Locale.ROOT);
        int before = 0;
        if (approvals.containsKey(key)) {
            before = approvals.get(key);
        }
        approvals.put(key, before + 1);
        registry.counter("sdlc.approvals", "outcome", key, "scenario", scenario).increment();
    }

    public synchronized void finished(String runStatus) {
        finishedNanos = System.nanoTime();
        Timer.builder("sdlc.workflow.latency").tag("status", runStatus).tag("scenario", scenario)
                .register(registry).record(finishedNanos - startedNanos, TimeUnit.NANOSECONDS);
        registry.counter("sdlc.workflow.runs", "status", runStatus, "scenario", scenario).increment();
    }

    public synchronized double stageSeconds(String stage) {
        if (stageSeconds.containsKey(stage)) {
            return stageSeconds.get(stage);
        }
        return 0.0;
    }

    public synchronized MetricsSummary summary() {
        long end = finishedNanos == null ? System.nanoTime() : finishedNanos;
        int executed = 0;
        int ok = 0;
        for (String status : stageStatus.values()) {
            if (status.equals("SUCCEEDED") || status.equals("FAILED")) {
                executed++;
                if (status.equals("SUCCEEDED")) {
                    ok++;
                }
            }
        }
        Double successRate = executed == 0 ? null : round((double) ok / executed);
        double retryRate = attempts == 0 ? 0.0 : round((double) retries / attempts);
        Double mttr = null;
        if (!recoverySeconds.isEmpty()) {
            double sum = 0;
            for (Double s : recoverySeconds) {
                sum += s;
            }
            mttr = round(sum / recoverySeconds.size());
        }
        return new MetricsSummary(round((end - startedNanos) / 1e9), executed, successRate, attempts, failures,
                retries, retryRate, fallbacks, rollbacks, policyBlocks, new TreeMap<>(approvals), replans,
                feedbackLoops, reusedStages, mttr, new ArrayList<>(new TreeSet<>(openIncidents.keySet())),
                new LinkedHashMap<>(stageSeconds));
    }

    private void count(String name) {
        registry.counter(name, "scenario", scenario).increment();
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
