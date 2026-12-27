// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Which addresses can be a machine at home: the private and link local ones. Everything else is refused, so that
 * nothing ever goes to the internet.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class HomeNetwork {
    static boolean allows(InetAddress address) {
        return switch (address) {
            case Inet4Address v4 -> allowsV4(v4.getAddress());
            case Inet6Address v6 -> allowsV6(v6.getAddress());
            default -> false;
        };
    }

    private static boolean allowsV4(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        return first == 10
                || first == 172 && second >= 16 && second <= 31
                || first == 192 && second == 168
                || first == 169 && second == 254;
    }

    /**
     * fc00::/7 and fe80::/10. All other forms, among them those of NAT64, 6to4 and Teredo that carry an IPv4 address,
     * are outside of these. An ISATAP address is inside and carries one, so that one has to be allowed as well.
     */
    private static boolean allowsV6(byte[] bytes) {
        int first = bytes[0] & 0xff;
        boolean local = (first & 0xfe) == 0xfc || first == 0xfe && (bytes[1] & 0xc0) == 0x80;
        boolean isatap = (bytes[8] & 0xfd) == 0 && bytes[9] == 0 && bytes[10] == 0x5e && bytes[11] == (byte) 0xfe;
        return local && (!isatap || allowsV4(Arrays.copyOfRange(bytes, 12, 16)));
    }
}
