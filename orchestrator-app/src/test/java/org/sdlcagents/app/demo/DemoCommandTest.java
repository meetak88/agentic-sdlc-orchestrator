package org.sdlcagents.app.demo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DemoCommandTest {

    @Test
    void parsesSeparateAndJoinedArguments() {
        String[] joined = DemoCommand.normalise(new String[] {"demo greenfield --auto-approve"});
        assertArrayEquals(new String[] {"demo", "greenfield", "--auto-approve"}, joined);
        assertEquals(new DemoCommand("greenfield", true, false, false, null), DemoCommand.parse(joined).orElseThrow());
        assertEquals(new DemoCommand("ambiguous", false, false, false, null),
                DemoCommand.parse(new String[] {"demo", "ambiguous", "--server.port=0"}).orElseThrow());
    }

    @Test
    void withoutDemoTheApplicationIsAServer() {
        assertTrue(DemoCommand.parse(new String[] {"--server.port=0"}).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DemoCommand.parse(new String[] {"demo"}));
    }

    @Test
    void parsesReplanAndFaultFlags() {
        assertEquals(new DemoCommand("ambiguous", true, true, true, null),
                DemoCommand.parse(DemoCommand.normalise(new String[] {"demo ambiguous --auto-approve --replan"}))
                        .orElseThrow());
        DemoCommand drill = new DemoCommand("brownfield", true, false, false, "bad-patch");
        assertEquals(drill, DemoCommand.parse(
                new String[] {"demo", "brownfield", "--auto-approve", "--fault", "bad-patch"}).orElseThrow());
        assertEquals(drill, DemoCommand.parse(
                new String[] {"demo", "brownfield", "--auto-approve", "--fault=bad-patch"}).orElseThrow());
    }

    @Test
    void scriptedStepsAndDrillsNeedAutoApproveAndTheRightScenario() {
        assertThrows(IllegalArgumentException.class,
                () -> DemoCommand.parse(new String[] {"demo", "ambiguous", "--replan"}));
        assertThrows(IllegalArgumentException.class,
                () -> DemoCommand.parse(new String[] {"demo", "greenfield", "--auto-approve", "--fault=bad-patch"}));
        assertThrows(IllegalArgumentException.class,
                () -> DemoCommand.parse(new String[] {"demo", "brownfield", "--auto-approve", "--fault"}));
    }
}
