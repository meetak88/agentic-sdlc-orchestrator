package org.sdlcagents.core.workspace;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.context.PolicyViolationException;
import org.sdlcagents.core.policy.PolicyEngine;
import org.sdlcagents.core.policy.PolicyFinding;
import org.sdlcagents.core.policy.Severity;

/**
 * The only way code reaches the workspace. An edit set is applied to a virtual
 * copy first and checked against policy (paths, content, dependencies, change
 * size). If anything blocks, nothing is written. A baseline snapshot is taken
 * before the first write of the run so the engine can roll back.
 */
public final class GuardedWriter {

    private final Workspace workspace;
    private final PolicyEngine policy;
    private final AuditLog audit;
    private final Path baselineDir;
    private final ChangeLog changeLog = new ChangeLog();
    private final Set<String> approvedPaths = new TreeSet<>();
    private final Set<String> approvedDependencies = new TreeSet<>();

    public GuardedWriter(Workspace workspace, PolicyEngine policy, AuditLog audit, Path baselineDir) {
        this.workspace = workspace;
        this.policy = policy;
        this.audit = audit;
        this.baselineDir = baselineDir;
    }

    public Workspace workspace() {
        return workspace;
    }

    public Path baselineDir() {
        return baselineDir;
    }

    public ChangeLog changeLog() {
        return changeLog;
    }

    /**
     * Puts the workspace back to the baseline and forgets the recorded changes, so a stage that
     * writes code can run again from the same starting point. Grants are kept. Does nothing if
     * nothing has been written yet.
     *
     * @return true if the workspace was restored
     */
    public synchronized boolean resetToBaseline() {
        if (!Files.exists(baselineDir)) {
            return false;
        }
        workspace.restore(baselineDir);
        changeLog.clear();
        return true;
    }

    /** Records that a human approved changes to these protected paths and these new dependencies. */
    public synchronized void grant(Set<String> paths, Set<String> dependencies, String approver) {
        approvedPaths.addAll(paths);
        approvedDependencies.addAll(dependencies);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("paths", new TreeSet<>(paths));
        data.put("dependencies", new TreeSet<>(dependencies));
        audit.record("change_grant", null, approver, data);
    }

    /**
     * Validates then applies one task's edits atomically.
     *
     * @return warnings (severity {@code warn}) that did not block the write
     * @throws PolicyViolationException if any finding blocks or needs an approval not yet granted
     */
    public synchronized List<PolicyFinding> apply(String task, List<Edit> edits) {
        Map<String, String> original = new TreeMap<>();
        Map<String, String> virtual = new TreeMap<>();
        List<PolicyFinding> findings = new ArrayList<>();
        for (Edit edit : edits) {
            List<PolicyFinding> pathFindings = policy.checkPath(edit.path());
            findings.addAll(pathFindings);
            if (!PolicyEngine.blocking(pathFindings).isEmpty()) {
                continue;
            }
            if (!virtual.containsKey(edit.path())) {
                String current = workspace.read(edit.path());
                original.put(edit.path(), current);
                virtual.put(edit.path(), current);
            }
            virtual.put(edit.path(), Workspace.compute(virtual.get(edit.path()), edit));
        }
        Map<String, Integer> projected = changeLog.changedLines();
        Map<String, LineDiff.Result> diffs = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : virtual.entrySet()) {
            String path = e.getKey();
            findings.addAll(policy.scanText(path, e.getValue()));
            if (path.equals("pom.xml") || path.endsWith("/pom.xml")) {
                findings.addAll(policy.checkDependencies(path, original.get(path), e.getValue(), approvedDependencies));
            }
            LineDiff.Result diff = LineDiff.diff(path, original.get(path), e.getValue());
            diffs.put(path, diff);
            int before = 0;
            if (projected.containsKey(path)) {
                before = projected.get(path);
            }
            projected.put(path, before + diff.changedLines());
        }
        findings.addAll(policy.checkChangeset(projected));

        List<PolicyFinding> rejected = new ArrayList<>();
        List<PolicyFinding> warnings = new ArrayList<>();
        for (PolicyFinding f : findings) {
            if (f.severity() == Severity.BLOCK) {
                rejected.add(f);
            } else if (f.severity() == Severity.APPROVAL && !isGranted(f)) {
                rejected.add(f);
            } else if (f.severity() == Severity.WARN) {
                warnings.add(f);
            }
        }
        if (!rejected.isEmpty()) {
            throw new PolicyViolationException(rejected);
        }

        if (!Files.exists(baselineDir)) {
            workspace.snapshot(baselineDir);
            audit.record("snapshot", null, "orchestrator", Map.of("kind", "baseline", "files", workspace.listFiles().size()));
        }
        for (Map.Entry<String, String> e : virtual.entrySet()) {
            workspace.write(e.getKey(), e.getValue());
            changeLog.add(e.getKey(), diffs.get(e.getKey()));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("task", task);
        data.put("files", new ArrayList<>(virtual.keySet()));
        data.put("warnings", warnings);
        audit.record("edits_applied", null, "orchestrator", data);
        return warnings;
    }

    /** Dependency findings already exclude granted dependencies (see checkDependencies); only paths remain. */
    private boolean isGranted(PolicyFinding f) {
        return !f.rule().equals("SUP-001") && approvedPaths.contains(f.path());
    }
}
