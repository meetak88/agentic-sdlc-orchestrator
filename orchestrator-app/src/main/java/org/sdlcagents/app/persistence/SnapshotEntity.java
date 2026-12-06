package org.sdlcagents.app.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** Latest persisted WorkflowContext and stage records of a run, as one JSON document. */
@Entity
@Table(name = "workflow_snapshot")
public class SnapshotEntity {

    @Id
    private String runId;
    @Lob
    private String json;

    protected SnapshotEntity() {
    }

    public SnapshotEntity(String runId, String json) {
        this.runId = runId;
        this.json = json;
    }

    public String json() {
        return json;
    }
}
