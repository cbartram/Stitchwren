// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.util.Optional;

/**
 * The certificate that a machine showed, compared with the one remembered for its address.
 *
 * @param fingerprint the SHA-256 of the certificate, in hex
 * @param subject     the name written in the certificate
 * @param previous    the remembered fingerprint, when it differs
 */
public record Certificate(String fingerprint, String subject, Seen seen, Optional<String> previous) {
    public enum Seen {
        /** Nothing was remembered for this address. It is now. */
        FIRST_TIME,
        /** The remembered one. */
        UNCHANGED,
        /** Another one than before. Another device may be at this address. */
        CHANGED,
        /** Another one than before, which the person allowed. It is remembered now. */
        ACCEPTED,
        /** It couldn't be saved, so a change can't be noticed next time. */
        NOT_REMEMBERED
    }
}
