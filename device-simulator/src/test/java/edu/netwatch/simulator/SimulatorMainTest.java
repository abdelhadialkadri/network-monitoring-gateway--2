package edu.netwatch.simulator;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulatorMainTest {

    @Test
    void parsesPositionalArgumentsAndSilentList() {
        SimulatorMain.Options options = SimulatorMain.parseOptions(
                new String[]{"50", "1", "https://localhost/", "60", "--silent", "NODE-003, NODE-007"});

        assertEquals(50, options.devices());
        assertEquals(1, options.rate());
        assertEquals("https://localhost/", options.url());
        assertEquals(60, options.durationSeconds());
        assertEquals(Set.of("NODE-003", "NODE-007"), options.silentIds());
        assertFalse(options.help());
    }

    @Test
    void parsesNamedArgumentsIncludingEqualsForm() {
        SimulatorMain.Options options = SimulatorMain.parseOptions(
                new String[]{"--devices=200", "--rate", "1", "--url=https://localhost:8443", "--duration=45"});

        assertEquals(200, options.devices());
        assertEquals(1, options.rate());
        assertEquals("https://localhost:8443", options.url());
        assertEquals(45, options.durationSeconds());
        assertTrue(options.silentIds().isEmpty());
    }

    @Test
    void durationDefaultsToRunUntilStopped() {
        SimulatorMain.Options options = SimulatorMain.parseOptions(
                new String[]{"--devices", "10", "--rate", "1", "--url", "http://localhost"});
        assertEquals(0, options.durationSeconds());
    }

    @Test
    void helpFlagDoesNotRequireArguments() {
        assertTrue(SimulatorMain.parseOptions(new String[]{"--help"}).help());
        assertTrue(SimulatorMain.parseOptions(new String[]{"-h"}).help());
    }

    @Test
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> SimulatorMain.parseOptions(new String[]{}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"0", "1", "https://localhost"}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"10", "0", "https://localhost"}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"10", "1", "ftp://localhost"}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"10", "1", "https://localhost", "-5"}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"10", "1", "https://localhost", "60", "extra"}));
        assertThrows(IllegalArgumentException.class,
                () -> SimulatorMain.parseOptions(new String[]{"10", "1", "https://localhost", "--bogus", "x"}));
    }
}
