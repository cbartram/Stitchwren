// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.ui;

import io.github.cbartram.stitchwren.core.StitchBlock;
import io.github.cbartram.stitchwren.core.StitchPlan;
import io.github.cbartram.stitchwren.core.ThreadColor;
import io.github.cbartram.stitchwren.formats.DesignEncodingException;
import io.github.cbartram.stitchwren.formats.pes.PecPalette;
import java.util.Map;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * What the machine's screen shows for the threads of a plan that is saved as PES.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class MachineScreen {
    /** The preset for each thread, or nothing when a PES file can't tell the threads apart. */
    static Optional<Map<ThreadColor, ThreadColor>> of(StitchPlan plan) {
        try {
            return Optional.of(PecPalette.shownByMachine(plan.blocks().stream().map(StitchBlock::thread).toList()));
        } catch (DesignEncodingException e) {
            return Optional.empty();
        }
    }
}
