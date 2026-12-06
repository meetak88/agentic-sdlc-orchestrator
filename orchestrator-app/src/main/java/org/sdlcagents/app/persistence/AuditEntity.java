package org.sdlcagents.app.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import org.sdlcagents.core.audit.AuditEvent;

/** One audit row. Column names avoid SQL keywords. */
@Entity
@Table(name = "audit_event", uniqueConstraints = @UniqueConstraint(columnNames = {"run_id", "seq_no"}))
public class AuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "run_id", nullable = false)
    private String runId;
    @Column(name = "seq_no", nullable = false)
    private long seq;
    @Column(name = "ts")
    private String timestamp;
    @Column(name = "event_type")
    private String type;
    private String stage;
    private String actor;
    @Lob
    private String dataJson;
    private String prevHash;
    private String hash;

    protected AuditEntity() {
    }

    public AuditEntity(AuditEvent e) {
        this.runId = e.runId();
        this.seq = e.seq();
        this.timestamp = e.timestamp();
        this.type = e.type();
        this.stage = e.stage();
        this.actor = e.actor();
        this.dataJson = e.dataJson();
        this.prevHash = e.prevHash();
        this.hash = e.hash();
    }

    public AuditEvent toEvent() {
        return new AuditEvent(seq, timestamp, runId, type, stage, actor, dataJson, prevHash, hash);
    }
}
