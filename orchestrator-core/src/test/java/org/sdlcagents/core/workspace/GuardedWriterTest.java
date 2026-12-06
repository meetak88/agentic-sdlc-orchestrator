package org.sdlcagents.core.workspace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sdlcagents.core.audit.AuditLog;
import org.sdlcagents.core.audit.InMemoryAuditStore;
import org.sdlcagents.core.context.PolicyViolationException;
import org.sdlcagents.core.policy.PolicyEngine;

/** Governance 6: policy is checked before any file is written; a rejected edit set writes nothing. */
class GuardedWriterTest {

    @TempDir
    Path tmp;

    private Workspace ws;
    private GuardedWriter writer;
    private Path baseline;

    @BeforeEach
    void setUp() throws Exception {
        ws = new Workspace(tmp.resolve("ws"));
        Files.createDirectories(ws.root());
        Files.writeString(ws.root().resolve("pom.xml"),
                "<project><dependencies>" + dep("org.springframework.boot", "spring-boot-starter-web")
                        + "</dependencies></project>\n");
        baseline = tmp.resolve("snapshots/baseline");
        PolicyEngine policy = PolicyEngine.load(Path.of("..", "policy", "policy.json"));
        writer = new GuardedWriter(ws, policy, new AuditLog("r1", new InMemoryAuditStore()), baseline);
    }

    private static String dep(String g, String a) {
        return "<dependency><groupId>" + g + "</groupId><artifactId>" + a + "</artifactId></dependency>";
    }

    @Test
    void secretInOneFileRejectsTheWholeEditSet() {
        PolicyViolationException e = assertThrows(PolicyViolationException.class, () -> writer.apply("T1", List.of(
                Edit.create("src/main/java/Ok.java", "class Ok {}", "T1"),
                Edit.create("src/main/resources/app.properties", "password = \"hunter2hunter2hunter2\"", "T1"))));
        assertEquals("SEC-001", e.findings().get(0).rule());
        assertFalse(Files.exists(ws.root().resolve("src/main/java/Ok.java")), "nothing written");
        assertFalse(Files.exists(baseline), "no snapshot needed when nothing is written");
    }

    @Test
    void writesOutsideTheWorkspaceOrToForbiddenPathsAreRejected() {
        assertThrows(PolicyViolationException.class,
                () -> writer.apply("T1", List.of(Edit.create("../escape.txt", "x", "T1"))));
        assertThrows(PolicyViolationException.class,
                () -> writer.apply("T1", List.of(Edit.create(".github/workflows/ci.yml", "x", "T1"))));
        assertFalse(Files.exists(tmp.resolve("escape.txt")));
    }

    @Test
    void protectedPathIsWrittenOnlyAfterAGrant() {
        List<Edit> edits = List.of(Edit.create("shortener/storage.py", "# storage", "T1"));
        PolicyViolationException e = assertThrows(PolicyViolationException.class, () -> writer.apply("T1", edits));
        assertEquals("CHG-003", e.findings().get(0).rule());

        writer.grant(Set.of("shortener/storage.py"), Set.of(), "tech-lead");
        writer.apply("T1", edits);
        assertTrue(Files.exists(ws.root().resolve("shortener/storage.py")));
    }

    @Test
    void newDependencyNeedsBothThePomGrantAndTheDependencyGrant() {
        List<Edit> edits = List.of(Edit.replace("pom.xml", "</dependencies>",
                dep("com.example", "left-pad") + "</dependencies>", "T2"));
        PolicyViolationException e = assertThrows(PolicyViolationException.class, () -> writer.apply("T2", edits));
        assertEquals(List.of("CHG-003", "SUP-001"), e.findings().stream().map(f -> f.rule()).toList());

        writer.grant(Set.of(), Set.of("com.example:left-pad"), "tech-lead");
        e = assertThrows(PolicyViolationException.class, () -> writer.apply("T2", edits));
        assertEquals(List.of("CHG-003"), e.findings().stream().map(f -> f.rule()).toList(),
                "pom.xml is a protected path in its own right");
        assertFalse(ws.read("pom.xml").contains("left-pad"));

        writer.grant(Set.of("pom.xml"), Set.of(), "tech-lead");
        writer.apply("T2", edits);
        assertTrue(ws.read("pom.xml").contains("left-pad"));
    }

    @Test
    void baselineSnapshotIsTakenBeforeTheFirstWriteAndRestoreUndoesIt() {
        writer.apply("T1", List.of(Edit.create("src/main/java/A.java", "class A {}", "T1")));
        assertTrue(Files.exists(baseline.resolve("pom.xml")));
        assertFalse(Files.exists(baseline.resolve("src/main/java/A.java")));
        assertEquals(1, writer.changeLog().changedLines().get("src/main/java/A.java"));

        ws.restore(baseline);
        assertFalse(Files.exists(ws.root().resolve("src/main/java/A.java")));
        assertTrue(Files.exists(ws.root().resolve("pom.xml")));
    }

    @Test
    void editsMustFitTheCurrentFile() {
        assertThrows(EditConflictException.class, () -> Workspace.compute("x", Edit.create("a", "y", "")));
        assertThrows(EditConflictException.class, () -> Workspace.compute(null, Edit.append("a", "y", "")));
        assertThrows(EditConflictException.class, () -> Workspace.compute("aa", Edit.replace("a", "a", "b", "")));
        assertEquals("xbz", Workspace.compute("xyz", Edit.replace("a", "y", "b", "")));
    }
}
