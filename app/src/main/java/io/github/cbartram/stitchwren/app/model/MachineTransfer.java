// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.files.Prepared;
import io.github.cbartram.stitchwren.wifi.SendProgress;
import io.github.cbartram.stitchwren.wifi.SendResult;
import io.github.cbartram.stitchwren.wifi.search.MachineSender;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * One send, from the click to its end. {@link #run} blocks and runs off the user interface thread. {@link #cancel}
 * comes from the user interface and only works until the design is on its way.
 */
final class MachineTransfer implements SendProgress {
    private static final System.Logger LOG = System.getLogger(MachineTransfer.class.getName());

    enum Stage {
        SENDING, WAITING
    }

    /** @param share the part that was handed to the network, from 0 to 1, or -1 when that says nothing */
    record Progress(Stage stage, double share) {
    }

    /**
     * How it ended.
     *
     * @param storedAs    the name that the machine gave an accepted design, when that could be told
     * @param failure     why it wasn't sent, only for {@link Kind#NOT_SENT} and then never null
     * @param searchAgain whether "Find my machine" may help
     * @param refused     whether an {@link Kind#UNCERTAIN} end came with a refusal of the machine
     */
    record End(Kind kind, Optional<String> storedAs, SendResult.NotSent failure, boolean searchAgain,
               boolean refused) {
    }

    enum Kind {
        ACCEPTED, NOT_SENT, STOPPED, UNCERTAIN
    }

    private enum State {
        ASKING, SENDING, CANCELLED
    }

    private final RememberedMachine machine;
    private final Prepared design;
    private final Consumer<Progress> show;
    private final AtomicReference<State> state = new AtomicReference<>(State.ASKING);
    private final Object lock = new Object();
    /** The thread inside {@link #run}, guarded by {@link #lock}. */
    private Thread thread;

    MachineTransfer(RememberedMachine machine, Prepared design, Consumer<Progress> show) {
        this.machine = machine;
        this.design = design;
        this.show = show;
    }

    RememberedMachine machine() {
        return machine;
    }

    Prepared design() {
        return design;
    }

    /**
     * Stops before the design leaves, by interrupting the thread, which closes the connection that it waits on. What
     * was asked for here is honored: {@link #mayUpload} then says no.
     *
     * @return false when the design may leave already, so that nothing is stopped
     */
    boolean cancel() {
        if (!state.compareAndSet(State.ASKING, State.CANCELLED)) {
            return false;
        }
        synchronized (lock) {
            if (thread != null) {
                thread.interrupt();
            }
        }
        return true;
    }

    /** Sends once. Never throws, so that the window never waits for an end that doesn't come. */
    End run(MachineSending sender) {
        synchronized (lock) {
            if (state.get() == State.CANCELLED) {
                return stopped();
            }
            thread = Thread.currentThread();
        }
        try {
            return end(sender.send(machine, design, this));
        } catch (RuntimeException | Error e) {
            // The design may be there, whatever went wrong in this program.
            LOG.log(System.Logger.Level.ERROR, "Sending failed", e);
            return new End(Kind.UNCERTAIN, Optional.empty(), null, false, false);
        } finally {
            synchronized (lock) {
                thread = null;
                Thread.interrupted();
            }
        }
    }

    private End end(MachineSender.Delivery delivery) {
        return switch (delivery.result()) {
            case SendResult.Accepted accepted -> new End(Kind.ACCEPTED, accepted.storedAs(), null, false, false);
            case SendResult.NotSent failure -> state.get() == State.CANCELLED
                    ? stopped()
                    : new End(Kind.NOT_SENT, Optional.empty(), failure, delivery.searchAgain(), false);
            case SendResult.Uncertain open ->
                    new End(Kind.UNCERTAIN, Optional.empty(), null, delivery.searchAgain(), open.refused());
        };
    }

    private static End stopped() {
        return new End(Kind.STOPPED, Optional.empty(), null, false, false);
    }

    /** The one step from asking to sending. From a yes on, a cancel does nothing. */
    @Override
    public boolean mayUpload() {
        if (!state.compareAndSet(State.ASKING, State.SENDING)) {
            return false;
        }
        show.accept(new Progress(Stage.SENDING, -1));
        return true;
    }

    /**
     * The counts are of the whole request and of what this computer took over, so all of it being handed on only means
     * that the machine has to answer now.
     */
    @Override
    public void sending(long sent, long total) {
        boolean all = total > 0 && sent >= total;
        double share = total > 0 && !all ? (double) sent / total : -1;
        show.accept(new Progress(all ? Stage.WAITING : Stage.SENDING, share));
    }

    @Override
    public void waiting() {
        show.accept(new Progress(Stage.WAITING, -1));
    }
}
