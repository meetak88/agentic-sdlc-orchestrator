package org.sdlcagents.core.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Engine bookkeeping for one invocation: live stage statuses, records of this
 * invocation, records from earlier invocations ({@code prior}, for reuse), how
 * often each stage really ran, stop state and pending rollback requests.
 */
final class RunLedger {

    record RollbackRequest(String stage, String reason) {
    }

    private final Map<String, StageStatus> statuses = new LinkedHashMap<>();
    private final Map<String, StageRecord> records = new LinkedHashMap<>();
    private final Map<String, StageRecord> prior = new LinkedHashMap<>();
    private final Map<String, Integer> runs = new TreeMap<>();
    private final List<RollbackRequest> rollbackRequests = new ArrayList<>();
    private String stopReason;
    private boolean stopped;
    private boolean halted;

    synchronized void initPending(List<String> names) {
        for (String n : names) {
            statuses.put(n, StageStatus.PENDING);
        }
    }

    synchronized StageStatus status(String name) {
        if (statuses.containsKey(name)) {
            return statuses.get(name);
        }
        return StageStatus.PENDING;
    }

    synchronized void setStatus(String name, StageStatus status) {
        statuses.put(name, status);
    }

    synchronized Map<String, StageStatus> statuses() {
        return new LinkedHashMap<>(statuses);
    }

    synchronized void record(String name, StageRecord record) {
        records.put(name, record);
    }

    /** This invocation's record, else the prior one, else null. */
    synchronized StageRecord latest(String name) {
        if (records.containsKey(name)) {
            return records.get(name);
        }
        return prior.get(name);
    }

    synchronized StageRecord current(String name) {
        return records.get(name);
    }

    synchronized StageRecord prior(String name) {
        return prior.get(name);
    }

    synchronized void loadPrior(Map<String, StageRecord> saved) {
        prior.putAll(saved);
    }

    /** Marks work of an earlier invocation as discarded, so it is neither reused nor resumed. */
    synchronized boolean invalidatePrior(String name) {
        StageRecord record = prior.get(name);
        if (record == null || records.containsKey(name)
                || (record.status() != StageStatus.SUCCEEDED && record.status() != StageStatus.AWAITING_APPROVAL)) {
            return false;
        }
        prior.put(name, record.withStatus(StageStatus.ROLLED_BACK));
        return true;
    }

    synchronized void dropPrior(String name) {
        prior.remove(name);
    }

    /** Prior records overlaid with this invocation's records (what gets persisted). */
    synchronized Map<String, StageRecord> merged() {
        Map<String, StageRecord> all = new LinkedHashMap<>(prior);
        all.putAll(records);
        return all;
    }

    /** Forget everything about a stage so it runs again from scratch. */
    synchronized void reset(String name) {
        statuses.put(name, StageStatus.PENDING);
        records.remove(name);
        prior.remove(name);
    }

    synchronized void markRolledBack(String name) {
        if (records.containsKey(name) && records.get(name).status() == StageStatus.SUCCEEDED) {
            records.put(name, records.get(name).withStatus(StageStatus.ROLLED_BACK));
            statuses.put(name, StageStatus.ROLLED_BACK);
        }
        prior.remove(name);
    }

    synchronized void countRun(String name) {
        int before = 0;
        if (runs.containsKey(name)) {
            before = runs.get(name);
        }
        runs.put(name, before + 1);
    }

    synchronized int runs(String name) {
        if (runs.containsKey(name)) {
            return runs.get(name);
        }
        return 0;
    }

    synchronized Map<String, Integer> runs() {
        return new TreeMap<>(runs);
    }

    synchronized void loadRuns(Map<String, Integer> saved) {
        runs.putAll(saved);
    }

    /** Returns true if this call stopped the run (first stop wins). */
    synchronized boolean stop(String reason, boolean byKillSwitch) {
        if (stopped) {
            return false;
        }
        stopped = true;
        stopReason = reason;
        halted = byKillSwitch;
        return true;
    }

    synchronized boolean stopped() {
        return stopped;
    }

    synchronized boolean halted() {
        return halted;
    }

    synchronized String stopReason() {
        return stopReason;
    }

    synchronized void requestRollback(String stage, String reason) {
        rollbackRequests.add(new RollbackRequest(stage, reason));
    }

    synchronized List<RollbackRequest> takeRollbackRequests() {
        List<RollbackRequest> taken = List.copyOf(rollbackRequests);
        rollbackRequests.clear();
        return taken;
    }
}
