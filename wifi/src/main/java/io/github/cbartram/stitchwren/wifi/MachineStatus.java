// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.util.List;
import java.util.OptionalLong;

/**
 * The design memory of a machine.
 *
 * @param totalBytes all of it
 * @param freeBytes  what is left
 * @param designs    the names that the machine gave the designs in it
 */
public record MachineStatus(OptionalLong totalBytes, OptionalLong freeBytes, List<String> designs) {
    public MachineStatus {
        designs = List.copyOf(designs);
    }
}
