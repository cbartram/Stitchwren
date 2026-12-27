// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class RememberedMachineTest {
    private static final String PRINT = "a".repeat(64);

    @Test
    void canOnlyBeAtAnAddressOfTheHomeNetwork() {
        assertDoesNotThrow(() -> machine("10.0.0.2", "S1"));
        for (String address : List.of("8.8.8.8", "example.com", "127.0.0.1", "0.0.0.0", "10.1", "010.0.0.999")) {
            assertThrows(IllegalArgumentException.class, () -> machine(address, "S1"), address);
        }
    }

    @Test
    void keepsOneFormOfAnAddress() {
        assertEquals("192.168.1.60", machine("192.168.001.060", "S1").address());
    }

    @Test
    void knowsItselfBySerialNumberAndCertificate() {
        RememberedMachine machine = machine("192.168.1.5", "S1234567");

        assertTrue(machine.proves(found("192.168.1.99", "S1234567", PRINT)));
        assertFalse(machine.proves(found("192.168.1.99", "S1234567", "b".repeat(64))));
        assertTrue(machine.saysItIs(found("192.168.1.99", "S1234567", "b".repeat(64))));
        assertFalse(machine.saysItIs(found("192.168.1.5", "S2", PRINT)));
        assertFalse(machine.toString().contains("S1234567"));
        assertFalse(found("192.168.1.5", "S1234567", PRINT).toString().contains("S1234567"));
    }

    @Test
    void withoutASerialNumberItStaysAtItsAddress() {
        RememberedMachine machine = machine("192.168.1.5", "");

        assertTrue(machine.proves(found("192.168.1.5", "", PRINT)));
        assertFalse(machine.saysItIs(found("192.168.1.6", "", PRINT)));
        assertFalse(machine.saysItIs(found("192.168.1.5", "S2", PRINT)));
    }

    private static RememberedMachine machine(String address, String serial) {
        return new RememberedMachine(address, serial, "Name", "56", PRINT, OptionalDouble.empty(),
                OptionalDouble.empty());
    }

    private static FoundMachine found(String address, String serial, String fingerprint) {
        return new FoundMachine(address, serial, "Name", "56", fingerprint, OptionalDouble.empty(),
                OptionalDouble.empty());
    }
}
