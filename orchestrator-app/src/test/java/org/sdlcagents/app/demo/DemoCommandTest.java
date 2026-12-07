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
        assertEquals(new DemoCommand("greenfield", true), DemoCommand.parse(joined).orElseThrow());
        assertEquals(new DemoCommand("ambiguous", false),
                DemoCommand.parse(new String[] {"demo", "ambiguous", "--server.port=0"}).orElseThrow());
    }

    @Test
    void withoutDemoTheApplicationIsAServer() {
        assertTrue(DemoCommand.parse(new String[] {"--server.port=0"}).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DemoCommand.parse(new String[] {"demo"}));
    }
}
