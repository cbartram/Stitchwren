// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.cli;

import io.github.cbartram.stitchwren.core.Bounds;
import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import picocli.CommandLine;

/**
 * The machine to check against, shared by several commands.
 */
public final class MachineOption {
    @CommandLine.Option(names = "--machine", defaultValue = MachineProfiles.DEFAULT_ID, paramLabel = "ID",
            description = "Machine profile (default: ${DEFAULT-VALUE})")
    private String id;

    public MachineProfile profile() {
        return MachineProfiles.load(id);
    }

    public static Bounds field(MachineProfile machine) {
        double halfWidth = machine.fieldWidthMm() / 2;
        double halfHeight = machine.fieldHeightMm() / 2;
        return new Bounds(-halfWidth, -halfHeight, halfWidth, halfHeight);
    }
}
