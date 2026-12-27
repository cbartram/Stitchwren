// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi.search;

import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.MachineInfo;
import io.github.cbartram.stitchwren.wifi.Reply;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Finds the machines in the home network. It first only connects to the port of each address, a limited number at a
 * time. Only a device that takes the connection is asked who it is, once. A device that isn't a machine gets nothing
 * else.
 */
public final class MachineSearch implements Finder {
    private final Adapters adapters;
    private final Devices devices;
    private final Limits limits;

    /**
     * @param connect for one address to take the connection
     * @param connects how many addresses are tried at a time
     * @param asks    how many devices are asked at a time
     * @param whole   for the whole search, whatever the devices do
     */
    record Limits(Duration connect, int connects, int asks, Duration whole) {
        static final Limits DEFAULT = new Limits(Duration.ofMillis(600), 64, 32, Duration.ofSeconds(30));
    }

    MachineSearch(Adapters adapters, Devices devices, Limits limits) {
        this.adapters = adapters;
        this.devices = devices;
        this.limits = limits;
    }

    public MachineSearch(Adapters adapters, Devices devices) {
        this(adapters, devices, Limits.DEFAULT);
    }

    /** Searches the networks that this computer really has. */
    public static MachineSearch ofThisComputer() {
        return new MachineSearch(new ComputerAdapters(), new HomeDevices());
    }

    @Override
    public SearchOutcome search(Consumer<Double> progress, Consumer<FoundMachine> found) throws InterruptedException {
        SearchPlan plan;
        try {
            plan = SearchPlan.of(adapters.list(), adapters.routeAddress());
        } catch (IOException e) {
            return new SearchOutcome(SearchOutcome.Verdict.NO_NETWORK, List.of(), 0, false);
        }
        if (plan.targets().isEmpty()) {
            return new SearchOutcome(SearchOutcome.Verdict.NO_NETWORK, List.of(), plan.leftOut(), false);
        }
        Run run = new Run(plan.targets().size(), progress, found);
        ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
        boolean finished;
        try {
            plan.targets().forEach(target -> threads.execute(() -> run.visit(target)));
            threads.shutdown();
            finished = threads.awaitTermination(limits.whole().toNanos(), TimeUnit.NANOSECONDS);
        } finally {
            // Nothing is told after this, and the interrupt closes every socket that is still open.
            run.close();
            threads.shutdownNow();
        }
        return run.outcome(plan.leftOut(), !finished);
    }

    @Override
    public Reply<FoundMachine> ask(String typed) throws InterruptedException {
        String address = typed.strip();
        if (!RememberedMachine.isHomeAddress(address)) {
            return new Reply.Failed<>(new Failure.AddressRefused("That isn't an address in a home network. Type four "
                    + "numbers with dots between them, such as 192.168.1.50."));
        }
        address = RememberedMachine.normal(address);
        Reply<FoundMachine> reply = found(address, devices.infoPatiently(address));
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        return reply;
    }

    private static Reply<FoundMachine> found(String address, Reply<MachineInfo> reply) {
        return switch (reply) {
            case Reply.Answered<MachineInfo> answered -> new Reply.Answered<>(
                    FoundMachine.of(address, answered.value(), answered.certificate()), answered.certificate());
            case Reply.Failed<MachineInfo> failed -> new Reply.Failed<>(failed.failure());
        };
    }

    /** One search. */
    private final class Run {
        private final Semaphore connects = new Semaphore(limits.connects(), true);
        private final Semaphore asks = new Semaphore(limits.asks(), true);
        private final List<FoundMachine> machines = new ArrayList<>();
        private final int total;
        private final Consumer<Double> progress;
        private final Consumer<FoundMachine> found;
        private int done;
        private int answered;
        private int noWay;
        private boolean closed;

        private Run(int total, Consumer<Double> progress, Consumer<FoundMachine> found) {
            this.total = total;
            this.progress = progress;
            this.found = found;
        }

        private void visit(InetAddress target) {
            try {
                Devices.Listening state;
                connects.acquire();
                try {
                    state = devices.listens(target, limits.connect());
                } finally {
                    connects.release();
                }
                count(state);
                if (state == Devices.Listening.OPEN) {
                    asks.acquire();
                    try {
                        String address = target.getHostAddress();
                        if (found(address, devices.info(address)) instanceof Reply.Answered<FoundMachine> machine) {
                            add(machine.value());
                        }
                    } finally {
                        asks.release();
                    }
                }
                step();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private synchronized void count(Devices.Listening state) {
            if (state == Devices.Listening.OPEN || state == Devices.Listening.REFUSED) {
                answered++;
            } else if (state == Devices.Listening.NO_WAY) {
                noWay++;
            }
        }

        private synchronized void add(FoundMachine machine) {
            if (!closed) {
                machines.add(machine);
                found.accept(machine);
            }
        }

        private synchronized void step() {
            if (!closed) {
                progress.accept((double) ++done / total);
            }
        }

        private synchronized void close() {
            closed = true;
        }

        private synchronized SearchOutcome outcome(int leftOut, boolean stoppedEarly) {
            // A few addresses may fail in this way in any network. All of them failing means that nothing gets out.
            boolean blocked = answered == 0 && noWay * 10 >= total * 9;
            List<FoundMachine> sorted = machines.stream()
                    .sorted(Comparator.comparingLong(machine -> number(machine.address())))
                    .toList();
            return new SearchOutcome(blocked ? SearchOutcome.Verdict.BLOCKED : SearchOutcome.Verdict.SEARCHED, sorted,
                    leftOut, stoppedEarly);
        }
    }

    private static long number(String address) {
        return Integer.toUnsignedLong(ByteBuffer.wrap(InetAddress.ofLiteral(address).getAddress()).getInt());
    }
}
