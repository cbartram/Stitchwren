// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.nio.file.Path;
import java.util.List;

/**
 * A design or project as it was opened. It never changes, also when designs are added to it or taken out.
 *
 * @param name     the name of the file, with its extension
 * @param warnings what the reader lost or guessed, in plain language
 */
public record OpenDesign(StitchPlan plan, String name, Path file, List<String> warnings) {
    public OpenDesign {
        warnings = List.copyOf(warnings);
    }
}
