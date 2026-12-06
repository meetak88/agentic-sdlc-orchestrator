package org.sdlcagents.agents.implementation;

import java.util.ArrayList;
import java.util.List;

import org.sdlcagents.agents.support.Outputs;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.workspace.Edit;
import org.sdlcagents.core.workspace.EditOp;

/** File edits proposed by a model. They are data: only the guarded writer applies them. */
public record EditSet(String notes, List<ProposedEdit> edits) {

    public EditSet {
        edits = Outputs.copy(edits);
    }

    public record ProposedEdit(String path, EditOp op, String content, String find) {
    }

    /** Converts to workspace edits, rejecting any path the approved plan does not give this stage. */
    public List<Edit> toEdits(String task, List<String> allowedPaths) {
        List<Edit> out = new ArrayList<>();
        for (ProposedEdit e : edits) {
            if (!allowedPaths.contains(e.path())) {
                throw new TransientStageException(task + " proposed a file outside the approved plan: " + e.path());
            }
            try {
                out.add(new Edit(e.path(), e.op(), e.content(), e.find(), task));
            } catch (RuntimeException ex) {
                throw new TransientStageException("invalid edit for " + e.path() + ": " + ex.getMessage(), ex);
            }
        }
        return out;
    }
}
