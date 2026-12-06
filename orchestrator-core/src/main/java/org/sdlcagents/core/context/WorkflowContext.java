package org.sdlcagents.core.context;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.sdlcagents.core.json.CanonicalJson;

/**
 * Shared state of one run: stage outputs, decision lineage, human answers,
 * feedback from failed downstream stages and runtime graph-change requests.
 * The engine persists a snapshot of it after every stage.
 */
public final class WorkflowContext {

    private final Object lock = new Object();
    private final String runId;
    private final String scenario;
    private final String requirement;
    private final Path runDir;
    private final WorkflowServices services;
    private final Map<String, String> answers = new TreeMap<>();
    private final Map<String, Map<String, Object>> outputs = new LinkedHashMap<>();
    private final List<DecisionRecord> decisions = new ArrayList<>();
    private final Map<String, List<String>> feedback = new TreeMap<>();
    private final List<StageInsertRequest> pendingInserts = new ArrayList<>();

    public WorkflowContext(String runId, String scenario, String requirement, Path runDir,
                           WorkflowServices services) {
        this.runId = runId;
        this.scenario = scenario;
        this.requirement = requirement;
        this.runDir = runDir;
        this.services = services;
    }

    public String runId() {
        return runId;
    }

    public String scenario() {
        return scenario;
    }

    public String requirement() {
        return requirement;
    }

    public Path runDir() {
        return runDir;
    }

    public WorkflowServices services() {
        return services;
    }

    // ---------------------------------------------------------------- inputs

    /** Run-level inputs that feed fingerprints: the requirement text and the human answers. */
    public Map<String, Object> inputs() {
        Map<String, Object> in = new TreeMap<>();
        in.put("requirement", requirement);
        in.put("answers", answers());
        return in;
    }

    public Map<String, String> answers() {
        synchronized (lock) {
            return new TreeMap<>(answers);
        }
    }

    public void putAnswers(Map<String, String> newAnswers) {
        synchronized (lock) {
            answers.putAll(newAnswers);
        }
    }

    // --------------------------------------------------------------- outputs

    public Map<String, Object> output(String stage) {
        synchronized (lock) {
            if (outputs.containsKey(stage)) {
                return outputs.get(stage);
            }
            return Map.of();
        }
    }

    public boolean hasOutput(String stage) {
        synchronized (lock) {
            return outputs.containsKey(stage);
        }
    }

    public void putOutput(String stage, Map<String, Object> output) {
        synchronized (lock) {
            outputs.put(stage, output);
        }
    }

    public void removeOutput(String stage) {
        synchronized (lock) {
            outputs.remove(stage);
        }
    }

    public Map<String, Map<String, Object>> outputs() {
        synchronized (lock) {
            return new LinkedHashMap<>(outputs);
        }
    }

    public void restoreOutputs(Map<String, Map<String, Object>> saved) {
        synchronized (lock) {
            outputs.clear();
            outputs.putAll(saved);
        }
    }

    // ------------------------------------------------------ decisions / lineage

    /** Records a decision and returns its id (e.g. {@code D-DES-2}). */
    public String decide(String stage, String decision, String reason, List<String> basedOn,
                         List<String> alternatives, String actor) {
        DecisionRecord record;
        synchronized (lock) {
            String prefix = stage.substring(0, Math.min(3, stage.length())).toUpperCase(Locale.ROOT);
            int n = 1;
            for (DecisionRecord d : decisions) {
                if (d.stage().equals(stage)) {
                    n++;
                }
            }
            String id = "D-" + prefix + "-" + n;
            record = new DecisionRecord(id, stage, decision, reason, basedOn, alternatives, actor,
                    Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
            decisions.removeIf(d -> d.id().equals(id));
            decisions.add(record);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("decision", record);
        services.audit().record("decision", stage, actor, data);
        return record.id();
    }

    public String decide(String stage, String decision, String reason, List<String> basedOn) {
        return decide(stage, decision, reason, basedOn, List.of(), "agent");
    }

    public List<String> decisionsFor(String stage) {
        List<String> ids = new ArrayList<>();
        synchronized (lock) {
            for (DecisionRecord d : decisions) {
                if (d.stage().equals(stage)) {
                    ids.add(d.id());
                }
            }
        }
        return ids;
    }

    public void forgetDecisions(String stage) {
        synchronized (lock) {
            decisions.removeIf(d -> d.stage().equals(stage));
        }
    }

    public List<DecisionRecord> decisions() {
        synchronized (lock) {
            return List.copyOf(decisions);
        }
    }

    public void restoreDecisions(List<DecisionRecord> saved) {
        synchronized (lock) {
            decisions.clear();
            decisions.addAll(saved);
        }
    }

    // -------------------------------------------------------- feedback loops

    /** Feedback for a stage that is being re-run because a downstream stage failed (e.g. test failures for implement). */
    public void addFeedback(String stage, String message) {
        synchronized (lock) {
            if (!feedback.containsKey(stage)) {
                feedback.put(stage, new ArrayList<>());
            }
            feedback.get(stage).add(message);
        }
    }

    public List<String> feedbackFor(String stage) {
        synchronized (lock) {
            if (feedback.containsKey(stage)) {
                return List.copyOf(feedback.get(stage));
            }
            return List.of();
        }
    }

    public Map<String, List<String>> feedback() {
        synchronized (lock) {
            Map<String, List<String>> copy = new TreeMap<>();
            for (Map.Entry<String, List<String>> e : feedback.entrySet()) {
                copy.put(e.getKey(), List.copyOf(e.getValue()));
            }
            return copy;
        }
    }

    public void restoreFeedback(Map<String, List<String>> saved) {
        synchronized (lock) {
            feedback.clear();
            for (Map.Entry<String, List<String>> e : saved.entrySet()) {
                feedback.put(e.getKey(), new ArrayList<>(e.getValue()));
            }
        }
    }

    // -------------------------------------------------- runtime graph changes

    public void requestStage(String name, List<String> after, List<String> before, String reason) {
        synchronized (lock) {
            pendingInserts.add(new StageInsertRequest(name, after, before, reason));
        }
    }

    public List<StageInsertRequest> takePendingInserts() {
        synchronized (lock) {
            List<StageInsertRequest> taken = List.copyOf(pendingInserts);
            pendingInserts.clear();
            return taken;
        }
    }

    // --------------------------------------------------------------- artifacts

    /** Writes a run artifact (not workspace code) under {@code <runDir>/artifacts} and returns its relative path. */
    public String writeArtifact(String name, Object content) {
        Path path = runDir.resolve("artifacts").resolve(name).normalize();
        if (!path.startsWith(runDir.resolve("artifacts"))) {
            throw new StageException("artifact name escapes the run directory: " + name);
        }
        String text;
        if (content instanceof String s) {
            text = s;
        } else {
            text = CanonicalJson.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(content);
        }
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return runDir.relativize(path).toString().replace('\\', '/');
    }
}
