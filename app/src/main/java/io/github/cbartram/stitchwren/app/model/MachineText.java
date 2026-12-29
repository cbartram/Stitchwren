// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * What the app says about sending a design to the machine. A transfer can't be read back, so nothing here says more
 * than that the machine accepted a design.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MachineText {
    /*
     * A design that is sent to an SE700 has another name on the machine. Where to look for it, the look of that name
     * and that it may be gone after switching off are what other projects report. docs/machine-wifi.md says which
     * facts are confirmed.
     */
    private static final String AMONG = "among the designs that came over the wireless network";
    private static final String OTHER_NAME = "which may look like 32770.PES.";
    private static final String MAY_GO = "It may be gone after the machine was switched off.";

    /** Why the machine gets one kind of file. */
    public static final String KIND = "PES, for Brother machines. The machine always gets PES, because a DST file "
            + "holds no colors.";

    private static final Pattern PLAIN_NAME = Pattern.compile("[A-Za-z0-9_ .()-]{1,40}");

    /** How the list and the messages call the machine. */
    public static String name(RememberedMachine machine) {
        return machine.name().isBlank() ? "your machine" : machine.name();
    }

    /** What stands under the machine in the list of places. */
    public static String where(RememberedMachine machine) {
        return "Your machine, over the network, at " + machine.address();
    }

    /** What stands under the name field while the machine is chosen. */
    public static String fileName(String fileName) {
        return "Sent as " + fileName + ". The machine gives it another name.";
    }

    /** @param project whether the design belongs to a project file, which only saving the project changes */
    static String accepted(String file, Optional<String> storedAs, boolean unsaved, boolean project) {
        // The name comes from the network, so only a plain one is shown.
        Optional<String> known = storedAs.filter(stored -> PLAIN_NAME.matcher(stored).matches());
        String look = known.map(stored -> "On the machine, look for " + stored + " " + AMONG + ".")
                .orElse("It has another name there, " + OTHER_NAME + " Look " + AMONG + ".");
        String keep = "";
        if (unsaved) {
            keep = project
                    ? " The project doesn't have your changes. To keep them there, choose Save project."
                    : " Your changes are not on this computer. To keep them, save to a USB drive or a folder.";
        }
        return "The machine accepted " + file + ". " + look + " " + MAY_GO + keep;
    }

    static String notSent(String file, String why) {
        return file + " wasn't sent. " + why;
    }

    static String stopped(String file) {
        return "You stopped it, so " + file + " wasn't sent.";
    }

    static String uncertain(String file, RememberedMachine machine, boolean refused) {
        String why = refused
                ? ". The machine answered with a refusal, but the design was already on its way. "
                : ", because no clear answer came back. ";
        return file + " may or may not be on " + name(machine) + why + "Before you send it again, look on the machine "
                + AMONG + ". It would have another name there, " + OTHER_NAME + " " + MAY_GO;
    }

    static String held(boolean accepted) {
        return accepted
                ? "The machine already accepted this design, so sending it is off."
                : "This design may already be on the machine, so sending it is off. Look there first.";
    }
}
