package org.sdlcagents.core.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.context.TransientStageException;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;
import org.sdlcagents.core.workspace.Edit;
import org.sdlcagents.core.workspace.EditOp;

class StageResetTest {

    @TempDir
    Path dir;

    @Test
    void rerunOfAWritingStageUndoesOnlyItsOwnEarlierWrites() throws IOException {
        Harness h = new Harness(dir);
        StageGraph graph = new StageGraph();
        graph.add(StageDefinition.builder("implement", ctx -> {
            ctx.services().writer().apply("implement",
                    List.of(new Edit("code.txt", EditOp.CREATE, "from implement\n", null, "implement")));
            return Map.of("ok", true);
        }).build());
        graph.add(StageDefinition.builder("docs", ctx -> {
            ctx.services().writer().apply("docs", List.of(
                    new Edit("code.txt", EditOp.APPEND, "noted by docs", null, "docs"),
                    new Edit("notes.md", EditOp.CREATE, "notes\n", null, "docs")));
            if (h.call("docs") == 1) {
                throw new TransientStageException("fails after writing");
            }
            return Map.of("ok", true);
        }).dependsOn("implement").maxRetries(1).build());

        RunStatus status = h.run(graph, "requirement");

        assertEquals(RunStatus.COMPLETED, status);
        assertEquals(2, h.calls("docs"));
        assertEquals("from implement\nnoted by docs", Files.readString(h.workspaceDir().resolve("code.txt")));
        assertEquals("notes\n", Files.readString(h.workspaceDir().resolve("notes.md")));
        assertEquals(Set.of("code.txt", "notes.md"), h.ctx.services().writer().changeLog().changedLines().keySet());
    }

    @Test
    void aRerunOfImplementAlsoRerunsLaterStagesWhoseInputsLookUnchanged() throws IOException {
        Harness h = new Harness(dir);

        assertEquals(RunStatus.COMPLETED, h.run(writingGraph(h), "first requirement"));
        assertEquals(RunStatus.COMPLETED, h.run(writingGraph(h), "second requirement"));

        assertEquals(2, h.calls("implement"));
        assertEquals(2, h.calls("docs"), "implement produced the same output, but the reset removed what docs wrote");
        assertEquals("notes\n", Files.readString(h.workspaceDir().resolve("notes.md")));
        assertTrue(h.auditStore.events(Harness.RUN_ID).stream()
                .anyMatch(e -> e.type().equals("stage_invalidated") && "docs".equals(e.stage())));
    }

    private static StageGraph writingGraph(Harness h) {
        StageGraph graph = new StageGraph();
        graph.add(StageDefinition.builder("implement", ctx -> {
            h.call("implement");
            ctx.services().writer().apply("implement",
                    List.of(new Edit("code.txt", EditOp.CREATE, "same code\n", null, "implement")));
            return Map.of("ok", true);
        }).usesInputs(true).build());
        graph.add(StageDefinition.builder("docs", ctx -> {
            h.call("docs");
            ctx.services().writer().apply("docs", List.of(new Edit("notes.md", EditOp.CREATE, "notes\n", null, "docs")));
            return Map.of("ok", true);
        }).dependsOn("implement").build());
        return graph;
    }
}
