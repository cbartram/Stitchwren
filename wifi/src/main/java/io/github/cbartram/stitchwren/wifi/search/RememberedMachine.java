// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.OptionalDouble;
import java.util.regex.Pattern;

/**
 * The machine that the person picked. It is known by its serial number and its certificate, and the address is only
 * where it was seen last, written without leading zeros. A machine without a serial number is known by its
 * certificate and model, at that one address.
 *
 * <p>The values may come from a settings file, so they are checked here: a record with an address outside the home
 * network can't be made.
 *
 * @param serial      empty when the machine says none. It is private and never logged.
 * @param fingerprint the SHA-256 of its certificate, in hex
 * @param fieldWidth  the sewing field in mm that it reported
 */
public record RememberedMachine(String address, String serial, String name, String model, String fingerprint,
                                OptionalDouble fieldWidth, OptionalDouble fieldHeight) {
    private static final Pattern NUMBERS = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{64}");
    private static final int LONGEST_TEXT = 100;

    public RememberedMachine {
        if (!isHomeAddress(address)) {
            throw new IllegalArgumentException("Not an address of a home network");
        }
        address = normal(address);
        // A settings file can hold what the network would never have been allowed to say.
        serial = clean(serial);
        name = clean(name);
        model = clean(model);
        if (!FINGERPRINT.matcher(fingerprint).matches()) {
            throw new IllegalArgumentException("Not a fingerprint");
        }
        if (serial.length() > LONGEST_TEXT || name.length() > LONGEST_TEXT || model.length() > LONGEST_TEXT) {
            throw new IllegalArgumentException("Too long");
        }
    }

    /** Four numbers of a private or link local address. A name is never looked up. */
    static boolean isHomeAddress(String address) {
        if (!NUMBERS.matcher(address).matches()) {
            return false;
        }
        try {
            return InetAddress.ofLiteral(address) instanceof Inet4Address ip
                    && (ip.isSiteLocalAddress() || ip.isLinkLocalAddress());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** One way to write an address, for one that {@link #isHomeAddress} accepted. */
    static String normal(String address) {
        return InetAddress.ofLiteral(address).getHostAddress();
    }

    public static RememberedMachine of(FoundMachine found) {
        return new RememberedMachine(found.address(), shorten(found.serial()), shorten(found.name()),
                shorten(found.model()), found.fingerprint(), found.fieldWidth(), found.fieldHeight());
    }

    /** Without characters that break lines or change the direction of a text. */
    private static String clean(String text) {
        StringBuilder safe = new StringBuilder();
        text.codePoints().forEach(sign -> safe.appendCodePoint(switch (Character.getType(sign)) {
            case Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
                    Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> '?';
            default -> sign;
        }));
        return safe.toString();
    }

    /** The form in which texts of a machine are kept and compared. */
    static String shorten(String text) {
        return text.length() > LONGEST_TEXT ? text.substring(0, LONGEST_TEXT) : text;
    }

    /** Whether the found device says that it is this machine, whatever its certificate. */
    public boolean saysItIs(FoundMachine found) {
        if (!serial.isEmpty()) {
            return serial.equals(shorten(found.serial()));
        }
        return found.serial().isEmpty() && address.equals(found.address()) && model.equals(shorten(found.model()));
    }

    /** Whether the found device is this machine beyond doubt, so that its new address may be taken over. */
    public boolean proves(FoundMachine found) {
        return saysItIs(found) && fingerprint.equals(found.fingerprint());
    }

    @Override
    public String toString() {
        return "RememberedMachine[" + name + " at " + address + "]";
    }
}
