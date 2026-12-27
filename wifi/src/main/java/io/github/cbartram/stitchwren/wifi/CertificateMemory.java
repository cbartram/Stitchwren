// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.util.Optional;

/**
 * Remembers which certificate the machine at an address showed. The methods throw
 * {@link java.io.UncheckedIOException} when the memory can't be read or saved.
 */
public interface CertificateMemory {
    /** The fingerprint remembered for a machine, which is named by its address as the person gave it. */
    Optional<String> recall(String machine);

    void remember(String machine, String fingerprint);
}
