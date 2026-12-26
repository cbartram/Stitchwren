// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.machine;

import java.util.List;
import java.util.regex.Pattern;

/**
 * What a machine can do. All machine limits come from here, never from constants in code.
 *
 * @param safeFileName matches a file name, without its extension, that the machine shows correctly
 * @param formats      file extensions the machine reads, preferred one first
 */
public record MachineProfile(String id, String name, double fieldWidthMm, double fieldHeightMm, int maxStitches,
                             int stitchesPerMinute, int needles, Pattern safeFileName, List<String> formats) {
    public MachineProfile {
        formats = List.copyOf(formats);
    }
}
