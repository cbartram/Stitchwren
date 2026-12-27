// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which addresses a search tries. It takes the private IPv4 addresses of this computer and, around each, the /24, or
 * the whole network when that is smaller. Loopback, point to point and VPN interfaces are left out, and so is link
 * local 169.254, which no router hands out.
 *
 * <p>A computer with virtual machines and containers has many networks. A home network is one, rarely two or three, so
 * at most {@link #MOST_NETWORKS} are searched, which is about a thousand addresses and ten seconds. The network of the
 * default route comes first. Interfaces that look virtual come last. They aren't left out, since a virtual switch of
 * Windows can carry the home network. A range inside another one that is searched counts as part of it.
 *
 * @param targets the addresses to try, none of them this computer, a network or a broadcast address
 * @param leftOut how many networks were over the limit
 */
record SearchPlan(List<InetAddress> targets, int leftOut) {
    static final int MOST_NETWORKS = 4;

    private static final Pattern VPN = Pattern.compile("vpn|tap-windows|wireguard|wintun|tailscale|zerotier|anyconnect"
            + "|pangp|fortinet|fortissl|tunnel|juniper|pulse secure|^(utun|tun|tap|ppp|ipsec|wg|zt)\\d*( |$)");
    private static final Pattern VIRTUAL = Pattern.compile("virtual|vethernet|hyper-v|vmware|vmnet|vboxnet|docker"
            + "|wsl|^(veth|br-|virbr|bridge|podman|cni|lxcbr|lxdbr)");

    /** A network by its first and last address, as numbers. */
    private record Subnet(long first, long last, long own, boolean virtual) {
        boolean holds(Subnet other) {
            return first <= other.first && other.last <= last;
        }
    }

    static SearchPlan of(List<Adapter> adapters) {
        return of(adapters, Optional.empty());
    }

    static SearchPlan of(List<Adapter> adapters, Optional<InetAddress> route) {
        Set<Long> own = new LinkedHashSet<>();
        List<Subnet> found = new ArrayList<>();
        for (Adapter adapter : adapters) {
            for (Adapter.Address address : adapter.addresses()) {
                if (!(address.ip() instanceof Inet4Address ip)) {
                    continue;
                }
                long number = number(ip);
                own.add(number);
                if (!adapter.up() || adapter.loopback() || adapter.pointToPoint() || isVpn(adapter)
                        || !ip.isSiteLocalAddress()) {
                    continue;
                }
                int prefix = address.prefix() <= 0 || address.prefix() > 32 ? 24 : Math.max(24, address.prefix());
                if (prefix < 31) {
                    long size = 1L << (32 - prefix);
                    long first = number / size * size;
                    found.add(new Subnet(first, first + size - 1, number, isVirtual(adapter)));
                }
            }
        }
        // The default route first, then real interfaces, and among them the addresses that home routers hand out.
        long routed = route.filter(Inet4Address.class::isInstance).map(SearchPlan::number).orElse(-1L);
        found.sort(Comparator.<Subnet, Boolean>comparing(subnet -> subnet.own() != routed)
                .thenComparing(Subnet::virtual)
                .thenComparingInt(subnet -> likelihood(subnet.own())));
        List<Subnet> distinct = distinct(found);
        int searched = Math.min(MOST_NETWORKS, distinct.size());
        Set<Long> targets = new LinkedHashSet<>();
        for (Subnet subnet : distinct.subList(0, searched)) {
            for (long number = subnet.first() + 1; number < subnet.last(); number++) {
                if (!own.contains(number)) {
                    targets.add(number);
                }
            }
        }
        return new SearchPlan(targets.stream().map(SearchPlan::address).toList(), distinct.size() - searched);
    }

    /** Without ranges that another one holds. The wider one takes the best place of those that it holds. */
    private static List<Subnet> distinct(List<Subnet> sorted) {
        List<Subnet> distinct = new ArrayList<>();
        for (Subnet subnet : sorted) {
            if (distinct.stream().anyMatch(other -> other.holds(subnet))) {
                continue;
            }
            int place = 0;
            while (place < distinct.size() && !subnet.holds(distinct.get(place))) {
                place++;
            }
            distinct.removeIf(subnet::holds);
            distinct.add(place, subnet);
        }
        return distinct;
    }

    private static long number(InetAddress ip) {
        return Integer.toUnsignedLong(ByteBuffer.wrap(ip.getAddress()).getInt());
    }

    private static int likelihood(long number) {
        long first = number >> 24;
        return first == 192 ? 0 : first == 10 ? 1 : 2;
    }

    private static boolean isVpn(Adapter adapter) {
        return matches(VPN, adapter);
    }

    private static boolean isVirtual(Adapter adapter) {
        return matches(VIRTUAL, adapter);
    }

    private static boolean matches(Pattern pattern, Adapter adapter) {
        return pattern.matcher(adapter.name().toLowerCase(Locale.ROOT)).find()
                || pattern.matcher(adapter.displayName().toLowerCase(Locale.ROOT)).find();
    }

    private static InetAddress address(long number) {
        try {
            return InetAddress.getByAddress(ByteBuffer.allocate(4).putInt((int) number).array());
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }
}
