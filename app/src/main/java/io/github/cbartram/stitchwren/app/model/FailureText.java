// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import java.util.OptionalDouble;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * What the app says when something didn't work with the machine. The messages of {@code wifi} carry technical details
 * for the command line, so none of them is shown here.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FailureText {
    private static final String FIND = "Search for your machine with \"Find my machine…\".";

    /** For a send to the remembered machine, where the person typed no address. Each text says what to do. */
    public static String ofSend(Failure failure, LengthUnit unit) {
        return switch (failure) {
            case Failure.AddressRefused _ -> "The remembered address isn't one in a home network. " + FIND;
            case Failure.NotReached _ -> "Your machine didn't answer. Check that it is switched on and in the same "
                    + "network as this computer, or search for it with \"Find my machine…\".";
            case Failure.NotABrotherMachine _ -> "What answered doesn't behave like your machine. " + FIND;
            case Failure.TooLarge _ -> of(failure, unit) + " Use a smaller layout, or save it to a USB drive.";
            case Failure.Refused refused when refused.message().equals(MachineSender.OTHER_MACHINE) ->
                    refused.message() + " " + FIND;
            case Failure.DesignHasErrors _ -> of(failure, unit) + " Fix what is listed under Checks.";
            case Failure.MemoryUnusable _ -> of(failure, unit) + " Pick your machine again with "
                    + "\"Find my machine…\".";
            case Failure.BadAnswer _, Failure.CertificateChanged _, Failure.NoRoom _, Failure.FieldTooSmall _,
                 Failure.Refused _, Failure.EncryptionUnavailable _ -> of(failure, unit);
        };
    }

    public static String of(Failure failure, LengthUnit unit) {
        return switch (failure) {
            case Failure.AddressRefused _ -> "That isn't an address in a home network. Stitchwren only talks to "
                    + "machines in your own network. Such an address looks like 192.168.1.50.";
            case Failure.NotReached _ -> "Nothing answered at that address.";
            case Failure.NotABrotherMachine _ ->
                    "What is at this address doesn't behave like a Brother machine that can take designs.";
            case Failure.BadAnswer _ -> "The machine answered, but Stitchwren couldn't read the answer. Try again.";
            case Failure.CertificateChanged _ -> "This machine doesn't identify itself the way it did before. It may "
                    + "have been reset or updated, or another device may be at its address. Use \"Find my machine\", "
                    + "and pick it again only if you are sure it is yours.";
            case Failure.NoRoom _ -> "The machine has no room for this design. Delete designs on the machine, then "
                    + "try again.";
            case Failure.TooLarge _ -> "The design file is larger than the machine takes.";
            case Failure.FieldTooSmall large -> tooLarge(large, unit);
            case Failure.Refused refused -> refused.message().equals(MachineSender.OTHER_MACHINE)
                    ? refused.message()
                    : "The machine didn't take the request. Look at the machine for a message, then try again.";
            case Failure.DesignHasErrors _ -> "The design has an error, so it isn't sent.";
            case Failure.EncryptionUnavailable _ -> "Stitchwren can't make the kind of connection that the machine "
                    + "needs. Close Stitchwren and open it again.";
            case Failure.MemoryUnusable _ -> "Stitchwren couldn't read what it remembers about your machine.";
        };
    }

    private static String tooLarge(Failure.FieldTooSmall large, LengthUnit unit) {
        OptionalDouble width = large.fieldWidth();
        OptionalDouble height = large.fieldHeight();
        String field = width.isPresent() && height.isPresent()
                ? " of " + unit.format(width.getAsDouble(), height.getAsDouble()) : "";
        return "The layout is " + unit.format(large.width(), large.height()) + " and doesn't fit the sewing field"
                + field + " that the machine reports. Shrink the layout, or check that this is the right machine.";
    }
}
