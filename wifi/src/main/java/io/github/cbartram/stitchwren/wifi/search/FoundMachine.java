// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import java.util.OptionalDouble;

/**
 * A machine that answered.
 *
 * @param serial      tells one machine from another, empty when it didn't say one. It is private and never logged.
 * @param fingerprint the certificate of the connection that the answer came on
 * @param fieldWidth  the sewing field in mm
 */
public record FoundMachine(String address, String serial, String name, String model, String fingerprint,
                           OptionalDouble fieldWidth, OptionalDouble fieldHeight) {
    static FoundMachine of(String address, MachineInfo info, Certificate certificate) {
        return new FoundMachine(address, info.serial(), info.name(), info.model(), certificate.fingerprint(),
                info.fieldWidth(), info.fieldHeight());
    }

    @Override
    public String toString() {
        return "FoundMachine[" + name + " at " + address + "]";
    }
}
