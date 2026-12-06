package org.sdlcagents.core.audit;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.sdlcagents.core.json.CanonicalJson;

/**
 * Append-only, hash-chained audit log of one run. Each event carries the SHA-256
 * of the previous event, so editing or deleting an entry breaks the chain.
 * A resumed run continues the existing chain.
 */
public final class AuditLog {

    public static final String GENESIS = "0".repeat(64);

    private final String runId;
    private final AuditStore store;
    private long seq;
    private String prev;

    public AuditLog(String runId, AuditStore store) {
        this.runId = runId;
        this.store = store;
        Optional<AuditEvent> last = store.last(runId);
        if (last.isPresent()) {
            this.seq = last.get().seq();
            this.prev = last.get().hash();
        } else {
            this.seq = 0;
            this.prev = GENESIS;
        }
    }

    public String runId() {
        return runId;
    }

    public synchronized AuditEvent record(String type, String stage, String actor, Map<String, Object> data) {
        seq++;
        String ts = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        String dataJson = CanonicalJson.write(data == null ? Map.of() : data);
        String hash = digest(seq, ts, runId, type, stage, actor, dataJson, prev);
        AuditEvent event = new AuditEvent(seq, ts, runId, type, stage, actor, dataJson, prev, hash);
        store.append(event);
        prev = hash;
        return event;
    }

    public AuditEvent record(String type, String stage, Map<String, Object> data) {
        return record(type, stage, "orchestrator", data);
    }

    public List<AuditEvent> events() {
        return store.events(runId);
    }

    static String digest(long seq, String ts, String runId, String type, String stage, String actor,
                         String dataJson, String prevHash) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("seq", seq);
        body.put("ts", ts);
        body.put("run_id", runId);
        body.put("type", type);
        body.put("stage", stage);
        body.put("actor", actor);
        body.put("data", dataJson);
        body.put("prev_hash", prevHash);
        return CanonicalJson.sha256(CanonicalJson.write(body));
    }

    static String digest(AuditEvent e) {
        return digest(e.seq(), e.timestamp(), e.runId(), e.type(), e.stage(), e.actor(), e.dataJson(), e.prevHash());
    }
}
