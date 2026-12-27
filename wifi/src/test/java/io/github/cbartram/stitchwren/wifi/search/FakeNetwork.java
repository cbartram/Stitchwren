// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.Reply;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** A network that exists only in this test. */
final class FakeNetwork implements Adapters, Devices {
    final List<Adapter> adapters = new ArrayList<>(List.of(adapter("en0", "en0", "192.168.1.20", 24)));
    final Map<String, Reply<MachineInfo>> answers = new HashMap<>();
    final Map<String, Listening> ports = new HashMap<>();
    final Map<String, Integer> connects = new ConcurrentHashMap<>();
    final Map<String, Integer> asked = new ConcurrentHashMap<>();
    final CountDownLatch silentAsked = new CountDownLatch(1);
    final CountDownLatch silentInterrupted = new CountDownLatch(1);
    final AtomicInteger open = new AtomicInteger();
    final AtomicInteger mostOpen = new AtomicInteger();
    final Set<Thread> threads = ConcurrentHashMap.newKeySet();
    Optional<InetAddress> route = Optional.empty();
    Listening rest = Listening.SILENT;
    Duration slow = Duration.ZERO;

    static Adapter adapter(String name, String display, String ip, int prefix) {
        return new Adapter(name, display, true, false, false,
                List.of(new Adapter.Address(InetAddress.ofLiteral(ip), prefix)));
    }

    void machine(String address, String serial, String fingerprint) {
        ports.put(address, Listening.OPEN);
        answers.put(address, new Reply.Answered<>(new MachineInfo("56", "Sewing room", "1.0", serial, "id",
                OptionalDouble.of(100), OptionalDouble.of(100), OptionalLong.empty()),
                new Certificate(fingerprint, "CN=fake", Certificate.Seen.FIRST_TIME, Optional.empty())));
    }

    void otherDevice(String address) {
        ports.put(address, Listening.OPEN);
        answers.put(address, new Reply.Failed<>(new Failure.NotABrotherMachine("a router.")));
    }

    /** Takes the connection and then says nothing. */
    void silentDevice(String address) {
        ports.put(address, Listening.OPEN);
        answers.put(address, null);
    }

    @Override
    public List<Adapter> list() {
        return adapters;
    }

    @Override
    public Optional<InetAddress> routeAddress() {
        return route;
    }

    @Override
    public Listening listens(InetAddress address, Duration limit) {
        threads.add(Thread.currentThread());
        connects.merge(address.getHostAddress(), 1, Integer::sum);
        mostOpen.accumulateAndGet(open.incrementAndGet(), Math::max);
        try {
            Thread.sleep(slow);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        open.decrementAndGet();
        return ports.getOrDefault(address.getHostAddress(), rest);
    }

    @Override
    public Reply<MachineInfo> info(String address) {
        asked.merge(address, 1, Integer::sum);
        Reply<MachineInfo> answer = answers.get(address);
        if (answer != null) {
            return answer;
        }
        silentAsked.countDown();
        try {
            Thread.sleep(Duration.ofMinutes(5));
        } catch (InterruptedException e) {
            silentInterrupted.countDown();
        }
        return new Reply.Failed<>(new Failure.NotReached("Stopped."));
    }

    @Override
    public Reply<MachineInfo> infoPatiently(String address) {
        return info(address);
    }
}
