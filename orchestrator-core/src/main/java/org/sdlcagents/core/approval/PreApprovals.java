package org.sdlcagents.core.approval;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.sdlcagents.core.json.CanonicalJson;

/**
 * Loads standing approvals (e.g. {@code policy/approvals.demo.json}) keyed by checkpoint.
 * Keys starting with {@code _} are comments. The evidence hash is left empty: a standing
 * approval is recorded against the evidence of the run it is applied to.
 */
public final class PreApprovals {

    private PreApprovals() {
    }

    public static Map<String, ApprovalRecord> load(Path path) {
        try {
            return fromJson(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, ApprovalRecord> fromJson(String json) {
        Map<String, Object> data = CanonicalJson.mapper().readValue(json, Map.class);
        Map<String, ApprovalRecord> out = new TreeMap<>();
        for (Map.Entry<String, Object> e : data.entrySet()) {
            if (e.getKey().startsWith("_")) {
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) e.getValue();
            ApprovalDecision decision = ApprovalDecision.valueOf(
                    String.valueOf(entry.get("decision")).toUpperCase(Locale.ROOT));
            if (decision == ApprovalDecision.PENDING) {
                throw new IllegalArgumentException("standing approval for " + e.getKey() + " must be APPROVED or DENIED");
            }
            String approver = (String) entry.get("approver");
            if (approver == null || approver.isBlank()) {
                throw new IllegalArgumentException("standing approval for " + e.getKey() + " needs a named approver");
            }
            String note = entry.containsKey("note") ? String.valueOf(entry.get("note")) : "";
            out.put(e.getKey(), new ApprovalRecord(e.getKey(), decision, approver, note, "", "", true));
        }
        return out;
    }
}
