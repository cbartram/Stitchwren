// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.nio.file.Path;
import java.util.List;

/**
 * A design as it was read from its file. It never changes, so it is what a change to the design goes back to.
 *
 * @param name     the name of the file, with its extension
 * @param warnings what the reader lost or guessed, in plain language
 */
public record OpenDesign(StitchPlan plan, String name, Path file, List<String> warnings) {
    public OpenDesign {
        warnings = List.copyOf(warnings);
    }
}
