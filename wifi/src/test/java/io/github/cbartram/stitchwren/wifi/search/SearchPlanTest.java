// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import static io.github.cbartram.stitchwren.wifi.search.FakeNetwork.adapter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.SocketException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SearchPlanTest {
    private static List<String> targets(Adapter... adapters) {
        return SearchPlan.of(List.of(adapters)).targets().stream().map(InetAddress::getHostAddress).toList();
    }

    @Test
    void takesNeverMoreThanTheSlash24AroundTheComputer() {
        List<String> targets = targets(adapter("en0", "en0", "10.1.2.3", 8));

        assertEquals(253, targets.size());
        assertEquals("10.1.2.1", targets.getFirst());
        assertEquals("10.1.2.254", targets.getLast());
        assertFalse(targets.contains("10.1.2.3"));
    }

    @Test
    void takesLessOfASmallerNetwork() {
        assertEquals(List.of("192.168.1.129", "192.168.1.131", "192.168.1.132", "192.168.1.133", "192.168.1.134"),
                targets(adapter("en0", "en0", "192.168.1.130", 29)));
        assertEquals(List.of(), targets(adapter("en0", "en0", "192.168.1.130", 31)));
        assertEquals(List.of(), targets(adapter("en0", "en0", "192.168.1.130", 32)));
    }

    @Test
    void leavesOutWhatIsntAHomeNetwork() {
        InetAddress ip = InetAddress.ofLiteral("192.168.5.2");
        var addresses = List.of(new Adapter.Address(ip, 24));

        assertEquals(List.of(), targets(
                adapter("lo0", "lo0", "127.0.0.1", 8),
                adapter("en1", "en1", "169.254.7.7", 16),
                adapter("en2", "en2", "8.8.8.8", 24),
                adapter("en3", "en3", "100.100.1.1", 24),
                adapter("utun3", "utun3", "10.8.0.2", 24),
                adapter("eth9", "TAP-Windows Adapter V9", "10.9.0.2", 24),
                adapter("eth8", "WireGuard Tunnel", "10.10.0.2", 24),
                adapter("eth7", "Cisco AnyConnect Virtual Miniport Adapter", "10.11.0.2", 24),
                new Adapter("en4", "en4", false, false, false, addresses),
                new Adapter("lo", "lo", true, true, false, addresses),
                new Adapter("ppp0", "ppp0", true, false, true, addresses)));
    }

    @Test
    void searchesOneNetworkOnceAndNeverTheComputerItself() {
        List<String> targets = targets(adapter("en0", "en0", "192.168.1.20", 24),
                adapter("en1", "en1", "192.168.1.21", 24));

        assertEquals(252, targets.size());
        assertFalse(targets.contains("192.168.1.20"));
        assertFalse(targets.contains("192.168.1.21"));
        assertFalse(targets.contains("192.168.1.0"));
        assertFalse(targets.contains("192.168.1.255"));
    }

    @Test
    void theNetworkOfTheDefaultRouteComesFirstWhateverItsAdapterLooksLike() {
        List<Adapter> adapters = List.of(
                adapter("eth1", "VirtualBox Host-Only Ethernet Adapter", "192.168.56.1", 24),
                adapter("eth2", "VMware Network Adapter VMnet1", "192.168.57.1", 24),
                adapter("eth3", "VMware Network Adapter VMnet8", "192.168.58.1", 24),
                adapter("eth4", "Hyper-V Virtual Ethernet Adapter #2", "192.168.59.1", 24),
                adapter("eth0", "Hyper-V Virtual Ethernet Adapter", "10.0.0.20", 24));

        SearchPlan plan = SearchPlan.of(adapters, Optional.of(InetAddress.ofLiteral("10.0.0.20")));

        assertEquals("10.0.0.1", plan.targets().getFirst().getHostAddress());
        assertEquals(1, plan.leftOut());
    }

    @Test
    void knowsTheBridgesOfContainersAsVirtual() {
        for (String name : List.of("podman0", "cni0", "lxcbr0", "lxdbr0")) {
            List<String> targets = targets(adapter(name, name, "192.168.200.1", 24),
                    adapter("eth0", "eth0", "172.20.0.5", 24));

            assertEquals("172.20.0.1", targets.getFirst(), name);
        }
    }

    @Test
    void aRangeInsideAnotherTakesNoPlaceOfItsOwn() {
        SearchPlan plan = SearchPlan.of(List.of(
                adapter("eth0", "eth0", "192.168.1.20", 24),
                adapter("eth1", "eth1", "192.168.1.130", 28),
                adapter("eth2", "eth2", "192.168.1.201", 30),
                adapter("eth3", "eth3", "192.168.2.20", 24),
                adapter("eth4", "eth4", "192.168.3.20", 24),
                adapter("eth5", "eth5", "192.168.4.20", 24)));

        assertEquals(0, plan.leftOut());
        assertTrue(plan.targets().contains(InetAddress.ofLiteral("192.168.4.1")));
    }

    @Test
    void anAdapterThatCantBeReadIsSkippedAlone() throws IOException {
        List<Adapter> adapters = ComputerAdapters.readEach(List.of("en0", "broken", "en1"), source -> {
            if (source.equals("broken")) {
                throw new SocketException("No such device");
            }
            return adapter(source, source, "10.0.0.2", 24);
        });

        assertEquals(List.of("en0", "en1"), adapters.stream().map(Adapter::name).toList());
    }

    @Test
    void limitsTheNetworksAndTakesTheRealOnesFirst() {
        SearchPlan plan = SearchPlan.of(List.of(
                adapter("eth1", "Hyper-V Virtual Ethernet Adapter", "172.17.0.1", 20),
                adapter("eth2", "Hyper-V Virtual Ethernet Adapter #2", "172.18.0.1", 20),
                adapter("eth3", "VirtualBox Host-Only Ethernet Adapter", "192.168.56.1", 24),
                adapter("docker0", "docker0", "172.19.0.1", 16),
                adapter("eth4", "VMware Network Adapter VMnet8", "192.168.150.1", 24),
                adapter("eth0", "Intel(R) Wi-Fi 6", "10.0.0.5", 24)));

        assertEquals("10.0.0.1", plan.targets().getFirst().getHostAddress());
        assertEquals(SearchPlan.MOST_NETWORKS * 253, plan.targets().size());
        assertEquals(2, plan.leftOut());
        assertTrue(plan.targets().contains(InetAddress.ofLiteral("192.168.56.2")));
    }
}
