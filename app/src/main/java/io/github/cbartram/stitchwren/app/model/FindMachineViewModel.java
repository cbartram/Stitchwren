// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.Reply;
import io.github.cbartram.stitchwren.wifi.search.Finder;
import io.github.cbartram.stitchwren.wifi.search.FoundMachine;
import io.github.cbartram.stitchwren.wifi.search.RememberedMachine;
import io.github.cbartram.stitchwren.wifi.search.SearchOutcome;
import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * "Find my machine": searches when asked, asks an address that was typed, and picks the machine to remember. The
 * network is only used by {@link #search} and {@link #ask}. Everything here runs on the window's thread, and what the
 * network says late, after a cancel or after closing, is dropped.
 */
public final class FindMachineViewModel {
    /**
     * A machine in the list.
     *
     * @param warning what the person should know before picking it, or empty
     */
    public record Row(FoundMachine machine, String title, String detail, String warning) {
    }

    private final MachineViewModel machines;
    private final RememberedMachines memory;
    private final Finder finder;
    private final Executor background;
    private final Executor window;
    private final boolean mac;
    private final ObservableList<Row> found = FXCollections.observableArrayList();
    private final ObservableList<Row> foundView = FXCollections.unmodifiableObservableList(found);
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(this, "busy");
    /** The share of a search that is done, or -1 while one address is asked. */
    private final ReadOnlyDoubleWrapper progress = new ReadOnlyDoubleWrapper(this, "progress");
    private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper(this, "status", "");
    private final ReadOnlyStringWrapper advice = new ReadOnlyStringWrapper(this, "advice", "");
    private FutureTask<Void> task;
    private int run;
    /** The remembered machine when the last question to the network began. */
    private RememberedMachine before;
    /** What that question has made of it. Anything else in the memory is the person's choice and stays. */
    private RememberedMachine noted;
    private boolean unsaved;
    private boolean twice;

    /** @param mac whether to speak of the permission that a Mac asks for */
    public FindMachineViewModel(MachineViewModel machines, RememberedMachines memory, Finder finder,
                                Executor background, Executor window, boolean mac) {
        this.machines = machines;
        this.memory = memory;
        this.finder = finder;
        this.background = background;
        this.window = window;
        this.mac = mac;
    }

    public ObservableList<Row> found() {
        return foundView;
    }

    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    public ReadOnlyDoubleProperty progressProperty() {
        return progress.getReadOnlyProperty();
    }

    /** One line about what happens or happened. */
    public ReadOnlyStringProperty statusProperty() {
        return status.getReadOnlyProperty();
    }

    /** What to do about it, or empty. */
    public ReadOnlyStringProperty adviceProperty() {
        return advice.getReadOnlyProperty();
    }

    public RememberedMachines memory() {
        return memory;
    }

    public void search() {
        if (busy.get()) {
            return;
        }
        found.clear();
        int mine = begin("Searching your network\u2026", 0);
        start(mine, () -> {
            SearchOutcome outcome = finder.search(
                    share -> later(mine, () -> progress.set(Math.max(progress.get(), share))),
                    machine -> later(mine, () -> {
                        add(machine);
                        follow(found.stream().map(Row::machine).toList());
                    }));
            later(mine, () -> finished(outcome));
        });
    }

    /** Asks the address that the person typed. */
    public void ask(String address) {
        if (busy.get() || address.isBlank()) {
            return;
        }
        int mine = begin("Asking " + address.strip() + "\u2026", -1);
        start(mine, () -> {
            Reply<FoundMachine> reply = finder.ask(address);
            later(mine, () -> answered(reply));
        });
    }

    public void cancel() {
        if (!busy.get()) {
            return;
        }
        run++;
        task.cancel(true);
        busy.set(false);
        status.set("Stopped.");
        advice.set(changes());
    }

    /** The end of the dialog: nothing runs or changes afterwards. */
    public void close() {
        cancel();
        run++;
    }

    /**
     * Remembers the machine that the person chose.
     *
     * @return false when that couldn't be saved, which {@link #statusProperty} then says
     */
    public boolean pick(Row row) {
        boolean saved = memory.remember(RememberedMachine.of(row.machine()));
        if (!saved) {
            status.set("The choice couldn't be saved, so it is forgotten when Stitchwren closes.");
            advice.set("");
        }
        refreshRows();
        return saved;
    }

    public void forget() {
        advice.set(memory.forget() ? "" : "The choice couldn't be removed, so it is back after the next start.");
        refreshRows();
    }

    /** The remembered machine, or empty. */
    public String rememberedTitle() {
        RememberedMachine machine = memory.machine();
        return machine == null ? "" : title(machine.name());
    }

    public String rememberedDetail() {
        RememberedMachine machine = memory.machine();
        return machine == null ? "" : detail(machine.model(), machine.address(), machine.serial());
    }

    public String rememberedWarning() {
        RememberedMachine machine = memory.machine();
        return machine == null ? "" : fieldWarning(machine.fieldWidth(), machine.fieldHeight());
    }

    private int begin(String text, double share) {
        status.set(text);
        advice.set("");
        before = memory.machine();
        noted = before;
        unsaved = false;
        twice = false;
        progress.set(share);
        busy.set(true);
        return ++run;
    }

    private interface Work {
        void run() throws InterruptedException;
    }

    private void start(int mine, Work work) {
        task = new FutureTask<>(() -> {
            try {
                work.run();
            } catch (InterruptedException e) {
                // Cancelled, and the window already says so.
            } catch (RuntimeException e) {
                System.getLogger(FindMachineViewModel.class.getName())
                        .log(System.Logger.Level.WARNING, "Looking for a machine failed", e);
                later(mine, () -> {
                    busy.set(false);
                    status.set("Something went wrong in Stitchwren while looking for the machine.");
                });
            }
        }, null);
        background.execute(task);
    }

    private void later(int mine, Runnable change) {
        window.execute(() -> {
            if (mine == run) {
                change.run();
            }
        });
    }

    private void add(FoundMachine machine) {
        found.removeIf(row -> row.machine().address().equals(machine.address()));
        int at = 0;
        while (at < found.size() && order(found.get(at).machine().address()) < order(machine.address())) {
            at++;
        }
        found.add(at, row(machine));
    }

    private static long order(String address) {
        long number = 0;
        for (String part : address.split("\\.")) {
            number = number * 256 + Integer.parseInt(part);
        }
        return number;
    }

    private void refreshRows() {
        found.setAll(found.stream().map(row -> row(row.machine())).toList());
    }

    private Row row(FoundMachine machine) {
        RememberedMachine known = memory.machine();
        String title = title(machine.name());
        String warning = fieldWarning(machine.fieldWidth(), machine.fieldHeight());
        if (known != null && known.proves(machine)) {
            title += " (your machine)";
        } else if (known != null && known.saysItIs(machine)) {
            String changed = "This machine doesn't identify itself the way it did before. That happens if it was "
                    + "reset or updated, or if another device claims to be it. Pick it again only if you are sure it "
                    + "is yours.";
            warning = warning.isEmpty() ? changed : changed + " " + warning;
        }
        return new Row(machine, title, detail(machine.model(), machine.address(), machine.serial()), warning);
    }

    private void finished(SearchOutcome outcome) {
        busy.set(false);
        progress.set(1);
        String limits = limits(outcome);
        switch (outcome.verdict()) {
            case NO_NETWORK -> {
                status.set("This computer isn't connected to a home network.");
                advice.set("Connect it to the same network as your machine, then search again. A VPN doesn't count.");
            }
            case BLOCKED -> {
                status.set(mac ? "Your Mac didn't let Stitchwren reach your network."
                        : "This computer couldn't reach any address in its network.");
                advice.set(mac
                        ? "If your Mac has just asked whether Stitchwren may find devices on your local network, "
                        + "click Allow and search again. Otherwise open System Settings, then Privacy & Security, then "
                        + "Local Network, and switch Stitchwren on. If it is on already, a VPN or a security program "
                        + "on this computer may be in the way."
                        : "Check that you are connected to your home network, and that no VPN or security program "
                        + "blocks it. Then search again.");
            }
            case SEARCHED -> {
                List<FoundMachine> machinesFound = outcome.machines();
                status.set(switch (machinesFound.size()) {
                    case 0 -> "No machine was found.";
                    case 1 -> "Found 1 machine.";
                    default -> "Found " + machinesFound.size() + " machines.";
                });
                String about = machinesFound.isEmpty() ? nothingFound() : yoursMissing(machinesFound) + changes();
                advice.set((limits + about).strip());
            }
        }
    }

    private void answered(Reply<FoundMachine> reply) {
        busy.set(false);
        progress.set(1);
        switch (reply) {
            case Reply.Answered<FoundMachine> answered -> {
                add(answered.value());
                status.set("A machine answered at " + answered.value().address() + ".");
                follow(List.of(answered.value()));
                advice.set(changes());
            }
            case Reply.Failed<FoundMachine> failed -> {
                status.set(FailureText.of(failed.failure(), machines.unit()));
                if (failed.failure() instanceof Failure.NotReached) {
                    advice.set("Check the address on the machine, and that it is switched on."
                            + (mac ? " Also check that Stitchwren is switched on in System Settings, Privacy & "
                            + "Security, Local Network." : ""));
                }
            }
        }
    }

    /**
     * Takes over the new address of the remembered machine as soon as the only device that gives its serial number has
     * proven to be it, and goes back when a second one gives the same number.
     */
    private void follow(List<FoundMachine> answered) {
        if (before == null || memory.machine() != noted) {
            return;
        }
        List<FoundMachine> claims = answered.stream().filter(before::saysItIs).toList();
        twice = claims.size() > 1;
        RememberedMachine next = claims.size() == 1 && before.proves(claims.getFirst())
                ? RememberedMachine.of(claims.getFirst()) : before;
        if (!next.equals(noted)) {
            RememberedMachines.Update update = memory.update(next);
            unsaved = update == RememberedMachines.Update.UNSAVED;
            noted = memory.machine();
            if (update == RememberedMachines.Update.CHANGED_ELSEWHERE) {
                // What another copy of the app decided stays.
                before = null;
            }
        }
    }

    private String yoursMissing(List<FoundMachine> machinesFound) {
        return before != null && memory.machine() == noted && machinesFound.stream().noneMatch(before::saysItIs)
                ? "Your machine wasn't among them." : "";
    }

    /** What to tell about the remembered machine after a question to the network, or empty. */
    private String changes() {
        if (before == null || memory.machine() != noted) {
            return "";
        }
        if (unsaved) {
            return "What changed about your machine couldn't be saved.";
        }
        if (twice) {
            return "Two devices give the serial number of your machine, so its address wasn't changed. Pick yours.";
        }
        return noted.address().equals(before.address()) ? ""
                : "Your machine has a new address. Stitchwren noted it.";
    }

    private String nothingFound() {
        return "Check these, then search again:\n"
                + "\u2022 The machine is switched on.\n"
                + "\u2022 Its wireless LAN is on, and it has joined your network.\n"
                + "\u2022 This computer is in the same network. A guest network often keeps devices apart.\n"
                + "\u2022 The network uses 2.4 GHz, which the machine needs.\n"
                + (mac ? "\u2022 Stitchwren is on in System Settings, Privacy & Security, Local Network.\n" : "")
                + "\u2022 A VPN on this computer is off.\n"
                + "You can also type the address of the machine below.";
    }

    /** Says first when not every address was tried, or empty. */
    private static String limits(SearchOutcome outcome) {
        String offer = " If your machine is missing, type its address.\n";
        String text = "";
        if (outcome.stoppedEarly()) {
            text += "The search took too long and stopped before it had tried every address." + offer;
        }
        if (outcome.leftOut() > 0) {
            text += "This computer has many networks, and not all of them were searched." + offer;
        }
        return text;
    }

    private String fieldWarning(OptionalDouble width, OptionalDouble height) {
        MachineProfile profile = machines.machine();
        if (width.isEmpty() || height.isEmpty()
                || Math.abs(width.getAsDouble() - profile.fieldWidthMm()) < 0.05
                && Math.abs(height.getAsDouble() - profile.fieldHeightMm()) < 0.05) {
            return "";
        }
        LengthUnit unit = machines.unit();
        return "This machine reports a sewing field of " + unit.format(width.getAsDouble(), height.getAsDouble())
                + ", but Stitchwren checks designs for the " + profile.name() + " with "
                + unit.format(profile.fieldWidthMm(), profile.fieldHeightMm()) + ".";
    }

    private static String title(String name) {
        return name.isBlank() ? "Brother machine" : name;
    }

    private static String detail(String model, String address, String serial) {
        String text = (model.isBlank() ? "" : "Model " + model + ", ") + "address " + address;
        return serial.length() < 4 ? text : text + ", serial number ending in " + serial.substring(serial.length() - 4);
    }
}
