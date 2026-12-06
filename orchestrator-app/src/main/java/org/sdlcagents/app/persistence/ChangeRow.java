package org.sdlcagents.app.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import org.sdlcagents.core.workspace.ChangeEntry;

@Entity
@Table(name = "change_entry")
public class ChangeRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String runId;
    private String stage;
    @Column(length = 1000)
    private String path;
    @Lob
    private String beforeText;
    @Lob
    private String diff;
    private int changedLines;

    protected ChangeRow() {
    }

    public ChangeRow(String runId, ChangeEntry e) {
        this.runId = runId;
        this.stage = e.stage();
        this.path = e.path();
        this.beforeText = e.before();
        this.diff = e.diff();
        this.changedLines = e.changedLines();
    }

    public ChangeEntry toEntry() {
        return new ChangeEntry(stage, path, beforeText, diff, changedLines);
    }
}
