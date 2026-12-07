package org.sdlcagents.app.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** What is needed to rebuild the context of a run after a restart. */
@Entity
@Table(name = "workflow_run")
public class RunEntity {

    @Id
    private String runId;
    private String scenario;
    @Lob
    private String requirement;
    @Column(length = 1000)
    private String runDir;
    private boolean autoApprove;
    @Column(length = 1000)
    private String haltReason;

    protected RunEntity() {
    }

    public RunEntity(String runId, String scenario, String requirement, String runDir, boolean autoApprove) {
        this.runId = runId;
        this.scenario = scenario;
        this.requirement = requirement;
        this.runDir = runDir;
        this.autoApprove = autoApprove;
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

    public String runDir() {
        return runDir;
    }

    public boolean autoApprove() {
        return autoApprove;
    }

    /** Non-null while an operator halt is in force; kept so it survives a restart. */
    public String haltReason() {
        return haltReason;
    }

    public void halt(String reason) {
        this.haltReason = reason;
    }
}
