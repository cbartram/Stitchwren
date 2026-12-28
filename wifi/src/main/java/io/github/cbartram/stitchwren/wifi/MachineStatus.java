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
 * @param form       the form of the question that the machine answered
 */
public record MachineStatus(OptionalLong totalBytes, OptionalLong freeBytes, List<String> designs,
                            RequestForm form) {
    /** The two ways to write a request, since firmware differs. */
    public enum RequestForm {
        /** The status question as a form, as most are known to take it. */
        FORM,
        /** Both questions as multipart with the parameters as plain text. */
        MULTIPART
    }

    public MachineStatus {
        designs = List.copyOf(designs);
    }

    public MachineStatus(OptionalLong totalBytes, OptionalLong freeBytes, List<String> designs) {
        this(totalBytes, freeBytes, designs, RequestForm.FORM);
    }
}
