package org.sdlcagents.core.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class TaskDagTest {

    @Test
    void tasksTouchingTheSameFileAreSerialised() {
        TaskSchedule s = TaskDag.schedule(List.of(
                new PlanTask("T1", "entity", List.of(), List.of("Link.java")),
                new PlanTask("T2", "service", List.of(), List.of("Link.java", "LinkService.java")),
                new PlanTask("T3", "docs", List.of(), List.of("README.md"))));
        assertEquals(1, s.implicitDependencies().size());
        assertEquals("T2", s.implicitDependencies().get(0).task());
        assertEquals("T1", s.implicitDependencies().get(0).waitsFor());
        assertEquals(List.of(List.of("T1", "T3"), List.of("T2")), s.waves());
    }

    @Test
    void alreadyOrderedTasksGetNoExtraEdge() {
        TaskSchedule s = TaskDag.schedule(List.of(
                new PlanTask("T1", "a", List.of(), List.of("A.java")),
                new PlanTask("T2", "b", List.of("T1"), List.of("A.java"))));
        assertEquals(0, s.implicitDependencies().size());
    }

    @Test
    void unknownTaskDependencyIsRejected() {
        assertThrows(GraphException.class, () -> TaskDag.schedule(List.of(
                new PlanTask("T1", "a", List.of("T9"), List.of()))));
    }
}
