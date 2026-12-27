// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * What a machine says about itself. Text is harmless to print, and empty when the machine didn't say it.
 *
 * @param model       Brother's number for the model, not its name
 * @param name        the name that the person gave the machine
 * @param serial      tells one machine from another of the same model
 * @param fieldWidth  the sewing field in mm
 * @param largestFile the largest file it takes, in bytes
 */
public record MachineInfo(String model, String name, String firmware, String serial, String machineId,
                          OptionalDouble fieldWidth, OptionalDouble fieldHeight, OptionalLong largestFile) {
}
