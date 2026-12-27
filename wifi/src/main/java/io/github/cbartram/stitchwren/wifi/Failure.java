// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import io.github.cbartram.stitchwren.engine.validate.Finding;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;

/**
 * Why something didn't happen. When a send ends with one of these, the design is not on the machine.
 */
public sealed interface Failure {
    /** What happened, in plain words. */
    String message();

    /** The address isn't one of a home network. Nothing was contacted. */
    record AddressRefused(String message) implements Failure {
    }

    /** No connection, or no answer in time. */
    record NotReached(String message) implements Failure {
    }

    /** Something answered that isn't a Brother machine taking designs. */
    record NotABrotherMachine(String detail) implements Failure {
        @Override
        public String message() {
            return "The device at this address doesn't behave like a Brother machine that takes designs: " + detail;
        }
    }

    /** A machine answered, but with something cut off, too large or unreadable. */
    record BadAnswer(String detail) implements Failure {
        @Override
        public String message() {
            return "The answer of the machine can't be used: " + detail;
        }
    }

    /** The certificate isn't the remembered one, or changed during the send. Only a send stops for this. */
    record CertificateChanged(Certificate certificate) implements Failure {
        @Override
        public String message() {
            return "The device at this address shows another certificate than before. It may be another device, "
                    + "or the machine was reset or updated.";
        }
    }

    /** The design is larger than the free memory. */
    record NoRoom(long size, long free) implements Failure {
        @Override
        public String message() {
            return "The machine has no room: the design is " + size + " bytes and " + free + " bytes are free. "
                    + "Delete designs on the machine and send again. ZigZag, another open project, reports that "
                    + "switching the machine off and on empties its pocket for WiFi, which nobody has confirmed for "
                    + "the SE700.";
        }
    }

    /** The design is larger than any file that the machine takes. */
    record TooLarge(long size, long limit) implements Failure {
        @Override
        public String message() {
            return "The design is " + size + " bytes and the machine takes files up to " + limit + " bytes. "
                    + "Send a design with fewer stitches.";
        }
    }

    /** The design is larger than the sewing field that the machine itself reports. Lengths are in mm. */
    record FieldTooSmall(double width, double height, OptionalDouble fieldWidth, OptionalDouble fieldHeight)
            implements Failure {
        @Override
        public String message() {
            return String.format(Locale.ROOT, "The design is %.1f x %.1f mm, and the machine says that its sewing "
                    + "field is %s x %s mm. Shrink the design, or check that the hoop and the machine are the ones "
                    + "you meant.", width, height, side(fieldWidth), side(fieldHeight));
        }

        private static String side(OptionalDouble side) {
            return side.isPresent() ? String.format(Locale.ROOT, "%.1f", side.getAsDouble()) : "?";
        }
    }

    /** The machine said no, with an error code of its own or with a status of HTTP. */
    record Refused(String message) implements Failure {
        static final String NEXT_STEP = "Look at the screen of the machine for a message, then switch the machine "
                + "off and on and try again.";
    }

    /** The check of the design found an error. Nothing was contacted. */
    record DesignHasErrors(List<Finding> findings) implements Failure {
        public DesignHasErrors {
            findings = List.copyOf(findings);
        }

        @Override
        public String message() {
            return "The design has an error, so it is not sent.";
        }
    }

    /** The old encryption of the machine can't be used in this run of the program. */
    record EncryptionUnavailable() implements Failure {
        @Override
        public String message() {
            return "Java had already set up its encryption before Stitchwren could allow the old kind that the machine "
                    + "uses. Start the program again. This is a fault of the program if it happens again.";
        }
    }

    /** The remembered certificates can't be read, so a change couldn't be noticed. */
    record MemoryUnusable(String detail) implements Failure {
        @Override
        public String message() {
            return "The remembered certificates can't be used: " + detail;
        }
    }
}
