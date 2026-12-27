// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.Reply;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class MachineSearchTest {
    private static final String PRINT = "a".repeat(64);

    private final FakeNetwork network = new FakeNetwork();

    private SearchOutcome search() throws InterruptedException {
        return search(new MachineSearch(network, network));
    }

    private static SearchOutcome search(MachineSearch search) throws InterruptedException {
        return search.search(share -> { }, machine -> { });
    }

    private static List<String> addresses(SearchOutcome outcome) {
        return outcome.machines().stream().map(FoundMachine::address).toList();
    }

    @Test
    void anEmptyNetworkHasNoMachine() throws InterruptedException {
        SearchOutcome outcome = search();

        assertEquals(SearchOutcome.Verdict.SEARCHED, outcome.verdict());
        assertEquals(List.of(), outcome.machines());
        assertEquals(253, network.connects.size());
        assertTrue(network.connects.values().stream().allMatch(times -> times == 1));
        assertTrue(network.asked.isEmpty());
    }

    @Test
    void findsOneMachineAmongOtherDevices() throws InterruptedException {
        network.machine("192.168.1.50", "S1", PRINT);
        network.otherDevice("192.168.1.1");
        network.ports.put("192.168.1.2", Devices.Listening.REFUSED);
        List<Double> shares = new ArrayList<>();

        SearchOutcome outcome = new MachineSearch(network, network).search(shares::add, machine -> { });

        assertEquals(List.of("192.168.1.50"), addresses(outcome));
        assertEquals("S1", outcome.machines().getFirst().serial());
        assertEquals(1, network.asked.get("192.168.1.1"));
        assertEquals(1, network.asked.get("192.168.1.50"));
        assertEquals(2, network.asked.size());
        assertEquals(1.0, shares.getLast());
        assertEquals(253, shares.size());
    }

    @Test
    void findsTwoMachinesInOrderOfTheirAddress() throws InterruptedException {
        network.machine("192.168.1.150", "S2", PRINT);
        network.machine("192.168.1.9", "S1", PRINT);

        assertEquals(List.of("192.168.1.9", "192.168.1.150"), addresses(search()));
    }

    @Test
    void aDeviceThatNeverAnswersDoesntHoldTheSearchForEver() throws InterruptedException {
        network.silentDevice("192.168.1.3");
        network.machine("192.168.1.50", "S1", PRINT);
        var limits = new MachineSearch.Limits(Duration.ofMillis(10), 64, 4, Duration.ofMillis(500));

        SearchOutcome outcome = search(new MachineSearch(network, network, limits));

        assertTrue(outcome.stoppedEarly());
        assertEquals(List.of("192.168.1.50"), addresses(outcome));
        assertTrue(network.silentInterrupted.await(5, TimeUnit.SECONDS));
    }

    @Test
    void cancellingEndsAtOnceAndInterruptsWhatIsOpen() throws Exception {
        network.silentDevice("192.168.1.3");
        var ended = new CompletableFuture<Throwable>();
        Thread thread = Thread.ofVirtual().start(() -> {
            try {
                search();
                ended.complete(null);
            } catch (InterruptedException e) {
                ended.complete(e);
            }
        });
        assertTrue(network.silentAsked.await(5, TimeUnit.SECONDS));

        thread.interrupt();

        assertInstanceOf(InterruptedException.class, ended.get(5, TimeUnit.SECONDS));
        assertTrue(network.silentInterrupted.await(5, TimeUnit.SECONDS));
    }

    @Test
    void aCancelledSearchLeavesNoThreadBehind() throws Exception {
        network.slow = Duration.ofMillis(200);
        network.silentDevice("192.168.1.3");
        Thread thread = Thread.ofVirtual().start(() -> {
            try {
                search();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(network.silentAsked.await(5, TimeUnit.SECONDS));

        thread.interrupt();

        assertTrue(thread.join(Duration.ofSeconds(5)));
        for (Thread each : network.threads) {
            assertTrue(each.join(Duration.ofSeconds(5)));
        }
    }

    @Test
    void triesTheNetworkOfTheDefaultRouteFirst() throws InterruptedException {
        network.adapters.clear();
        for (int net = 1; net <= 4; net++) {
            network.adapters.add(FakeNetwork.adapter("en" + net, "en" + net, "192.168." + net + ".20", 24));
        }
        network.adapters.add(FakeNetwork.adapter("eth9", "eth9", "10.0.0.20", 24));
        network.route = Optional.of(InetAddress.ofLiteral("10.0.0.20"));
        network.machine("10.0.0.50", "S1", PRINT);

        assertEquals(List.of("10.0.0.50"), addresses(search()));
    }

    @Test
    void writesATypedAddressInOneForm() throws InterruptedException {
        network.machine("192.168.1.60", "S1", PRINT);

        Reply<FoundMachine> reply = new MachineSearch(network, network).ask("192.168.001.060");

        assertEquals("192.168.1.60", ((Reply.Answered<FoundMachine>) reply).value().address());
    }

    @Test
    void triesOnlySoManyAtATime() throws InterruptedException {
        network.slow = Duration.ofMillis(5);
        var limits = new MachineSearch.Limits(Duration.ofMillis(10), 8, 4, Duration.ofSeconds(15));

        search(new MachineSearch(network, network, limits));

        assertTrue(network.mostOpen.get() <= 8, "" + network.mostOpen);
    }

    @Test
    void withoutANetworkNothingIsTried() throws InterruptedException {
        network.adapters.clear();

        assertEquals(SearchOutcome.Verdict.NO_NETWORK, search().verdict());
        assertTrue(network.connects.isEmpty());
    }

    @Test
    void connectionsThatAllFailAtOnceMeanThatTheSystemBlocksThem() throws InterruptedException {
        network.rest = Devices.Listening.NO_WAY;

        assertEquals(SearchOutcome.Verdict.BLOCKED, search().verdict());
    }

    @Test
    void oneDeviceThatRefusesShowsThatTheNetworkWorks() throws InterruptedException {
        network.rest = Devices.Listening.NO_WAY;
        network.ports.put("192.168.1.1", Devices.Listening.REFUSED);

        assertEquals(SearchOutcome.Verdict.SEARCHED, search().verdict());
    }

    @Test
    void asksATypedAddressOfTheHomeNetworkOnly() throws InterruptedException {
        network.machine("192.168.1.50", "S1", PRINT);
        var search = new MachineSearch(network, network);

        assertInstanceOf(Reply.Answered.class, search.ask(" 192.168.1.50 "));
        for (String refused : List.of("8.8.8.8", "printer.local", "127.0.0.1", "192.168.1", "192.168.1.300", "",
                "172.32.0.1", "http://192.168.1.50", "::1")) {
            assertInstanceOf(Failure.AddressRefused.class,
                    ((Reply.Failed<FoundMachine>) search.ask(refused)).failure(), refused);
        }
        assertEquals(1, network.asked.size());
    }
}
