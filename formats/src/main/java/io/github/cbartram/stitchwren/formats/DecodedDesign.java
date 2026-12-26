// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.formats;

import io.github.cbartram.stitchwren.core.StitchPlan;
import java.util.List;

/**
 * @param name     the name stored inside the file, empty when there is none
 * @param warnings what was lost or guessed while reading, in plain language
 */
public record DecodedDesign(StitchPlan plan, String name, List<String> warnings) {
    public DecodedDesign {
        warnings = List.copyOf(warnings);
    }
}
